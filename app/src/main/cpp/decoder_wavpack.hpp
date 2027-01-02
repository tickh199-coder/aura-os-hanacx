// WavPack (.wv): lossless, hybrid-lossy (without the .wvc correction file) and DSD-as-PCM, via libwavpack (BSD), read through the fd.
#pragma once
#include "native_decoder.hpp"
#include "third_party/wavpack/include/wavpack.h"

namespace hx {

class WvSource final : public PcmSource {
    struct Io { int fd; };
    Io io_{};
    WavpackContext* w_ = nullptr;
    uint32_t ch_ = 0, rate_ = 0, bits_ = 0;
    uint64_t total_ = 0, pos_ = 0;
    bool float_ = false;
    std::vector<int32_t> raw_;
    std::vector<float> tmp_;

    static int32_t rdBytes(void* id, void* data, int32_t n) {
        const int fd = static_cast<Io*>(id)->fd;
        int32_t got = 0;
        while (got < n) {
            const ssize_t r = ::read(fd, static_cast<char*>(data) + got, static_cast<size_t>(n - got));
            if (r <= 0) break;
            got += static_cast<int32_t>(r);
        }
        return got;
    }
    static int32_t wrBytes(void*, void*, int32_t) { return 0; }
    static int64_t getPos(void* id) { return ::lseek(static_cast<Io*>(id)->fd, 0, SEEK_CUR); }
    static int setAbs(void* id, int64_t p) { return ::lseek(static_cast<Io*>(id)->fd, static_cast<off_t>(p), SEEK_SET) < 0 ? -1 : 0; }
    static int setRel(void* id, int64_t d, int mode) {
        return ::lseek(static_cast<Io*>(id)->fd, static_cast<off_t>(d), mode == SEEK_SET ? SEEK_SET : mode == SEEK_CUR ? SEEK_CUR : SEEK_END) < 0 ? -1 : 0;
    }
    static int pushBack(void* id, int c) { return ::lseek(static_cast<Io*>(id)->fd, -1, SEEK_CUR) < 0 ? -1 : c; }
    static int64_t getLen(void* id) {
        const int fd = static_cast<Io*>(id)->fd;
        const off_t cur = ::lseek(fd, 0, SEEK_CUR);
        const off_t end = ::lseek(fd, 0, SEEK_END);
        ::lseek(fd, cur, SEEK_SET);
        return end;
    }
    static int canSeek(void*) { return 1; }
    static int truncHere(void*) { return -1; }
    static int closeIo(void*) { return 0; }
public:
    explicit WvSource(int fd) { io_.fd = fd; }
    ~WvSource() override { if (w_) WavpackCloseFile(w_); if (io_.fd >= 0) ::close(io_.fd); }

    bool open() {
        static WavpackStreamReader64 rd = { rdBytes, wrBytes, getPos, setAbs, setRel, pushBack, getLen, canSeek, truncHere, closeIo };
        ::lseek(io_.fd, 0, SEEK_SET);
        char err[96] = {0};
        w_ = WavpackOpenFileInputEx64(&rd, &io_, nullptr, err, OPEN_NORMALIZE, 0);
        if (!w_) return false;
        ch_ = static_cast<uint32_t>(WavpackGetNumChannels(w_));
        rate_ = WavpackGetSampleRate(w_);
        bits_ = static_cast<uint32_t>(WavpackGetBitsPerSample(w_));
        float_ = (WavpackGetMode(w_) & MODE_FLOAT) != 0;
        const int64_t n = WavpackGetNumSamples64(w_);
        total_ = n > 0 ? static_cast<uint64_t>(n) : 0;
        return ch_ >= 1 && ch_ <= 8 && rate_ >= 1000 && bits_ >= 1 && bits_ <= 32 && total_ > 0;
    }
    uint32_t rate() const override { return rate_; }
    uint32_t channels() const override { return ch_; }
    uint32_t bits() const override { return bits_; }
    uint64_t totalFrames() const override { return total_; }
    uint64_t position() const override { return pos_; }
    bool seek(uint64_t fr) override {
        if (fr > total_ || !WavpackSeekSample64(w_, static_cast<int64_t>(fr))) return false;
        pos_ = fr; return true;
    }
    const char* kind() const override { return "WavPack"; }

    size_t readStereo(float* out, size_t frames) override {
        raw_.resize(frames * ch_);
        const size_t n = WavpackUnpackSamples(w_, raw_.data(), static_cast<uint32_t>(frames));
        if (n == 0) return 0;
        const size_t cnt = n * ch_;
        tmp_.resize(cnt);
        if (float_) {
            for (size_t i = 0; i < cnt; ++i) { float f; std::memcpy(&f, &raw_[i], 4); tmp_[i] = std::isfinite(f) ? f : 0.0f; }
        } else {
            const float scale = 1.0f / static_cast<float>(1ull << (bits_ - 1));
            for (size_t i = 0; i < cnt; ++i) tmp_[i] = static_cast<float>(raw_[i]) * scale;
        }
        foldToStereo(tmp_.data(), ch_, n, out);
        pos_ += n;
        return n;
    }
};

} // namespace hx
