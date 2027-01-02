// ALAC (Apple Lossless) inside MP4/M4A: a small ISO-BMFF reader (moov/trak/stbl tables) feeds Apple's open-source decoder (Apache 2.0).
// An .m4a that holds AAC is not ours: open() returns false and the platform decoder takes it.
#pragma once
#include "native_decoder.hpp"
#include "third_party/alac/ALACDecoder.h"
#include "third_party/alac/ALACBitUtilities.h"

namespace hx {

class AlacSource final : public PcmSource {
    int fd_;
    std::unique_ptr<ALACDecoder> dec_;
    uint32_t ch_ = 0, rate_ = 0, bits_ = 0, frameLen_ = 0;
    uint64_t total_ = 0, pos_ = 0;
    std::vector<uint64_t> off_;
    std::vector<uint32_t> size_;
    std::vector<uint8_t> cookie_, pkt_, pcm_;
    std::vector<float> tmp_;
    // decoded frame cache
    uint64_t curFrame_ = UINT64_MAX;   // index of packet held in tmp_
    size_t curSamples_ = 0, curUsed_ = 0;
    size_t nextPkt_ = 0;

    struct Rd { const uint8_t* p; size_t n; };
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
    // Finds the first child box of `type` inside [p, p+n); returns body pointer/size and the box start (for the cookie).
    static bool child(const uint8_t* p, size_t n, const char* type, const uint8_t*& body, size_t& bodyN, const uint8_t** boxStart = nullptr, size_t* boxN = nullptr, size_t from = 0) {
        size_t q = from;
        while (q + 8 <= n) {
            uint64_t sz = be32(p + q);
            size_t hdr = 8;
            if (sz == 1) { if (q + 16 > n) return false; sz = be64(p + q + 8); hdr = 16; }
            else if (sz == 0) sz = n - q;
            if (sz < hdr || q + sz > n) return false;
            if (!std::memcmp(p + q + 4, type, 4)) {
                body = p + q + hdr; bodyN = static_cast<size_t>(sz) - hdr;
                if (boxStart) *boxStart = p + q;
                if (boxN) *boxN = static_cast<size_t>(sz);
                return true;
            }
            q += static_cast<size_t>(sz);
        }
        return false;
    }

    bool parseMoov(const uint8_t* moov, size_t moovN) {
        // walk every trak until an audio one with an 'alac' sample entry is found
        size_t q = 0;
        while (q + 8 <= moovN) {
            const uint8_t *tb; size_t tn;
            if (!child(moov, moovN, "trak", tb, tn, nullptr, nullptr, q)) return false;
            q = static_cast<size_t>((tb - moov)) + tn;   // next search starts after this trak
            if (parseTrak(tb, tn)) return true;
        }
        return false;
    }

    bool parseTrak(const uint8_t* trak, size_t trakN) {
        const uint8_t *mdia, *hdlr, *minf, *stbl, *stsd, *stts, *stsz, *stsc, *stco;
        size_t mdiaN, hdlrN, minfN, stblN, stsdN, sttsN, stszN, stscN, stcoN;
        bool co64 = false;
        if (!child(trak, trakN, "mdia", mdia, mdiaN)) return false;
        if (!child(mdia, mdiaN, "hdlr", hdlr, hdlrN) || hdlrN < 12 || std::memcmp(hdlr + 8, "soun", 4) != 0) return false;
        if (!child(mdia, mdiaN, "minf", minf, minfN) || !child(minf, minfN, "stbl", stbl, stblN)) return false;
        if (!child(stbl, stblN, "stsd", stsd, stsdN) || stsdN < 16) return false;
        // stsd: version/flags(4) count(4) then the first sample entry
        const uint8_t* ent = stsd + 8; const size_t entN = stsdN - 8;
        if (entN < 36 || std::memcmp(ent + 4, "alac", 4) != 0) return false;
        const uint32_t entSize = be32(ent);
        if (entSize < 36 || entSize > entN) return false;
        // AudioSampleEntry is 28 bytes after the 8-byte box header (version 0); QuickTime v1/v2 entries are longer.
        const uint16_t ver = (ent[16] << 8) | ent[17];
        const size_t extra = ver == 1 ? 16 : ver == 2 ? 36 : 0;
        const size_t childOff = 36 + extra;
        if (childOff + 8 > entSize) return false;
        const uint8_t* inner; size_t innerN;
        const uint8_t* boxStart; size_t boxN;
        if (!child(ent + childOff, entSize - childOff, "alac", inner, innerN, &boxStart, &boxN)) return false;
        if (boxN < 12 + 24) return false;
        cookie_.assign(boxStart, boxStart + boxN);
        if (!child(stbl, stblN, "stts", stts, sttsN) || !child(stbl, stblN, "stsz", stsz, stszN) ||
            !child(stbl, stblN, "stsc", stsc, stscN)) return false;
        if (!child(stbl, stblN, "stco", stco, stcoN)) { if (!child(stbl, stblN, "co64", stco, stcoN)) return false; co64 = true; }
        // total samples
        if (sttsN < 8) return false;
        const uint32_t ne = be32(stts + 4);
        if (sttsN < 8 + static_cast<uint64_t>(ne) * 8) return false;
        total_ = 0;
        for (uint32_t i = 0; i < ne; ++i) total_ += static_cast<uint64_t>(be32(stts + 8 + i * 8)) * be32(stts + 12 + i * 8);
        // sample sizes
        if (stszN < 12) return false;
        const uint32_t fixed = be32(stsz + 4), count = be32(stsz + 8);
        if (count == 0 || count > 50'000'000u) return false;
        size_.resize(count);
        if (fixed) std::fill(size_.begin(), size_.end(), fixed);
        else {
            if (stszN < 12 + static_cast<uint64_t>(count) * 4) return false;
            for (uint32_t i = 0; i < count; ++i) size_[i] = be32(stsz + 12 + i * 4);
        }
        // chunk offsets
        if (stcoN < 8) return false;
        const uint32_t nChunks = be32(stco + 4);
        const size_t w = co64 ? 8 : 4;
        if (stcoN < 8 + static_cast<uint64_t>(nChunks) * w) return false;
        // sample-to-chunk
        if (stscN < 8) return false;
        const uint32_t nsc = be32(stsc + 4);
        if (nsc == 0 || stscN < 8 + static_cast<uint64_t>(nsc) * 12) return false;
        off_.clear(); off_.reserve(count);
        uint32_t sample = 0;
        for (uint32_t c = 0; c < nChunks && sample < count; ++c) {
            // samples per chunk: last stsc entry whose first_chunk <= c+1
            uint32_t per = 0;
            for (uint32_t e = 0; e < nsc; ++e) { if (be32(stsc + 8 + e * 12) <= c + 1) per = be32(stsc + 12 + e * 12); else break; }
            uint64_t o = co64 ? be64(stco + 8 + c * 8) : be32(stco + 8 + c * 4);
            for (uint32_t k = 0; k < per && sample < count; ++k, ++sample) { off_.push_back(o); o += size_[sample]; }
        }
        if (off_.size() != count) return false;
        return true;
    }

    bool decodePacket(size_t idx) {
        if (idx >= off_.size()) return false;
        const uint32_t sz = size_[idx];
        if (sz == 0 || sz > (1u << 24)) return false;
        pkt_.resize(sz + 8);
        if (!preadAll(pkt_.data(), sz, off_[idx])) return false;
        BitBuffer bb;
        BitBufferInit(&bb, pkt_.data(), sz);
        uint32_t outN = 0;
        if (dec_->Decode(&bb, pcm_.data(), frameLen_, ch_, &outN) != 0 || outN == 0 || outN > frameLen_) return false;
        const size_t cnt = static_cast<size_t>(outN) * ch_;
        tmp_.resize(cnt);
        const uint8_t* s = pcm_.data();
        switch (bits_) {
            case 16: { const float k = 1.0f / 32768.0f; for (size_t i = 0; i < cnt; ++i) tmp_[i] = static_cast<int16_t>(s[i * 2] | (s[i * 2 + 1] << 8)) * k; break; }
            case 20: case 24: { const float k = 1.0f / 8388608.0f;
                for (size_t i = 0; i < cnt; ++i) { int32_t v = (s[i * 3] | (s[i * 3 + 1] << 8) | (s[i * 3 + 2] << 16)); v = (v << 8) >> 8; tmp_[i] = v * k; } break; }
            default: { const double k = 1.0 / 2147483648.0;
                for (size_t i = 0; i < cnt; ++i) { const int32_t v = static_cast<int32_t>(s[i * 4] | (s[i * 4 + 1] << 8) | (s[i * 4 + 2] << 16) | (static_cast<uint32_t>(s[i * 4 + 3]) << 24)); tmp_[i] = static_cast<float>(v * k); } break; }
        }
        curSamples_ = outN; curUsed_ = 0; curFrame_ = idx;
        return true;
    }
public:
    explicit AlacSource(int fd) : fd_(fd) {}
    ~AlacSource() override { if (fd_ >= 0) ::close(fd_); }

    bool open() {
        uint8_t h[8];
        if (!preadAll(h, 8, 0) || std::memcmp(h + 4, "ftyp", 4) != 0) return false;
        const uint64_t fileEnd = static_cast<uint64_t>(::lseek(fd_, 0, SEEK_END));
        uint64_t p = 0;
        std::vector<uint8_t> moov;
        while (p + 8 <= fileEnd) {
            uint8_t b[16];
            if (!preadAll(b, 8, p)) return false;
            uint64_t sz = be32(b); size_t hdr = 8;
            if (sz == 1) { if (!preadAll(b + 8, 8, p + 8)) return false; sz = be64(b + 8); hdr = 16; }
            else if (sz == 0) sz = fileEnd - p;
            if (sz < hdr) return false;
            if (!std::memcmp(b + 4, "moov", 4)) {
                const uint64_t bn = sz - hdr;
                if (bn == 0 || bn > (96ull << 20)) return false;
                moov.resize(static_cast<size_t>(bn));
                if (!preadAll(moov.data(), moov.size(), p + hdr)) return false;
                break;
            }
            p += sz;
        }
        if (moov.empty() || !parseMoov(moov.data(), moov.size())) return false;
        dec_ = std::make_unique<ALACDecoder>();
        if (dec_->Init(cookie_.data(), static_cast<uint32_t>(cookie_.size())) != 0) return false;
        ch_ = dec_->mConfig.numChannels; rate_ = dec_->mConfig.sampleRate;
        bits_ = dec_->mConfig.bitDepth; frameLen_ = dec_->mConfig.frameLength;
        if (ch_ < 1 || ch_ > 2 || rate_ < 1000 || frameLen_ < 16 || frameLen_ > (1u << 20)) return false;
        if (bits_ != 16 && bits_ != 20 && bits_ != 24 && bits_ != 32) return false;
        pcm_.assign(static_cast<size_t>(frameLen_) * ch_ * 4 + 16, 0);
        if (total_ == 0) total_ = static_cast<uint64_t>(off_.size()) * frameLen_;
        return true;
    }

    uint32_t rate() const override { return rate_; }
    uint32_t channels() const override { return ch_; }
    uint32_t bits() const override { return bits_; }
    uint64_t totalFrames() const override { return total_; }
    uint64_t position() const override { return pos_; }
    const char* kind() const override { return "ALAC"; }

    bool seek(uint64_t fr) override {
        if (fr > total_) return false;
        const size_t idx = static_cast<size_t>(fr / frameLen_);
        if (idx >= off_.size()) { pos_ = total_; curFrame_ = UINT64_MAX; nextPkt_ = off_.size(); return true; }
        if (!decodePacket(idx)) return false;
        curUsed_ = static_cast<size_t>(fr % frameLen_);
        if (curUsed_ > curSamples_) curUsed_ = curSamples_;
        nextPkt_ = idx + 1;
        pos_ = fr;
        return true;
    }

    size_t readStereo(float* out, size_t frames) override {
        size_t done = 0;
        while (done < frames) {
            if (curFrame_ == UINT64_MAX || curUsed_ >= curSamples_) {
                if (nextPkt_ >= off_.size() || !decodePacket(nextPkt_)) break;
                ++nextPkt_;
            }
            const size_t n = std::min(frames - done, curSamples_ - curUsed_);
            foldToStereo(tmp_.data() + curUsed_ * ch_, ch_, n, out + done * 2);
            curUsed_ += n; done += n;
        }
        pos_ += done;
        return done;
    }
};

} // namespace hx
