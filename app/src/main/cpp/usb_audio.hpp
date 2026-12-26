// Direct USB Audio Class (UAC1 / UAC2) output through usbfs, bypassing Android's audio mixer.
//
// Parser  : turns the raw configuration descriptors into a list of playback alternate settings (channels, bit depth,
//           sample rates, endpoints, feedback endpoint, PCM / float / raw-DSD capability).  Pure C++, unit-tested on the host.
// Stream  : claims nothing itself (Kotlin claims the interfaces), selects the alternate setting, programs the sample
//           clock and then keeps a queue of isochronous OUT URBs filled.  Asynchronous DACs report their real clock on
//           a feedback endpoint; the packet sizes follow it so the DAC neither starves nor overflows.
#pragma once

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <string>
#include <vector>

#include <fcntl.h>
#include <poll.h>
#include <sys/ioctl.h>
#include <unistd.h>
#include <linux/usbdevice_fs.h>

namespace hx::usb {

struct Alt {
    int iface = -1, alt = 0;
    int uac = 2;                       // 1 or 2
    int channels = 0, subslot = 0, bits = 0;
    bool pcm = false, flt = false, dsdRaw = false;
    uint8_t ep = 0;                    // iso OUT data endpoint
    uint16_t maxPkt = 0;               // bytes (already multiplied by the high-bandwidth factor)
    uint8_t interval = 1;              // bInterval
    int syncType = 0;                  // 0 none, 1 async, 2 adaptive, 3 sync
    uint8_t fbEp = 0; uint16_t fbMaxPkt = 0; uint8_t fbInterval = 0;
    std::vector<uint32_t> rates;       // discrete rates (UAC1 table, or UAC2 clock ranges expanded)
    uint32_t rateMin = 0, rateMax = 0; // continuous range when rates is empty
    bool supports(uint32_t r) const {
        if (std::find(rates.begin(), rates.end(), r) != rates.end()) return true;
        return rates.empty() && rateMax >= rateMin && rateMax != 0 && r >= rateMin && r <= rateMax;
    }
};

struct Info {
    int uac = 0;                       // 0 = no audio class found
    int acIface = -1;
    int clockId = 0;
    uint16_t usbVersion = 0;           // bcdUSB of the device descriptor (>= 0x0200 -> high speed timing)
    uint16_t vid = 0, pid = 0;
    std::vector<int> ifaces;           // every audio-class interface number (control + streaming)
    std::vector<Alt> alts;             // playback alternate settings
};

inline uint16_t le16(const uint8_t* p) { return static_cast<uint16_t>(p[0] | (p[1] << 8)); }
inline uint32_t le24(const uint8_t* p) { return static_cast<uint32_t>(p[0] | (p[1] << 8) | (p[2] << 16)); }
inline uint32_t le32(const uint8_t* p) { return static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) | (static_cast<uint32_t>(p[2]) << 16) | (static_cast<uint32_t>(p[3]) << 24); }

inline Info parse(const uint8_t* d, size_t n) {
    Info info;
    size_t pos = 0;
    bool inAc = false, inAs = false;
    int curIface = -1, curAltNo = 0, curClass = 0, curSub = 0, curProto = 0, endpoints = 0;
    Alt cur; bool haveAlt = false;
    auto flush = [&] {
        if (haveAlt && cur.ep != 0 && cur.channels > 0 && cur.subslot > 0) info.alts.push_back(cur);
        cur = Alt{}; haveAlt = false;
    };
    while (pos + 2 <= n) {
        const uint8_t len = d[pos], type = d[pos + 1];
        if (len < 2 || pos + len > n) break;
        const uint8_t* p = d + pos;
        if (type == 1 && len >= 18) {                       // device descriptor
            info.usbVersion = le16(p + 2); info.vid = le16(p + 8); info.pid = le16(p + 10);
        } else if (type == 4 && len >= 9) {                 // interface
            flush();
            curIface = p[2]; curAltNo = p[3]; endpoints = p[4]; curClass = p[5]; curSub = p[6]; curProto = p[7];
            inAc = inAs = false;
            if (curClass == 1) {
                if (std::find(info.ifaces.begin(), info.ifaces.end(), curIface) == info.ifaces.end()) info.ifaces.push_back(curIface);
                if (curSub == 1) { inAc = true; info.acIface = curIface; }
                else if (curSub == 2 && endpoints > 0) {
                    inAs = true; haveAlt = true;
                    cur.iface = curIface; cur.alt = curAltNo; cur.uac = (curProto == 0x20) ? 2 : 1;
                }
            }
        } else if (type == 0x24 && len >= 4) {              // class-specific interface
            const uint8_t sub = p[2];
            if (inAc) {
                if (sub == 1 && len >= 6) info.uac = (le16(p + 3) >= 0x0200) ? 2 : 1;       // HEADER: bcdADC
                else if (sub == 0x0A && len >= 4 && info.clockId == 0) info.clockId = p[3];  // UAC2 CLOCK_SOURCE
            } else if (inAs && haveAlt) {
                if (sub == 1) {                              // AS_GENERAL
                    if (cur.uac == 2 && len >= 16) {
                        const uint32_t fm = le32(p + 6);
                        cur.pcm = fm & 1u; cur.flt = fm & 4u; cur.dsdRaw = (fm & 0x80000000u) != 0;
                        cur.channels = p[10];
                    } else if (cur.uac == 1 && len >= 7) {
                        const uint16_t tag = le16(p + 5);
                        cur.pcm = tag == 1; cur.flt = tag == 3;
                    }
                } else if (sub == 2) {                       // FORMAT_TYPE
                    if (cur.uac == 2 && len >= 6) { cur.subslot = p[4]; cur.bits = p[5]; }
                    else if (cur.uac == 1 && len >= 8) {
                        cur.channels = p[4]; cur.subslot = p[5]; cur.bits = p[6];
                        const int nf = p[7];
                        if (nf == 0 && len >= 14) { cur.rateMin = le24(p + 8); cur.rateMax = le24(p + 11); }
                        else for (int i = 0; i < nf && 8 + 3 * (i + 1) <= len; ++i) cur.rates.push_back(le24(p + 8 + 3 * i));
                    }
                }
            }
        } else if (type == 5 && len >= 7 && inAs && haveAlt) {   // endpoint
            const uint8_t addr = p[2], attr = p[3];
            const uint16_t mp = le16(p + 4);
            const uint16_t payload = mp & 0x7ff; const int mult = 1 + ((mp >> 11) & 3);
            if ((attr & 3) == 1) {                               // isochronous
                const int usage = (attr >> 4) & 3;
                if (!(addr & 0x80) && usage == 0 && cur.ep == 0) {
                    cur.ep = addr; cur.maxPkt = static_cast<uint16_t>(payload * mult); cur.interval = p[6];
                    cur.syncType = (attr >> 2) & 3;
                } else if ((addr & 0x80) && usage == 1) {
                    cur.fbEp = addr; cur.fbMaxPkt = payload; cur.fbInterval = p[6];
                }
            }
        }
        pos += len;
    }
    flush();
    return info;
}

inline std::string fmtName(const Alt& a) {
    char b[96];
    snprintf(b, sizeof b, "%s %d-bit/%dB", a.dsdRaw ? "RAW(DSD)" : a.flt ? "float" : "PCM", a.bits, a.subslot);
    return b;
}

inline std::string describe(const Info& i) {
    std::string s;
    char b[256];
    snprintf(b, sizeof b, "USB %04x:%04x usb=%x.%02x uac=%d clock=%d acIface=%d\n", i.vid, i.pid, i.usbVersion >> 8, i.usbVersion & 0xff, i.uac, i.clockId, i.acIface);
    s += b;
    for (const auto& a : i.alts) {
        snprintf(b, sizeof b, "  if%d alt%d: %dch %s ep=0x%02x max=%u int=%u sync=%s%s rates=", a.iface, a.alt, a.channels, fmtName(a).c_str(), a.ep, a.maxPkt, a.interval,
                 a.syncType == 1 ? "async" : a.syncType == 2 ? "adaptive" : a.syncType == 3 ? "sync" : "none", a.fbEp ? " fb=yes" : "");
        s += b;
        if (a.rates.empty() && a.rateMax) { snprintf(b, sizeof b, "%u-%u", a.rateMin, a.rateMax); s += b; }
        for (size_t k = 0; k < a.rates.size(); ++k) { snprintf(b, sizeof b, "%s%u", k ? "/" : "", a.rates[k]); s += b; }
        s += "\n";
    }
    return s;
}

// ---------------------------------------------------------------------------------------------------- usbfs access

inline int ctrl(int fd, uint8_t type, uint8_t req, uint16_t val, uint16_t idx, void* data, uint16_t len, unsigned timeoutMs = 300) {
    usbdevfs_ctrltransfer t{};
    t.bRequestType = type; t.bRequest = req; t.wValue = val; t.wIndex = idx; t.wLength = len; t.timeout = timeoutMs; t.data = data;
    return ioctl(fd, USBDEVFS_CONTROL, &t);
}

/** UAC2: ask the clock source which rates it can run (RANGE request). Returns true when ranges were read. */
inline bool queryClockRanges(int fd, Info& info) {
    if (info.uac != 2 || info.clockId == 0 || info.acIface < 0) return false;
    uint8_t head[2] = {0, 0};
    const uint16_t wv = 0x0100, wi = static_cast<uint16_t>((info.clockId << 8) | info.acIface);
    if (ctrl(fd, 0xA1, 2, wv, wi, head, 2) < 2) return false;
    const unsigned n = le16(head);
    if (n == 0 || n > 64) return false;
    std::vector<uint8_t> buf(2 + 12 * n);
    if (ctrl(fd, 0xA1, 2, wv, wi, buf.data(), static_cast<uint16_t>(buf.size())) < 2) return false;
    std::vector<uint32_t> rates; uint32_t lo = 0, hi = 0;
    static const uint32_t kStd[] = {8000, 11025, 16000, 22050, 32000, 44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000};
    for (unsigned k = 0; k < n; ++k) {
        const uint8_t* r = buf.data() + 2 + 12 * k;
        const uint32_t mn = le32(r), mx = le32(r + 4), res = le32(r + 8);
        if (mn == mx) rates.push_back(mn);
        else {
            // a continuous or stepped range: keep the standard audio rates that fall inside it
            for (uint32_t s : kStd) if (s >= mn && s <= mx && (res == 0 || (s - mn) % res == 0)) rates.push_back(s);
            if (lo == 0 || mn < lo) lo = mn;
            hi = std::max(hi, mx);
        }
    }
    std::sort(rates.begin(), rates.end()); rates.erase(std::unique(rates.begin(), rates.end()), rates.end());
    for (auto& a : info.alts) { a.rates = rates; a.rateMin = lo; a.rateMax = hi; }
    return true;
}

// ---------------------------------------------------------------------------------------------------- the stream

/** One stereo frame of decoded float samples -> the DAC's sample container (channels beyond 2 are silent). */
inline void packFrame(uint8_t* o, const Alt& alt, float l, float r) {
    const int ss = alt.subslot;
    for (int c = 0; c < alt.channels; ++c, o += ss) {
        if (c > 1) { std::memset(o, 0, ss); continue; }
        const float v = c == 0 ? l : r;
        if (alt.flt && ss == 4) { std::memcpy(o, &v, 4); continue; }
        const double x = std::isfinite(v) ? static_cast<double>(v) : 0.0;
        // Decoded integer PCM maps to float as n / 2^(bits-1); the inverse here gives back the exact original samples.
        const int bits = std::min(alt.bits, ss * 8);
        const double scale = static_cast<double>(1ull << (bits - 1));
        long long q = std::llrint(x * scale);
        const long long hi = (1ll << (bits - 1)) - 1, lo = -(1ll << (bits - 1));
        q = std::clamp(q, lo, hi);
        if (ss == 4) q <<= (32 - bits);           // left-justified in a 32-bit slot
        else if (ss == 3 && bits < 24) q <<= (24 - bits);
        else if (ss == 2 && bits < 16) q <<= (16 - bits);
        for (int k = 0; k < ss; ++k) o[k] = static_cast<uint8_t>((q >> (8 * k)) & 0xff);
    }
}


class Stream {
public:
    using Render = std::function<void(float*, size_t)>;
    static constexpr int kOutUrbs = 6;
    static constexpr int kPktsPerUrb = 16;
    static constexpr int kFbUrbs = 2;
    static constexpr int kFbPkts = 4;
    static constexpr size_t kRenderMax = 4096;

    ~Stream() { close(); }

    /** Picks an alternate setting for [rate] (preferring the widest PCM container), sets the clock and the alternate setting. */
    bool open(int fd, const std::vector<uint8_t>& desc, uint32_t rate, std::string& log) {
        close();
        fd_ = ::dup(fd);
        if (fd_ < 0) { log += "dup(fd) failed\n"; return false; }
        info_ = parse(desc.data(), desc.size());
        if (info_.uac == 0 || info_.alts.empty()) { log += "no USB audio playback interface in descriptors\n"; return false; }
        queryClockRanges(fd_, info_);
        log += describe(info_);

        const Alt* best = nullptr; int bestScore = -1;
        for (const auto& a : info_.alts) {
            if (a.dsdRaw && !a.pcm) continue;                  // native DSD alternates are handled separately
            if (!(a.pcm || a.flt)) continue;
            if (a.channels < 2 || !a.supports(rate)) continue;
            if (a.subslot < 2 || a.subslot > 4) continue;
            int score = a.bits * 10 + (a.flt ? 0 : 5) + (a.subslot == 4 ? 1 : 0);
            if (a.flt) score = 1;                               // integer PCM is the bit-perfect container for decoded PCM
            if (score > bestScore) { bestScore = score; best = &a; }
        }
        if (!best) { log += "no PCM alternate setting supports " + std::to_string(rate) + " Hz\n"; return false; }
        alt_ = *best;
        char b[160]; snprintf(b, sizeof b, "using if%d alt%d %s at %u Hz\n", alt_.iface, alt_.alt, fmtName(alt_).c_str(), rate); log += b;

        rate_ = rate;
        hs_ = info_.usbVersion >= 0x0200 && alt_.uac == 2;
        const int shift = std::clamp<int>(alt_.interval, 1, 16) - 1;
        pktUs_ = (hs_ ? 125.0 : 1000.0) * static_cast<double>(1u << shift);
        framesPerPkt_ = static_cast<double>(rate) * pktUs_ / 1e6;
        frameBytes_ = alt_.channels * alt_.subslot;
        if (frameBytes_ * (std::ceil(framesPerPkt_) + 1) > alt_.maxPkt) { log += "endpoint max packet too small for this rate\n"; return false; }

        // sample clock
        if (alt_.uac == 2) {
            uint8_t v[4] = {uint8_t(rate), uint8_t(rate >> 8), uint8_t(rate >> 16), uint8_t(rate >> 24)};
            const uint16_t wi = static_cast<uint16_t>((info_.clockId << 8) | info_.acIface);
            if (ctrl(fd_, 0x21, 1, 0x0100, wi, v, 4) < 0) { snprintf(b, sizeof b, "SET_CUR clock failed: errno %d\n", errno); log += b; }
            uint8_t g[4] = {0, 0, 0, 0};
            if (ctrl(fd_, 0xA1, 1, 0x0100, wi, g, 4) == 4) { snprintf(b, sizeof b, "clock reads back %u Hz\n", le32(g)); log += b; }
        } else {
            uint8_t v[3] = {uint8_t(rate), uint8_t(rate >> 8), uint8_t(rate >> 16)};
            if (ctrl(fd_, 0x22, 1, 0x0100, alt_.ep, v, 3) < 0) { snprintf(b, sizeof b, "SET_CUR rate (endpoint) failed: errno %d\n", errno); log += b; }
        }
        usbdevfs_setinterface si{static_cast<unsigned>(alt_.iface), static_cast<unsigned>(alt_.alt)};
        if (ioctl(fd_, USBDEVFS_SETINTERFACE, &si) < 0) { snprintf(b, sizeof b, "SETINTERFACE failed: errno %d\n", errno); log += b; return false; }
        useFb_ = alt_.syncType == 1 && alt_.fbEp != 0;
        fbQ16_ = framesPerPkt_ * 65536.0;
        snprintf(b, sizeof b, "packet %.0f us, %.3f frames/packet, frame %d B, feedback %s\n", pktUs_, framesPerPkt_, frameBytes_, useFb_ ? "yes" : "no");
        log += b;
        stop_.store(false, std::memory_order_release);
        opened_ = true;
        return true;
    }

    uint32_t rate() const { return rate_; }
    const Alt& alt() const { return alt_; }
    bool isOpen() const { return opened_; }
    void requestStop() { stop_.store(true, std::memory_order_release); }
    bool running() const { return running_.load(std::memory_order_acquire); }
    std::string stats() const {
        char b[220];
        snprintf(b, sizeof b, "urbs=%llu errors=%llu pktErr=%llu feedback=%.4f frames/pkt (nominal %.4f) late=%llu", (unsigned long long)urbsDone_.load(), (unsigned long long)urbErrors_.load(),
                 (unsigned long long)pktErrors_.load(), fbQ16Seen_.load() / 65536.0, framesPerPkt_, (unsigned long long)lateReaps_.load());
        return b;
    }
    std::string lastError() const { return err_; }

    /** Blocks until requestStop() or the device disappears. Call from a dedicated high-priority thread. */
    void run(const Render& render) {
        if (!opened_) return;
        running_.store(true, std::memory_order_release);
        fbQ16_ = framesPerPkt_ * 65536.0; acc_ = 0.0;
        pcm_.assign(kRenderMax * 2, 0.0f);

        const size_t outBytes = static_cast<size_t>(kPktsPerUrb) * alt_.maxPkt;
        for (int i = 0; i < kOutUrbs; ++i) {
            Slot& s = out_[i];
            s.isOut = true; s.buf.assign(outBytes, 0);
            s.urb = makeUrb(alt_.ep, kPktsPerUrb, s);
        }
        if (useFb_) {
            for (int i = 0; i < kFbUrbs; ++i) {
                Slot& s = fb_[i];
                s.isOut = false; s.buf.assign(static_cast<size_t>(kFbPkts) * std::max<int>(alt_.fbMaxPkt, 4), 0);
                s.urb = makeUrb(alt_.fbEp, kFbPkts, s);
                for (int k = 0; k < kFbPkts; ++k) s.urb->iso_frame_desc[k].length = std::max<int>(alt_.fbMaxPkt, 4);
                s.urb->buffer_length = s.buf.size();
                submit(s);
            }
        }
        for (int i = 0; i < kOutUrbs; ++i) { fill(out_[i], render); submit(out_[i]); }

        while (!stop_.load(std::memory_order_acquire)) {
            pollfd pf{fd_, POLLOUT, 0};
            ::poll(&pf, 1, 4);
            int reaped = 0;
            for (;;) {
                usbdevfs_urb* u = nullptr;
                if (ioctl(fd_, USBDEVFS_REAPURBNDELAY, &u) < 0) {
                    if (errno == EAGAIN) break;
                    if (errno == ENODEV || errno == ESHUTDOWN) { err_ = "device removed"; stop_.store(true); }
                    else if (errno != EINTR) { err_ = "reap errno " + std::to_string(errno); }
                    break;
                }
                if (!u) break;
                ++reaped;
                Slot* s = static_cast<Slot*>(u->usercontext);
                handle(*s, render);
            }
            if (reaped >= kOutUrbs - 1) lateReaps_.fetch_add(1, std::memory_order_relaxed);   // we were nearly starved
        }

        // cancel everything that is still queued, then collect it
        for (auto& s : out_) if (s.urb) ioctl(fd_, USBDEVFS_DISCARDURB, s.urb);
        for (auto& s : fb_) if (s.urb) ioctl(fd_, USBDEVFS_DISCARDURB, s.urb);
        for (int tries = 0; tries < 200; ++tries) {
            usbdevfs_urb* u = nullptr;
            if (ioctl(fd_, USBDEVFS_REAPURBNDELAY, &u) < 0) { if (errno == EAGAIN) { if (tries > 20) break; ::usleep(1000); continue; } break; }
        }
        for (auto& s : out_) { free(s.urb); s.urb = nullptr; }
        for (auto& s : fb_) { free(s.urb); s.urb = nullptr; }
        usbdevfs_setinterface si{static_cast<unsigned>(alt_.iface), 0u};
        ioctl(fd_, USBDEVFS_SETINTERFACE, &si);      // alternate 0 = streaming off
        running_.store(false, std::memory_order_release);
    }

    void close() {
        if (fd_ >= 0) { ::close(fd_); fd_ = -1; }
        opened_ = false;
    }

private:
    struct Slot {
        usbdevfs_urb* urb = nullptr;
        std::vector<uint8_t> buf;
        bool isOut = true;
    };

    usbdevfs_urb* makeUrb(uint8_t ep, int pkts, Slot& s) {
        const size_t sz = sizeof(usbdevfs_urb) + static_cast<size_t>(pkts) * sizeof(usbdevfs_iso_packet_desc);
        auto* u = static_cast<usbdevfs_urb*>(calloc(1, sz));
        u->type = USBDEVFS_URB_TYPE_ISO;
        u->endpoint = ep;
        u->flags = USBDEVFS_URB_ISO_ASAP;
        u->buffer = s.buf.data();
        u->buffer_length = static_cast<int>(s.buf.size());
        u->number_of_packets = pkts;
        u->usercontext = &s;
        return u;
    }

    void submit(Slot& s) {
        for (int i = 0; i < s.urb->number_of_packets; ++i) { s.urb->iso_frame_desc[i].actual_length = 0; s.urb->iso_frame_desc[i].status = 0; }
        s.urb->actual_length = 0; s.urb->status = 0; s.urb->error_count = 0;
        if (ioctl(fd_, USBDEVFS_SUBMITURB, s.urb) < 0) {
            if (errno == ENODEV || errno == ESHUTDOWN) { err_ = "device removed"; stop_.store(true); }
            else { err_ = "submit errno " + std::to_string(errno); urbErrors_.fetch_add(1, std::memory_order_relaxed); }
        }
    }

    void handle(Slot& s, const Render& render) {
        usbdevfs_urb* u = s.urb;
        if (s.isOut) {
            urbsDone_.fetch_add(1, std::memory_order_relaxed);
            if (u->status != 0 && u->status != -EREMOTEIO) urbErrors_.fetch_add(1, std::memory_order_relaxed);
            for (int i = 0; i < u->number_of_packets; ++i) if (u->iso_frame_desc[i].status != 0) pktErrors_.fetch_add(1, std::memory_order_relaxed);
            if (u->status == -ENODEV || u->status == -ESHUTDOWN) { err_ = "device removed"; stop_.store(true); return; }
            fill(s, render);
            submit(s);
        } else {
            const int slotLen = static_cast<int>(s.buf.size() / kFbPkts);
            for (int i = 0; i < u->number_of_packets; ++i) {
                const auto& pd = u->iso_frame_desc[i];
                if (pd.status != 0 || pd.actual_length < 3) continue;
                const uint8_t* p = s.buf.data() + static_cast<size_t>(i) * slotLen;
                // HS: 16.16 frames per microframe (4 bytes). FS: 10.14 frames per ms (3 bytes) -> same Q16 scale after << 2.
                double q16 = (pd.actual_length >= 4) ? static_cast<double>(le32(p)) : static_cast<double>(le24(p)) * 4.0;
                const double perPkt = q16 * (pktUs_ / (hs_ ? 125.0 : 1000.0));
                const double nominal = framesPerPkt_ * 65536.0;
                if (perPkt > nominal * 0.97 && perPkt < nominal * 1.03) {          // ignore garbage
                    fbQ16_ = fbQ16_ * 0.9 + perPkt * 0.1;
                    fbQ16Seen_.store(static_cast<uint32_t>(std::min(perPkt, 4294967295.0)), std::memory_order_relaxed);
                }
            }
            submit(s);
        }
    }

    // Decides how many frames each packet carries (from the DAC's clock), renders them, converts and queues.
    void fill(Slot& s, const Render& render) {
        usbdevfs_urb* u = s.urb;
        int cnt[kPktsPerUrb];
        size_t total = 0;
        for (int i = 0; i < kPktsPerUrb; ++i) {
            acc_ += fbQ16_ / 65536.0;
            int n = static_cast<int>(acc_);
            acc_ -= n;
            const int cap = alt_.maxPkt / frameBytes_;
            if (n > cap) n = cap;
            cnt[i] = n; total += static_cast<size_t>(n);
        }
        size_t done = 0;
        uint8_t* dst = s.buf.data();
        size_t pktIdx = 0, inPkt = 0;
        std::vector<float>& pcm = pcm_;
        while (done < total) {
            const size_t n = std::min(total - done, kRenderMax);
            render(pcm.data(), n);
            for (size_t f = 0; f < n; ++f) {
                while (pktIdx < kPktsPerUrb && inPkt >= static_cast<size_t>(cnt[pktIdx])) { ++pktIdx; inPkt = 0; }
                if (pktIdx >= kPktsPerUrb) break;
                writeFrame(dst + pktIdx * alt_.maxPkt + inPkt * frameBytes_, pcm[f * 2], pcm[f * 2 + 1]);
                ++inPkt;
            }
            done += n;
        }
        for (int i = 0; i < kPktsPerUrb; ++i) {
            u->iso_frame_desc[i].length = static_cast<unsigned>(cnt[i] * frameBytes_);
            u->iso_frame_desc[i].actual_length = 0; u->iso_frame_desc[i].status = 0;
        }
        // packets are laid out at a fixed stride of maxPkt; tell the kernel the buffer really covers that
        u->buffer_length = static_cast<int>(static_cast<size_t>(kPktsPerUrb) * alt_.maxPkt);
        // The kernel packs iso data back to back, so compact the packets to remove the stride gaps.
        size_t w = 0;
        for (int i = 0; i < kPktsPerUrb; ++i) {
            const size_t len = static_cast<size_t>(cnt[i]) * frameBytes_;
            if (w != static_cast<size_t>(i) * alt_.maxPkt) std::memmove(s.buf.data() + w, s.buf.data() + static_cast<size_t>(i) * alt_.maxPkt, len);
            w += len;
        }
        u->buffer_length = static_cast<int>(w);
    }

    void writeFrame(uint8_t* o, float l, float r) const { packFrame(o, alt_, l, r); }

    int fd_ = -1;
    bool opened_ = false, hs_ = true, useFb_ = false;
    Info info_; Alt alt_;
    uint32_t rate_ = 0;
    double pktUs_ = 1000.0, framesPerPkt_ = 0.0, fbQ16_ = 0.0, acc_ = 0.0;
    int frameBytes_ = 0;
    std::vector<float> pcm_;
    Slot out_[kOutUrbs];
    Slot fb_[kFbUrbs];
    std::atomic<bool> stop_{false}, running_{false};
    std::atomic<uint64_t> urbsDone_{0}, urbErrors_{0}, pktErrors_{0}, lateReaps_{0};
    std::atomic<uint32_t> fbQ16Seen_{0};
    std::string err_;
};

}  // namespace hx::usb
