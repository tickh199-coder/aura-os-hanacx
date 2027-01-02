// AIFF / AIFF-C (big-endian PCM 8..32 bit int, "sowt" little-endian, fl32/fl64 float, any rate, 1..8 channels).
#pragma once
#include "native_decoder.hpp"

namespace hx {

class AiffSource final : public PcmSource {
    int fd_;
    uint32_t ch_ = 0, bits_ = 0, rate_ = 0, bytesPer_ = 0;
    uint64_t frames_ = 0, dataOff_ = 0, pos_ = 0;
    bool little_ = false, float_ = false;
    std::vector<uint8_t> raw_;
    std::vector<float> tmp_;

    static uint32_t be32(const uint8_t* p) { return (static_cast<uint32_t>(p[0]) << 24) | (p[1] << 16) | (p[2] << 8) | p[3]; }
    bool preadAll(void* b, size_t n, uint64_t off) const {
        size_t got = 0;
        while (got < n) {
            const ssize_t r = ::pread(fd_, static_cast<char*>(b) + got, n - got, static_cast<off_t>(off + got));
            if (r <= 0) return false;
            got += static_cast<size_t>(r);
        }
        return true;
    }
    // IEEE 754 80-bit extended (big-endian) -> integer rate
    static double ext80(const uint8_t* p) {
        const int sign = p[0] >> 7;
        const int exp = ((p[0] & 0x7F) << 8) | p[1];
        uint64_t mant = 0;
        for (int i = 0; i < 8; ++i) mant = (mant << 8) | p[2 + i];
        if (exp == 0 && mant == 0) return 0.0;
        if (exp == 0x7FFF) return 0.0;
        const double v = std::ldexp(static_cast<double>(mant), exp - 16383 - 63);
        return sign ? -v : v;
    }
public:
    explicit AiffSource(int fd) : fd_(fd) {}
    ~AiffSource() override { if (fd_ >= 0) ::close(fd_); }

    bool open() {
        uint8_t h[12];
        if (!preadAll(h, 12, 0) || std::memcmp(h, "FORM", 4) != 0) return false;
        const bool aifc = std::memcmp(h + 8, "AIFC", 4) == 0;
        if (!aifc && std::memcmp(h + 8, "AIFF", 4) != 0) return false;
        const uint64_t fileEnd = static_cast<uint64_t>(::lseek(fd_, 0, SEEK_END));
        uint64_t p = 12;
        bool gotComm = false, gotData = false;
        while (p + 8 <= fileEnd && !(gotComm && gotData)) {
            uint8_t c[8];
            if (!preadAll(c, 8, p)) break;
            const uint64_t sz = be32(c + 4);
            const uint64_t body = p + 8;
            if (!std::memcmp(c, "COMM", 4) && sz >= 18) {
                uint8_t v[26] = {0};
                if (!preadAll(v, static_cast<size_t>(std::min<uint64_t>(sz, 26)), body)) return false;
                ch_ = (v[0] << 8) | v[1];
                frames_ = be32(v + 2);
                bits_ = (v[6] << 8) | v[7];
                rate_ = static_cast<uint32_t>(ext80(v + 8) + 0.5);
                if (aifc) {
                    if (sz < 22) return false;
                    if (!std::memcmp(v + 18, "NONE", 4) || !std::memcmp(v + 18, "twos", 4)) {}
                    else if (!std::memcmp(v + 18, "sowt", 4)) little_ = true;
                    else if (!std::memcmp(v + 18, "fl32", 4) || !std::memcmp(v + 18, "FL32", 4)) float_ = true;
                    else if (!std::memcmp(v + 18, "fl64", 4) || !std::memcmp(v + 18, "FL64", 4)) float_ = true;
                    else return false;   // ima4, ulaw, alaw ... not supported
                }
                gotComm = true;
            } else if (!std::memcmp(c, "SSND", 4) && sz >= 8) {
                uint8_t v[8];
                if (!preadAll(v, 8, body)) return false;
                dataOff_ = body + 8 + be32(v);
                gotData = true;
                if (!gotComm) { /* frames come from COMM; keep scanning */ }
            }
            p = body + sz + (sz & 1);
        }
        if (!gotComm || !gotData) return false;
        if (ch_ < 1 || ch_ > 8 || rate_ < 1000 || rate_ > 1536000) return false;
        if (float_) { if (bits_ != 32 && bits_ != 64) return false; }
        else if (bits_ < 1 || bits_ > 32) return false;
        bytesPer_ = (bits_ + 7) / 8;
        const uint64_t avail = dataOff_ < fileEnd ? (fileEnd - dataOff_) / (static_cast<uint64_t>(bytesPer_) * ch_) : 0;
        if (frames_ == 0 || frames_ > avail) frames_ = avail;   // truncated or streamed file
        return frames_ > 0;
    }

    uint32_t rate() const override { return rate_; }
    uint32_t channels() const override { return ch_; }
    uint32_t bits() const override { return bits_; }
    uint64_t totalFrames() const override { return frames_; }
    uint64_t position() const override { return pos_; }
    bool seek(uint64_t fr) override { if (fr > frames_) return false; pos_ = fr; return true; }
    const char* kind() const override { return "AIFF"; }

    size_t readStereo(float* out, size_t frames) override {
        frames = std::min<uint64_t>(frames, frames_ - pos_);
        if (frames == 0) return 0;
        const size_t bytes = frames * ch_ * bytesPer_;
        raw_.resize(bytes);
        if (!preadAll(raw_.data(), bytes, dataOff_ + pos_ * ch_ * bytesPer_)) return 0;
        const size_t n = frames * ch_;
        tmp_.resize(n);
        const uint8_t* s = raw_.data();
        float* d = tmp_.data();
        if (float_) {
            for (size_t i = 0; i < n; ++i) {
                if (bits_ == 32) {
                    uint32_t u = little_ ? (s[0] | (s[1] << 8) | (s[2] << 16) | (static_cast<uint32_t>(s[3]) << 24)) : be32(s);
                    float f; std::memcpy(&f, &u, 4); d[i] = std::isfinite(f) ? f : 0.0f; s += 4;
                } else {
                    uint64_t u = 0;
                    for (int k = 0; k < 8; ++k) u = (u << 8) | s[little_ ? 7 - k : k];
                    double f; std::memcpy(&f, &u, 8); d[i] = std::isfinite(f) ? static_cast<float>(f) : 0.0f; s += 8;
                }
            }
        } else {
            const double scale = 1.0 / static_cast<double>(1ull << (bytesPer_ * 8 - 1));
            for (size_t i = 0; i < n; ++i) {
                uint32_t u = 0;
                for (uint32_t k = 0; k < bytesPer_; ++k) u = (u << 8) | s[little_ ? bytesPer_ - 1 - k : k];
                // sign-extend from the top of the container; AIFF 8-bit is signed
                const int32_t v = static_cast<int32_t>(u << (32 - bytesPer_ * 8)) >> (32 - bytesPer_ * 8);
                d[i] = static_cast<float>(v * scale);
                s += bytesPer_;
            }
        }
        foldToStereo(tmp_.data(), ch_, frames, out);
        pos_ += frames;
        return frames;
    }
};

} // namespace hx
