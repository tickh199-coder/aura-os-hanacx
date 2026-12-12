// Band-limited polyphase (windowed-sinc) stereo resampler deck for the AURA OS engine.
//
// Replaces the old 2-tap linear interpolator. Linear interpolation has no anti-alias
// filter: hi-res material (88.2/96/176.4/192 kHz, DSD-converted FLAC) folds its
// ultrasonic content straight back into the audible band as broadband hiss.
//
// Threading model (single producer / single consumer, wait-free):
//   producer (decoder thread): writeInterleaved(), clear(), setSourceRate(), endOfStream()
//   consumer (audio callback): readResampled()  -- the only thread that touches pos_/frac_
// clear() never writes consumer state; it publishes a "stale-before" marker + generation
// that the consumer adopts at the start of its next read (fixes the old head/tail race).
#pragma once

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <span>

namespace hx {

// Windowed-sinc kernel table shared by every deck. Kaiser window, ~-90 dB stop-band.
class SincTable {
public:
    static constexpr int kHalf = 24;   // zero-crossings on each side of the centre tap
    static constexpr int kRes = 256;   // table entries per zero-crossing

    static const SincTable& get() {
        static const SincTable t;
        return t;
    }

    // h(x) for |x| < kHalf (x in "source samples" at unit cut-off), linear interpolated.
    inline float at(float ax) const noexcept {
        const float p = ax * static_cast<float>(kRes);
        const auto i = static_cast<int>(p);
        if (i >= kHalf * kRes) return 0.0f;
        const float f = p - static_cast<float>(i);
        return tbl_[i] + (tbl_[i + 1] - tbl_[i]) * f;
    }

private:
    SincTable() {
        constexpr double kPi = 3.14159265358979323846;
        constexpr double beta = 9.0;
        auto i0 = [](double x) {
            double sum = 1.0, term = 1.0;
            for (int k = 1; k < 40; ++k) {
                term *= (x / (2.0 * k)) * (x / (2.0 * k));
                sum += term;
            }
            return sum;
        };
        const double norm = i0(beta);
        for (int i = 0; i <= kHalf * kRes + 1; ++i) {
            const double x = static_cast<double>(i) / kRes;
            const double s = (i == 0) ? 1.0 : std::sin(kPi * x) / (kPi * x);
            const double u = std::min(1.0, x / kHalf);
            const double w = i0(beta * std::sqrt(std::max(0.0, 1.0 - u * u))) / norm;
            tbl_[static_cast<size_t>(i)] = static_cast<float>(s * w);
        }
    }
    std::array<float, kHalf * kRes + 2> tbl_{};
};

template <size_t CapFrames>
class StereoResamplingDeck {
    static_assert((CapFrames & (CapFrames - 1)) == 0, "CapFrames must be a power of two");
    static constexpr size_t kMask = CapFrames - 1;
    // Largest kernel half-width in source samples: kHalf / s with s >= 1/16 (up to 16:1 decimation).
    static constexpr int kMaxHalf = SincTable::kHalf * 16;

public:
    StereoResamplingDeck() { ring_.fill(0.0f); }

    // ---- producer side -------------------------------------------------------------------
    void setSourceRate(uint32_t sr) noexcept { src_sr_.store(std::max(8000u, sr), std::memory_order_relaxed); }

    // Everything pushed before this call is stale. Safe from any thread (consumer adopts it).
    void clear() noexcept {
        stale_before_.store(head_.load(std::memory_order_relaxed), std::memory_order_relaxed);
        clear_gen_.fetch_add(1, std::memory_order_release);
    }

    size_t writeInterleaved(std::span<const float> src, size_t frames) noexcept {
        const size_t h = head_.load(std::memory_order_relaxed);
        const size_t t = tail_.load(std::memory_order_acquire);
        const size_t used = h - t;
        const size_t free_f = used >= CapFrames ? 0 : CapFrames - used;
        const size_t n = std::min(frames, free_f);
        for (size_t i = 0; i < n; ++i) {
            const size_t idx = ((h + i) & kMask) * 2;
            ring_[idx] = src[i * 2];
            ring_[idx + 1] = src[i * 2 + 1];
        }
        head_.store(h + n, std::memory_order_release);
        return n;
    }

    // Pads silence after the last real sample so the kernel tail of the final samples plays out.
    void endOfStream() noexcept {
        static constexpr size_t kPad = 2 * kMaxHalf / 4;
        std::array<float, 64 * 2> z{};
        size_t left = kPad;
        while (left > 0) {
            const size_t n = std::min<size_t>(left, 64);
            if (writeInterleaved(std::span<const float>(z.data(), n * 2), n) == 0) break;
            left -= n;
        }
    }

    // ---- consumer side -------------------------------------------------------------------
    // adaptiveTargetFrames > 0 enables drift control (live capture): the read ratio is nudged
    // by up to +-0.4% so the fill level converges on the target instead of creeping or starving.
    // Returns the number of frames that could NOT be filled from real data (underrun frames).
    size_t readResampled(float* dst, size_t out_frames, uint32_t out_sr, size_t adaptiveTargetFrames = 0) noexcept {
        adoptClear();
        const size_t h = head_.load(std::memory_order_acquire);
        const double src_sr = static_cast<double>(src_sr_.load(std::memory_order_relaxed));
        double ratio = src_sr / static_cast<double>(out_sr);

        if (adaptiveTargetFrames > 0) {
            const double fill = static_cast<double>(h - pos_);
            const double tgt = static_cast<double>(adaptiveTargetFrames);
            if (!primed_) {
                if (fill < tgt) { std::fill(dst, dst + out_frames * 2, 0.0f); publishTail(); return out_frames; }
                primed_ = true;
            }
            const double err = std::clamp((fill - tgt) / tgt, -1.0, 1.0);
            drift_ += (err * 0.004 - drift_) * 0.02;
            ratio *= 1.0 + drift_;
        } else {
            drift_ = 0.0;
            primed_ = true;
        }

        const bool unity = std::fabs(ratio - 1.0) < 1e-9;
        // Kernel scale: <1 band-limits when decimating. 0.96 keeps the transition band below the new Nyquist.
        const double s = ratio > 1.0 ? 0.96 / ratio : 1.0;
        const auto half = static_cast<int64_t>(std::ceil(SincTable::kHalf / s)) + 1;
        const auto& tbl = SincTable::get();
        size_t underrun = 0;

        for (size_t i = 0; i < out_frames; ++i) {
            // Need `half` future samples for a full kernel; otherwise wait (silence) rather than glitch.
            if (static_cast<int64_t>(h - pos_) <= half) {
                dst[i * 2] = 0.0f;
                dst[i * 2 + 1] = 0.0f;
                ++underrun;
                if (adaptiveTargetFrames > 0) primed_ = false;
                continue;
            }
            float l = 0.0f, r = 0.0f;
            if (unity) {
                const size_t idx = (pos_ & kMask) * 2;
                l = sampleOrZero(pos_, 0, idx);
                r = sampleOrZero(pos_, 1, idx);
            } else {
                const auto fs = static_cast<float>(s);
                const auto fr = static_cast<float>(frac_);
                double accL = 0.0, accR = 0.0, norm = 0.0;
                for (int64_t k = -half + 1; k <= half; ++k) {
                    const float x = (static_cast<float>(k) - fr) * fs;
                    const float wgt = tbl.at(std::fabs(x)) * fs;
                    const int64_t abs_idx = static_cast<int64_t>(pos_) + k;
                    norm += wgt;
                    if (abs_idx < static_cast<int64_t>(valid_from_)) continue;   // before stream start: silence
                    const size_t idx = (static_cast<size_t>(abs_idx) & kMask) * 2;
                    accL += static_cast<double>(wgt) * ring_[idx];
                    accR += static_cast<double>(wgt) * ring_[idx + 1];
                }
                // Normalising by the kernel sum keeps unity DC gain at any fractional phase.
                const double inv = norm > 1e-9 ? 1.0 / norm : 1.0;
                l = static_cast<float>(accL * inv);
                r = static_cast<float>(accR * inv);
            }
            dst[i * 2] = l;
            dst[i * 2 + 1] = r;

            frac_ += ratio;
            const auto adv = static_cast<size_t>(frac_);
            pos_ += adv;
            frac_ -= static_cast<double>(adv);
        }
        publishTail();
        return underrun;
    }

    // True once after the consumer adopted a clear(); the engine uses it to fade the new material in.
    bool takeClearedFlag() noexcept { const bool c = just_cleared_; just_cleared_ = false; return c; }

    size_t bufferedFrames() const noexcept {
        const size_t h = head_.load(std::memory_order_acquire);
        return h > pos_snapshot_.load(std::memory_order_relaxed) ? h - pos_snapshot_.load(std::memory_order_relaxed) : 0;
    }

private:
    inline float sampleOrZero(size_t abs_idx, int ch, size_t idx) const noexcept {
        return abs_idx < valid_from_ ? 0.0f : ring_[idx + static_cast<size_t>(ch)];
    }

    void adoptClear() noexcept {
        const uint32_t g = clear_gen_.load(std::memory_order_acquire);
        if (g == seen_gen_) return;
        seen_gen_ = g;
        const size_t stale = stale_before_.load(std::memory_order_relaxed);
        pos_ = stale;           // new material starts exactly where the producer was at clear()
        frac_ = 0.0;
        valid_from_ = stale;
        drift_ = 0.0;
        primed_ = false;
        just_cleared_ = true;
    }

    void publishTail() noexcept {
        pos_snapshot_.store(pos_, std::memory_order_relaxed);
        // Keep kMaxHalf samples of history so the next kernel can still see them.
        const size_t keep = static_cast<size_t>(kMaxHalf) + 2;
        tail_.store(pos_ > keep ? pos_ - keep : 0, std::memory_order_release);
    }

    std::array<float, CapFrames * 2> ring_;
    alignas(64) std::atomic<size_t> head_{0};
    alignas(64) std::atomic<size_t> tail_{0};
    std::atomic<uint32_t> src_sr_{48000};
    std::atomic<size_t> stale_before_{0};
    std::atomic<uint32_t> clear_gen_{0};
    std::atomic<size_t> pos_snapshot_{0};

    // consumer-private
    size_t pos_{0};
    double frac_{0.0};
    size_t valid_from_{0};
    uint32_t seen_gen_{0};
    double drift_{0.0};
    bool primed_{true};
    bool just_cleared_{false};
};

}  // namespace hx
