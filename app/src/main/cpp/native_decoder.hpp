// In-app decoders that hand out interleaved STEREO float no matter what the file holds:
//   FLAC (up to 32-bit, any rate), WAV/RF64-less RIFF (8/16/24/32-bit int, 32/64-bit float, any rate), DSD (DSF + DFF/DSDIFF).
// DSD is turned into 176.4 / 192 kHz PCM with a linear-phase Kaiser FIR evaluated through per-byte lookup tables, so a DSD64
// file costs about 64 table reads per output sample and channel.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <atomic>
#include <cstring>
#include <memory>
#include <string>
#include <vector>
#include <unistd.h>

#include "third_party/dr_flac.h"
#include "third_party/dr_wav.h"

namespace hx {

class PcmSource {
public:
    virtual ~PcmSource() = default;
    virtual uint32_t rate() const = 0;
    virtual uint32_t channels() const = 0;
    virtual uint32_t bits() const = 0;
    virtual uint64_t totalFrames() const = 0;
    virtual uint64_t position() const = 0;
    virtual bool seek(uint64_t frame) = 0;
    virtual size_t readStereo(float* out, size_t frames) = 0;   // returns frames produced, 0 = end
    virtual const char* kind() const = 0;
};

inline void foldToStereo(const float* in, uint32_t ch, size_t frames, float* out) {
    if (ch == 2) { std::memcpy(out, in, frames * 2 * sizeof(float)); return; }
    for (size_t f = 0; f < frames; ++f) {
        const float* p = in + f * ch;
        float l, r;
        if (ch == 1) { l = r = p[0]; }
        else {
            // FL FR FC LFE BL BR (SL SR): centre and surrounds fold into the front pair, LFE is dropped.
            const float fc = ch > 2 ? p[2] : 0.0f;
            const float bl = ch > 4 ? p[4] : 0.0f, br = ch > 5 ? p[5] : 0.0f;
            const float sl = ch > 6 ? p[6] : 0.0f, sr = ch > 7 ? p[7] : 0.0f;
            const float norm = 1.0f / 2.4142f;
            l = (p[0] + 0.7071f * fc + 0.7071f * bl + 0.7071f * sl) * norm;
            r = (p[1] + 0.7071f * fc + 0.7071f * br + 0.7071f * sr) * norm;
        }
        out[f * 2] = l; out[f * 2 + 1] = r;
    }
}

struct FdIo {
    int fd = -1;
    static size_t rd(void* u, void* b, size_t n) {
        auto* s = static_cast<FdIo*>(u);
        size_t got = 0;
        while (got < n) {
            const ssize_t r = ::read(s->fd, static_cast<char*>(b) + got, n - got);
            if (r <= 0) break;
            got += static_cast<size_t>(r);
        }
        return got;
    }
    static int whence(int o) { return o == 0 ? SEEK_SET : o == 1 ? SEEK_CUR : SEEK_END; }
    static drflac_bool32 flacSeek(void* u, int off, drflac_seek_origin o) {
        return ::lseek(static_cast<FdIo*>(u)->fd, off, whence(static_cast<int>(o))) >= 0 ? DRFLAC_TRUE : DRFLAC_FALSE;
    }
    static drflac_bool32 flacTell(void* u, drflac_int64* c) {
        const off_t p = ::lseek(static_cast<FdIo*>(u)->fd, 0, SEEK_CUR);
        if (p < 0) return DRFLAC_FALSE;
        *c = p; return DRFLAC_TRUE;
    }
    static drwav_bool32 wavSeek(void* u, int off, drwav_seek_origin o) {
        return ::lseek(static_cast<FdIo*>(u)->fd, off, whence(static_cast<int>(o))) >= 0 ? DRWAV_TRUE : DRWAV_FALSE;
    }
    static drwav_bool32 wavTell(void* u, drwav_int64* c) {
        const off_t p = ::lseek(static_cast<FdIo*>(u)->fd, 0, SEEK_CUR);
        if (p < 0) return DRWAV_FALSE;
        *c = p; return DRWAV_TRUE;
    }
};

class FlacSource final : public PcmSource {
    FdIo io_; drflac* f_ = nullptr; std::vector<float> tmp_; uint64_t pos_ = 0;
public:
    explicit FlacSource(int fd) { io_.fd = fd; }
    ~FlacSource() override { if (f_) drflac_close(f_); if (io_.fd >= 0) ::close(io_.fd); }
    bool open() {
        ::lseek(io_.fd, 0, SEEK_SET);
        f_ = drflac_open(FdIo::rd, FdIo::flacSeek, FdIo::flacTell, &io_, nullptr);
        return f_ != nullptr && f_->channels > 0 && f_->sampleRate > 0;
    }
    uint32_t rate() const override { return f_->sampleRate; }
    uint32_t channels() const override { return f_->channels; }
    uint32_t bits() const override { return f_->bitsPerSample; }
    uint64_t totalFrames() const override { return f_->totalPCMFrameCount; }
    uint64_t position() const override { return pos_; }
    bool seek(uint64_t fr) override { if (!drflac_seek_to_pcm_frame(f_, fr)) return false; pos_ = fr; return true; }
    size_t readStereo(float* out, size_t frames) override {
        const uint32_t ch = f_->channels;
        if (ch == 2) { const size_t n = drflac_read_pcm_frames_f32(f_, frames, out); pos_ += n; return n; }
        tmp_.resize(frames * ch);
        const size_t n = drflac_read_pcm_frames_f32(f_, frames, tmp_.data());
        foldToStereo(tmp_.data(), ch, n, out); pos_ += n; return n;
    }
    const char* kind() const override { return "FLAC"; }
};

class WavSource final : public PcmSource {
    FdIo io_; drwav w_{}; bool ok_ = false; std::vector<float> tmp_; uint64_t pos_ = 0;
public:
    explicit WavSource(int fd) { io_.fd = fd; }
    ~WavSource() override { if (ok_) drwav_uninit(&w_); if (io_.fd >= 0) ::close(io_.fd); }
    bool open() {
        ::lseek(io_.fd, 0, SEEK_SET);
        ok_ = drwav_init(&w_, FdIo::rd, FdIo::wavSeek, FdIo::wavTell, &io_, nullptr) == DRWAV_TRUE;
        return ok_ && w_.channels > 0 && w_.sampleRate > 0;
    }
    uint32_t rate() const override { return w_.sampleRate; }
    uint32_t channels() const override { return w_.channels; }
    uint32_t bits() const override { return w_.bitsPerSample; }
    uint64_t totalFrames() const override { return w_.totalPCMFrameCount; }
    uint64_t position() const override { return pos_; }
    bool seek(uint64_t fr) override { if (!drwav_seek_to_pcm_frame(&w_, fr)) return false; pos_ = fr; return true; }
    size_t readStereo(float* out, size_t frames) override {
        const uint32_t ch = w_.channels;
        if (ch == 2) { const size_t n = drwav_read_pcm_frames_f32(&w_, frames, out); pos_ += n; return n; }
        tmp_.resize(frames * ch);
        const size_t n = drwav_read_pcm_frames_f32(&w_, frames, tmp_.data());
        foldToStereo(tmp_.data(), ch, n, out); pos_ += n; return n;
    }
    const char* kind() const override { return "WAV"; }
};

// ---------------------------------------------------------------------------------------------------------------------
// Highest PCM rate a DSD file may be converted to. DSD64 always becomes 176.4/192 kHz; DSD128/256 go up (352.8 / 705.6 kHz ...)
// as far as this limit allows (set from the USB DAC's real capabilities; default keeps the old 176.4/192 kHz ceiling).
inline std::atomic<uint32_t> g_dsdMaxOutRate{192000};

// DSD (DSF / DSDIFF) -> PCM
class DsdSource final : public PcmSource {
    int fd_;
    bool dsf_ = true, lsbFirst_ = true;
    uint32_t ch_ = 2, dsdRate_ = 0, outRate_ = 0, dec_ = 16, blockSize_ = 4096;
    uint64_t bitsPerCh_ = 0, dataOff_ = 0, dataBytes_ = 0, bytesPerCh_ = 0, total_ = 0, pos_ = 0;
    size_t nb_ = 0, db_ = 0;                      // FIR length in bytes, decimation in bytes
    std::vector<float> table_;                    // [nb_][256]
    std::vector<std::vector<uint8_t>> bytes_;     // per channel scratch
    std::vector<uint8_t> raw_;

    static uint32_t le32(const uint8_t* p) { return p[0] | (p[1] << 8) | (p[2] << 16) | (static_cast<uint32_t>(p[3]) << 24); }
    static uint64_t le64(const uint8_t* p) { return le32(p) | (static_cast<uint64_t>(le32(p + 4)) << 32); }
    static uint32_t be32(const uint8_t* p) { return (static_cast<uint32_t>(p[0]) << 24) | (p[1] << 16) | (p[2] << 8) | p[3]; }
    static uint64_t be64(const uint8_t* p) { return (static_cast<uint64_t>(be32(p)) << 32) | be32(p + 4); }
    bool preadAll(void* b, size_t n, uint64_t off) const {
        size_t got = 0;
        while (got < n) {
            const ssize_t r = ::pread(fd_, static_cast<char*>(b) + got, n - got, static_cast<off_t>(off + got));
            if (r <= 0) return false;
            got += static_cast<size_t>(r);
        }
        return true;
    }

    bool parseDsf() {
        uint8_t h[28];
        if (!preadAll(h, 28, 0) || std::memcmp(h, "DSD ", 4) != 0) return false;
        uint64_t off = le64(h + 20);   // pointer to metadata, unused
        (void)off;
        uint8_t f[52];
        if (!preadAll(f, 52, 28) || std::memcmp(f, "fmt ", 4) != 0) return false;
        ch_ = le32(f + 24);
        dsdRate_ = le32(f + 28);
        const uint32_t bps = le32(f + 32);
        bitsPerCh_ = le64(f + 36);
        blockSize_ = le32(f + 44);
        lsbFirst_ = (bps == 1);
        // "data" chunk follows the fmt chunk (chunk size from the fmt header).
        const uint64_t fmtSize = le64(f + 4);
        uint8_t d[12];
        const uint64_t dOff = 28 + fmtSize;
        if (!preadAll(d, 12, dOff) || std::memcmp(d, "data", 4) != 0) return false;
        dataOff_ = dOff + 12;
        dataBytes_ = le64(d + 4) - 12;
        dsf_ = true;
        return ch_ >= 1 && ch_ <= 8 && blockSize_ >= 1 && blockSize_ <= (1u << 20);
    }

    bool parseDff() {
        uint8_t h[16];
        if (!preadAll(h, 16, 0) || std::memcmp(h, "FRM8", 4) != 0) return false;
        uint8_t form[4];
        if (!preadAll(form, 4, 12) || std::memcmp(form, "DSD ", 4) != 0) return false;
        const uint64_t end = std::min<uint64_t>(be64(h + 4) + 12, static_cast<uint64_t>(::lseek(fd_, 0, SEEK_END)));
        uint64_t p = 16;
        bool gotData = false;
        while (p + 12 <= end && !gotData) {
            uint8_t c[12];
            if (!preadAll(c, 12, p)) break;
            const uint64_t sz = be64(c + 4);
            const uint64_t body = p + 12;
            if (std::memcmp(c, "PROP", 4) == 0) {
                uint8_t t[4];
                if (!preadAll(t, 4, body) || std::memcmp(t, "SND ", 4) != 0) return false;
                uint64_t q = body + 4;
                while (q + 12 <= body + sz) {
                    uint8_t s[12];
                    if (!preadAll(s, 12, q)) break;
                    const uint64_t ssz = be64(s + 4);
                    if (std::memcmp(s, "FS  ", 4) == 0) { uint8_t v[4]; if (preadAll(v, 4, q + 12)) dsdRate_ = be32(v); }
                    else if (std::memcmp(s, "CHNL", 4) == 0) { uint8_t v[2]; if (preadAll(v, 2, q + 12)) ch_ = (v[0] << 8) | v[1]; }
                    else if (std::memcmp(s, "CMPR", 4) == 0) { uint8_t v[4]; if (!preadAll(v, 4, q + 12) || std::memcmp(v, "DSD ", 4) != 0) return false; }   // DST is compressed
                    q += 12 + ssz + (ssz & 1);
                }
            } else if (std::memcmp(c, "DSD ", 4) == 0) {
                dataOff_ = body; dataBytes_ = sz; gotData = true;
            }
            p = body + sz + (sz & 1);
        }
        if (!gotData || ch_ < 1 || ch_ > 8 || dsdRate_ == 0) return false;
        bitsPerCh_ = dataBytes_ / ch_ * 8;
        dsf_ = false; lsbFirst_ = false;
        return true;
    }

    void buildFilter() {
        const uint32_t base = (dsdRate_ % 44100 == 0) ? 176400u : 192000u;
        // dsdRate/16 is the best fit (same filter length as DSD64 -> 176.4 kHz, so CPU per second of music does not grow);
        // halve only while it exceeds what the sink can take, never below the 176.4/192 kHz base.
        outRate_ = dsdRate_ / 16;
        const uint32_t maxOut = g_dsdMaxOutRate.load(std::memory_order_relaxed);
        while (outRate_ > maxOut && outRate_ / 2 >= base) outRate_ /= 2;
        if (outRate_ < base) outRate_ = base;
        dec_ = dsdRate_ / outRate_;
        db_ = dec_ / 8;
        nb_ = static_cast<size_t>(dec_) * 4;                    // taps = 32 * D bits
        const size_t taps = nb_ * 8;
        std::vector<double> h(taps);
        const double fc = 0.20 * static_cast<double>(outRate_) / static_cast<double>(dsdRate_);   // ~35 kHz at 176.4 kHz out
        const double beta = 9.0;
        auto i0 = [](double x) { double s = 1, t = 1; for (int k = 1; k < 40; ++k) { t *= (x / (2 * k)) * (x / (2 * k)); s += t; } return s; };
        double sum = 0;
        const double M = static_cast<double>(taps - 1) / 2.0;
        for (size_t n = 0; n < taps; ++n) {
            const double x = static_cast<double>(n) - M;
            const double sinc = x == 0 ? 2 * fc : std::sin(2 * M_PI * fc * x) / (M_PI * x);
            const double r = x / M;
            h[n] = sinc * i0(beta * std::sqrt(std::max(0.0, 1 - r * r))) / i0(beta);
            sum += h[n];
        }
        for (auto& v : h) v /= sum;
        // table[k][byte] = sum over the 8 bits of that byte of (bit ? +1 : -1) * h[tap]; taps run oldest -> newest.
        table_.assign(nb_ * 256, 0.0f);
        for (size_t k = 0; k < nb_; ++k)
            for (int b = 0; b < 256; ++b) {
                double a = 0;
                for (int j = 0; j < 8; ++j) {
                    const int bit = lsbFirst_ ? ((b >> j) & 1) : ((b >> (7 - j)) & 1);   // j-th bit in time order
                    a += (bit ? 1.0 : -1.0) * h[k * 8 + j];
                }
                table_[k * 256 + b] = static_cast<float>(a);
            }
    }

    // Loads bytes [from, from + n) of channel `c` (indices outside the data read as the DSD "silence" pattern 0x69).
    void loadBytes(uint32_t c, int64_t from, size_t n, uint8_t* dst) {
        const uint8_t kSilence = 0x69;
        for (size_t i = 0; i < n;) {
            const int64_t p = from + static_cast<int64_t>(i);
            if (p < 0 || static_cast<uint64_t>(p) >= bytesPerCh_) { dst[i++] = kSilence; continue; }
            if (dsf_) {
                const uint64_t blk = static_cast<uint64_t>(p) / blockSize_, inBlk = static_cast<uint64_t>(p) % blockSize_;
                const size_t take = std::min<size_t>(n - i, std::min<uint64_t>(blockSize_ - inBlk, bytesPerCh_ - static_cast<uint64_t>(p)));
                const uint64_t fo = dataOff_ + (blk * ch_ + c) * blockSize_ + inBlk;
                if (!preadAll(dst + i, take, fo)) std::memset(dst + i, kSilence, take);
                i += take;
            } else {
                const size_t take = std::min<size_t>(n - i, 4096);
                const size_t room = std::min<uint64_t>(take, bytesPerCh_ - static_cast<uint64_t>(p));
                raw_.resize(room * ch_);
                if (!preadAll(raw_.data(), room * ch_, dataOff_ + static_cast<uint64_t>(p) * ch_)) { std::memset(dst + i, kSilence, room); }
                else for (size_t k = 0; k < room; ++k) dst[i + k] = raw_[k * ch_ + c];
                i += room;
            }
        }
    }

public:
    explicit DsdSource(int fd) : fd_(fd) {}
    ~DsdSource() override { if (fd_ >= 0) ::close(fd_); }
    bool open() {
        uint8_t m[4];
        if (!preadAll(m, 4, 0)) return false;
        if (std::memcmp(m, "DSD ", 4) == 0) { if (!parseDsf()) return false; }
        else if (std::memcmp(m, "FRM8", 4) == 0) { if (!parseDff()) return false; }
        else return false;
        if (dsdRate_ < 2822400 || (dsdRate_ % 2822400 != 0 && dsdRate_ % 3072000 != 0)) return false;
        const uint32_t base = dsdRate_ % 44100 == 0 ? 176400u : 192000u;
        if (dsdRate_ % base != 0 || (dsdRate_ / base) % 8 != 0) return false;
        bytesPerCh_ = bitsPerCh_ / 8;
        buildFilter();
        total_ = (bytesPerCh_ * 8) / dec_;
        bytes_.assign(ch_, {});
        return total_ > 0;
    }
    uint32_t rate() const override { return outRate_; }
    uint32_t channels() const override { return ch_; }
    uint32_t bits() const override { return 1; }
    uint64_t totalFrames() const override { return total_; }
    uint64_t position() const override { return pos_; }
    bool seek(uint64_t fr) override { pos_ = std::min(fr, total_); return true; }
    const char* kind() const override { return "DSD"; }

    size_t readStereo(float* out, size_t frames) override {
        const size_t n = static_cast<size_t>(std::min<uint64_t>(frames, total_ - pos_));
        if (n == 0) return 0;
        // Output j needs the nb_ bytes ending at byte (j+1)*db_ - 1.
        const int64_t first = static_cast<int64_t>(pos_ * db_) + static_cast<int64_t>(db_) - static_cast<int64_t>(nb_);
        const size_t span = nb_ - db_ + n * db_;
        for (uint32_t c = 0; c < ch_; ++c) { bytes_[c].resize(span); loadBytes(c, first, span, bytes_[c].data()); }
        std::vector<float> one(n * ch_);
        for (uint32_t c = 0; c < ch_; ++c) {
            const uint8_t* b = bytes_[c].data();
            for (size_t j = 0; j < n; ++j) {
                const uint8_t* w = b + j * db_;
                float acc = 0.0f;
                for (size_t k = 0; k < nb_; ++k) acc += table_[k * 256 + w[k]];
                one[j * ch_ + c] = acc;
            }
        }
        foldToStereo(one.data(), ch_, n, out);
        pos_ += n;
        return n;
    }
};

} // namespace hx
#include "decoder_aiff.hpp"
#include "decoder_wavpack.hpp"
#include "decoder_alac.hpp"
namespace hx {

// Sniffs the magic bytes (the file extension is not trusted: content:// URIs often have none). Takes ownership of fd.
inline std::unique_ptr<PcmSource> openSource(int fd) {
    uint8_t m[12] = {0};
    if (::pread(fd, m, 12, 0) < 12) { ::close(fd); return nullptr; }
    if (!std::memcmp(m, "fLaC", 4)) { auto s = std::make_unique<FlacSource>(fd); if (s->open()) return s; return nullptr; }
    if (!std::memcmp(m, "RIFF", 4) && !std::memcmp(m + 8, "WAVE", 4)) { auto s = std::make_unique<WavSource>(fd); if (s->open()) return s; return nullptr; }
    if (!std::memcmp(m, "FORM", 4) && (!std::memcmp(m + 8, "AIFF", 4) || !std::memcmp(m + 8, "AIFC", 4))) { auto s = std::make_unique<AiffSource>(fd); if (s->open()) return s; return nullptr; }
    if (!std::memcmp(m + 4, "ftyp", 4)) { auto s = std::make_unique<AlacSource>(fd); if (s->open()) return s; return nullptr; }
    if (!std::memcmp(m, "wvpk", 4)) { auto s = std::make_unique<WvSource>(fd); if (s->open()) return s; return nullptr; }
    if (!std::memcmp(m, "DSD ", 4) || !std::memcmp(m, "FRM8", 4)) { auto s = std::make_unique<DsdSource>(fd); if (s->open()) return s; return nullptr; }
    ::close(fd);
    return nullptr;
}

} // namespace hx
