// AURA OS // HANAC-X native audio engine (C++26 + Oboe) feeding the Rust DSP core.
//
//   decoder / capture thread --pushPcmDeck--> [StereoResamplingDeck x2] --> crossfade --> pause ramp
//        --> hanacx_process (Rust, 64-bit DSP) --> Oboe float stream
#include "hanacx_ffi.hpp"
#include "resampler.hpp"
#include "usb_audio.hpp"
#include <oboe/Oboe.h>
#include <jni.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <cstring>
#include <expected>
#include <string>
#include <thread>
#include <memory>
#include <mutex>
#include <span>
#include <vector>
#include <type_traits>

namespace {

constexpr size_t kChunk = 4096;      // largest block handed to the DSP at once
constexpr size_t kDeckFrames = 65536; // ~1.4 s @ 48 kHz of decoded look-ahead per deck
constexpr size_t kInfoLen = 12;

// Single-writer seqlock. The reader never blocks the audio thread for more than a few retries.
template <typename T>
class SeqLockSlot {
    static_assert(std::is_trivially_copyable_v<T>);
    alignas(64) std::atomic<uint64_t> seq_{0};
    T data_{};

public:
    void write(const T& val) noexcept {
        const uint64_t s = seq_.load(std::memory_order_relaxed);
        seq_.store(s + 1, std::memory_order_release);
        std::atomic_thread_fence(std::memory_order_release);
        std::memcpy(&data_, &val, sizeof(T));
        std::atomic_thread_fence(std::memory_order_release);
        seq_.store(s + 2, std::memory_order_release);
    }

    // Returns true and fills `out` when a consistent snapshot was read within `tries` attempts.
    bool tryRead(T& out, int tries = 8) const noexcept {
        for (int i = 0; i < tries; ++i) {
            const uint64_t s1 = seq_.load(std::memory_order_acquire);
            if (s1 & 1u) continue;
            std::memcpy(&out, &data_, sizeof(T));
            std::atomic_thread_fence(std::memory_order_acquire);
            if (seq_.load(std::memory_order_relaxed) == s1) return true;
        }
        return false;
    }

    uint64_t version() const noexcept { return seq_.load(std::memory_order_acquire) >> 1; }
};

}  // namespace

class AuraNativeAudio final : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
    std::mutex life_mutex_;                       // serialises start/stop/restart
    std::shared_ptr<oboe::AudioStream> stream_;
    std::shared_ptr<hx::usb::Stream> usb_;        // direct USB audio output (replaces the Oboe stream while active)
    std::mutex usb_mutex_;
    std::atomic<float> usb_gain_{1.0f};            // master volume for the own-driver USB path (Android's mixer volume does not apply there)
    float usb_gain_cur_{1.0f};                    // USB feeder thread only
    std::string usb_log_;
    void* rust_dsp_{nullptr};
    std::atomic<uint32_t> hw_sr_{48000};

    hx::StereoResamplingDeck<kDeckFrames> decks_[2];
    std::atomic<uint32_t> active_deck_{0};
    std::atomic<uint32_t> fade_total_frames_{0};
    uint32_t fade_cur_frame_{0};                  // audio thread only
    uint32_t last_deck_{0};                       // audio thread only

    std::array<float, kChunk * 2> scratch_{};
    std::array<float, kChunk * 2> conv_{};        // float render target when the hardware stream is an integer format
    std::atomic<int32_t> out_fmt_req_{0};         // 0 float, 1 int16, 2 int24 (packed), 3 int32
    std::atomic<int32_t> out_fmt_act_{0};

    SeqLockSlot<HanacxDspParams> params_;
    uint64_t applied_params_{0};                  // audio thread only

    // ---- impulse response (convolver) hand-off: JNI thread builds, audio thread only swaps a pointer ----
    static inline void* const kRemoveIr = reinterpret_cast<void*>(1);
    std::mutex ir_mutex_;                         // non-real-time only
    std::vector<float> ir_l_, ir_r_;              // raw IR kept so it can be rebuilt for a new stream / sample rate
    uint32_t ir_sr_{0}, ir_max_ms_{2000};
    bool ir_normalize_{false}, ir_trim_lead_{true};
    std::atomic<void*> pending_ir_{nullptr};
    std::array<std::atomic<void*>, 4> ir_garbage_{};
    std::atomic<uint32_t> ir_on_{0};
    std::atomic<float> ir_mix_{100.0f}, ir_trim_db_{0.0f};
    uint32_t ir_on_applied_{2};                   // audio thread only (2 = never sent)
    float ir_mix_applied_{-1.0f}, ir_trim_applied_{-99.0f};

    std::atomic<bool> capture_mode_{false};
    // Live-capture jitter buffer target. Low on purpose: the source app keeps playing on its own, so every ms here is audible as echo.
    std::atomic<uint32_t> capture_target_ms_{24};
    std::atomic<uint32_t> cap_min_ms_{24}, cap_max_ms_{90};
    std::atomic<bool> paused_{false};
    float pause_gain_{1.0f};                      // audio thread only
    uint32_t ramp_in_pos_{0}, ramp_in_len_{0};    // audio thread only: click-free start of new material

    std::atomic<uint32_t> burst_frames_{192};
    std::atomic<uint32_t> buffer_frames_{384};
    std::atomic<int32_t> sharing_mode_{-1};
    std::atomic<int32_t> audio_api_{1};
    std::atomic<uint32_t> dsp_cpu_us_{0};
    std::atomic<uint32_t> dsp_cpu_peak_us_{0};
    std::atomic<uint64_t> underrun_frames_{0};
    uint64_t cap_calm_frames_ = 0;   // audio-thread only
    bool cap_starving_ = false;      // audio-thread only
    std::atomic<int32_t> xruns_{0};
    uint32_t cb_count_{0};                        // audio thread only
    std::atomic<uint32_t> src_rate_{48000};
    std::atomic<uint32_t> buffered_ms_{0};
    SeqLockSlot<std::array<float, HX_TEL_LEN>> tel_slot_;

public:
    AuraNativeAudio() = default;
    ~AuraNativeAudio() override { stop(); }
    AuraNativeAudio(const AuraNativeAudio&) = delete("Singleton hardware audio engine");
    AuraNativeAudio& operator=(const AuraNativeAudio&) = delete("Singleton hardware audio engine");

    // fmt: 0 float (default), 1 int16, 2 int24, 3 int32. Integer formats are what a bit-perfect USB mixer expects;
    // when the device refuses one the engine falls back to float so playback never fails because of it.
    std::expected<uint32_t, oboe::Result> start(uint32_t preferred_sr, int32_t fmt = 0) {
        std::lock_guard<std::mutex> lock(life_mutex_);
        stopLocked();
        out_fmt_req_.store(fmt, std::memory_order_release);

        auto toOboe = [](int32_t f) {
            switch (f) {
                case 1: return oboe::AudioFormat::I16;
                case 2: return oboe::AudioFormat::I24;
                case 3: return oboe::AudioFormat::I32;
                default: return oboe::AudioFormat::Float;
            }
        };
        auto tryOpen = [&](oboe::SharingMode sharing, int32_t sr, int32_t f) -> oboe::Result {
            oboe::AudioStreamBuilder b;
            b.setDirection(oboe::Direction::Output)
             ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
             ->setSharingMode(sharing)
             ->setFormat(toOboe(f))
             ->setChannelCount(oboe::ChannelCount::Stereo)
             ->setUsage(oboe::Usage::Media)
             ->setContentType(oboe::ContentType::Music)
             ->setDataCallback(this)
             ->setErrorCallback(this);
            if (sr > 0) b.setSampleRate(sr);
            return b.openStream(stream_);
        };

        const auto sr = static_cast<int32_t>(preferred_sr);
        auto res = tryOpen(oboe::SharingMode::Exclusive, sr, fmt);
        if (res != oboe::Result::OK) res = tryOpen(oboe::SharingMode::Shared, sr, fmt);
        if (res != oboe::Result::OK && fmt != 0) {
            res = tryOpen(oboe::SharingMode::Exclusive, sr, 0);
            if (res != oboe::Result::OK) res = tryOpen(oboe::SharingMode::Shared, sr, 0);
        }
        if (res != oboe::Result::OK) res = tryOpen(oboe::SharingMode::Shared, 0, 0);   // let the device pick its native rate
        if (res != oboe::Result::OK) return std::unexpected(res);
        {
            int32_t act = 0;
            switch (stream_->getFormat()) {
                case oboe::AudioFormat::I16: act = 1; break;
                case oboe::AudioFormat::I24: act = 2; break;
                case oboe::AudioFormat::I32: act = 3; break;
                default: act = 0; break;
            }
            out_fmt_act_.store(act, std::memory_order_release);
        }

        const auto hw = static_cast<uint32_t>(stream_->getSampleRate());
        hw_sr_.store(hw, std::memory_order_release);
        burst_frames_.store(static_cast<uint32_t>(std::max<int32_t>(1, stream_->getFramesPerBurst())), std::memory_order_release);
        // Two bursts is the usual floor; a third absorbs decoder-thread jitter without audible latency.
        (void)stream_->setBufferSizeInFrames(std::min(stream_->getBufferCapacityInFrames(), stream_->getFramesPerBurst() * 3));
        buffer_frames_.store(static_cast<uint32_t>(std::max<int32_t>(1, stream_->getBufferSizeInFrames())), std::memory_order_release);
        sharing_mode_.store(stream_->getSharingMode() == oboe::SharingMode::Exclusive ? 1 : 0, std::memory_order_release);
        audio_api_.store(stream_->getAudioApi() == oboe::AudioApi::AAudio ? 1 : 0, std::memory_order_release);

        initDspLocked(hw);

        if (auto r = stream_->requestStart(); r != oboe::Result::OK) {
            stopLocked();
            return std::unexpected(r);
        }
        return hw;
    }

    // ---- direct USB audio (usbfs): the DAC's own clock paces the engine instead of the Oboe callback ----
    std::expected<uint32_t, int> startUsb(int fd, const std::vector<uint8_t>& desc, uint32_t rate) {
        std::lock_guard<std::mutex> lock(life_mutex_);
        stopLocked();
        std::string log;
        auto s = std::make_shared<hx::usb::Stream>();
        const bool ok = s->open(fd, desc, rate, log);
        usb_log_ = log;
        if (!ok) return std::unexpected(-1);
        out_fmt_req_.store(0, std::memory_order_release);
        out_fmt_act_.store(0, std::memory_order_release);
        hw_sr_.store(rate, std::memory_order_release);
        burst_frames_.store(static_cast<uint32_t>(std::max(1.0, rate * 0.001)), std::memory_order_release);
        buffer_frames_.store(static_cast<uint32_t>(rate / 1000 * 16), std::memory_order_release);
        sharing_mode_.store(2, std::memory_order_release);   // 2 = direct USB
        audio_api_.store(2, std::memory_order_release);
        initDspLocked(rate);
        { std::lock_guard<std::mutex> g(usb_mutex_); usb_ = std::move(s); }
        return rate;
    }

    void setUsbGain(float g) { usb_gain_.store(std::isfinite(g) ? std::clamp(g, 0.0f, 1.0f) : 0.0f, std::memory_order_relaxed); }

    // Blocks on the calling (Kotlin, audio-priority) thread until stop() / unplug.
    void usbRun() {
        std::shared_ptr<hx::usb::Stream> s;
        { std::lock_guard<std::mutex> g(usb_mutex_); s = usb_; }
        if (!s) return;
        usb_gain_cur_ = usb_gain_.load(std::memory_order_relaxed);     // start exactly at the target: no burst at stream start
        s->run([this](float* out, size_t frames) {
            renderChunk(out, frames);
            // Exactly 1.0 = untouched samples (bit-perfect). Anything else ramps linearly over the chunk (no zipper noise).
            const float tgt = usb_gain_.load(std::memory_order_relaxed);
            if (tgt != 1.0f || usb_gain_cur_ != 1.0f) {
                float g = usb_gain_cur_;
                const float step = frames ? (tgt - g) / static_cast<float>(frames) : 0.0f;
                for (size_t i = 0; i < frames; ++i) { g += step; out[2 * i] *= g; out[2 * i + 1] *= g; }
                usb_gain_cur_ = tgt;
            }
        });
    }

    std::string usbStats() {
        std::shared_ptr<hx::usb::Stream> s;
        { std::lock_guard<std::mutex> g(usb_mutex_); s = usb_; }
        std::string r = usb_log_;
        if (s) { r += s->stats(); r += s->lastError().empty() ? "" : " err=" + s->lastError(); r += s->running() ? " running" : " stopped"; }
        return r;
    }

    void stop() {
        std::lock_guard<std::mutex> lock(life_mutex_);
        stopLocked();
    }

    size_t pushDeck(int deck, const float* pcm, size_t frames, uint32_t sr) noexcept {
        if (deck < 0 || deck > 1) return 0;
        decks_[deck].setSourceRate(sr);
        return decks_[deck].writeInterleaved(std::span<const float>(pcm, frames * 2), frames);
    }

    void endOfStream(int deck) noexcept {
        if (deck == 0 || deck == 1) decks_[deck].endOfStream();
    }

    void switchDeck(int deck, int crossfade_ms) noexcept {
        if (deck < 0 || deck > 1) return;
        const uint32_t f = (crossfade_ms > 0) ? (hw_sr_.load(std::memory_order_acquire) * static_cast<uint32_t>(crossfade_ms) / 1000u) : 0u;
        fade_total_frames_.store(f, std::memory_order_release);
        active_deck_.store(static_cast<uint32_t>(deck), std::memory_order_release);
    }

    void clearDeck(int deck) noexcept {
        if (deck == 0 || deck == 1) decks_[deck].clear();
    }

    void setCaptureMode(bool enabled) noexcept {
        if (enabled) capture_target_ms_.store(cap_min_ms_.load(std::memory_order_relaxed), std::memory_order_relaxed);
        capture_mode_.store(enabled, std::memory_order_release);
    }
    void setPaused(bool p) noexcept { paused_.store(p, std::memory_order_release); }

    void updateParams(const HanacxDspParams& p) noexcept { params_.write(p); }

    // 0 = balanced (24..90 ms), 1 = low latency (16..48 ms, less echo vs. the source app, may glitch on a busy phone),
    // 2 = stable (40..140 ms).
    void setCaptureLatencyMode(int m) noexcept {
        const uint32_t lo = m == 1 ? 16u : m == 2 ? 40u : 24u;
        const uint32_t hi = m == 1 ? 48u : m == 2 ? 140u : 90u;
        cap_min_ms_.store(lo, std::memory_order_relaxed);
        cap_max_ms_.store(hi, std::memory_order_relaxed);
        const uint32_t cur = capture_target_ms_.load(std::memory_order_relaxed);
        if (cur < lo || cur > hi) capture_target_ms_.store(std::clamp(cur, lo, hi), std::memory_order_relaxed);
    }

    void rearm() noexcept { if (rust_dsp_) hanacx_rearm(rust_dsp_); }

    // ---- impulse response API (called from the UI / worker thread) ----
    void drainIrGarbage() {
        for (auto& g : ir_garbage_) { if (void* p = g.exchange(nullptr, std::memory_order_acq_rel)) hanacx_ir_dispose(p); }
    }
    bool setImpulseResponse(const float* l, const float* r, uint32_t len, uint32_t irSr, uint32_t maxMs, bool normalize, bool trimLead) {
        std::lock_guard<std::mutex> g(ir_mutex_);
        drainIrGarbage();
        ir_l_.assign(l, l + len); ir_r_.assign(r, r + len);
        ir_sr_ = irSr; ir_max_ms_ = maxMs; ir_normalize_ = normalize; ir_trim_lead_ = trimLead;
        const uint32_t hw = hw_sr_.load(std::memory_order_acquire);
        void* c = hanacx_ir_build(ir_l_.data(), ir_r_.data(), len, irSr, hw, maxMs, normalize ? 1u : 0u, trimLead ? 1u : 0u);
        if (!c) return false;
        if (void* old = pending_ir_.exchange(c, std::memory_order_acq_rel); old && old != kRemoveIr) hanacx_ir_dispose(old);
        return true;
    }
    void clearImpulseResponse() {
        std::lock_guard<std::mutex> g(ir_mutex_);
        drainIrGarbage();
        ir_l_.clear(); ir_r_.clear();
        if (void* old = pending_ir_.exchange(kRemoveIr, std::memory_order_acq_rel); old && old != kRemoveIr) hanacx_ir_dispose(old);
    }
    void setIrParams(bool on, float mixPct, float trimDb) noexcept {
        ir_mix_.store(mixPct, std::memory_order_relaxed);
        ir_trim_db_.store(trimDb, std::memory_order_relaxed);
        ir_on_.store(on ? 1u : 0u, std::memory_order_release);
    }

    std::array<float, HX_TEL_LEN> readTelemetry() const noexcept {
        std::array<float, HX_TEL_LEN> t{};
        (void)tel_slot_.tryRead(t, 32);
        return t;
    }

    int32_t outputFormat() const noexcept { return out_fmt_act_.load(std::memory_order_acquire); }

    std::array<float, kInfoLen> readEngineInfo() const noexcept {
        return {
            static_cast<float>(hw_sr_.load(std::memory_order_acquire)),
            static_cast<float>(burst_frames_.load(std::memory_order_acquire)),
            static_cast<float>(buffer_frames_.load(std::memory_order_acquire)),
            static_cast<float>(sharing_mode_.load(std::memory_order_acquire)),
            static_cast<float>(audio_api_.load(std::memory_order_acquire)),
            static_cast<float>(xruns_.load(std::memory_order_acquire)),
            static_cast<float>(dsp_cpu_us_.load(std::memory_order_acquire)),
            capture_mode_.load(std::memory_order_acquire) ? 1.0f : 0.0f,
            static_cast<float>(underrun_frames_.load(std::memory_order_acquire)),
            static_cast<float>(src_rate_.load(std::memory_order_acquire)),
            static_cast<float>(buffered_ms_.load(std::memory_order_acquire)),
            static_cast<float>(dsp_cpu_peak_us_.load(std::memory_order_acquire)),
        };
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override {
        if ((cb_count_++ & 31u) == 0u) {              // cheap enough here; keeps the UI thread off the stream object
            if (auto xr = stream->getXRunCount()) xruns_.store(xr.value(), std::memory_order_relaxed);
        }
        auto remaining = static_cast<size_t>(std::max<int32_t>(0, numFrames));
        const int32_t fmt = out_fmt_act_.load(std::memory_order_relaxed);
        if (fmt == 0) {
            auto* out = static_cast<float*>(audioData);
            // Never leave part of the hardware buffer unwritten: stale memory is audible as noise.
            while (remaining > 0) {
                const size_t n = std::min(remaining, kChunk);
                renderChunk(out, n);
                out += n * 2;
                remaining -= n;
            }
            return oboe::DataCallbackResult::Continue;
        }
        // Integer hardware format: render in float, then round (no dither: this is the direct path) and clamp.
        auto* bytes = static_cast<uint8_t*>(audioData);
        while (remaining > 0) {
            const size_t n = std::min(remaining, kChunk);
            renderChunk(conv_.data(), n);
            const size_t cnt = n * 2;
            if (fmt == 1) {
                auto* o = reinterpret_cast<int16_t*>(bytes);
                for (size_t i = 0; i < cnt; ++i) o[i] = static_cast<int16_t>(std::lrintf(std::clamp(conv_[i] * 32768.0f, -32768.0f, 32767.0f)));
                bytes += cnt * 2;
            } else if (fmt == 2) {
                for (size_t i = 0; i < cnt; ++i) {
                    const int32_t v = static_cast<int32_t>(std::lrint(std::clamp(static_cast<double>(conv_[i]) * 8388608.0, -8388608.0, 8388607.0)));
                    bytes[0] = static_cast<uint8_t>(v & 0xFF);
                    bytes[1] = static_cast<uint8_t>((v >> 8) & 0xFF);
                    bytes[2] = static_cast<uint8_t>((v >> 16) & 0xFF);
                    bytes += 3;
                }
            } else {
                auto* o = reinterpret_cast<int32_t*>(bytes);
                for (size_t i = 0; i < cnt; ++i) o[i] = static_cast<int32_t>(std::lrint(std::clamp(static_cast<double>(conv_[i]) * 2147483648.0, -2147483648.0, 2147483647.0)));
                bytes += cnt * 4;
            }
            remaining -= n;
        }
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream*, oboe::Result error) override {
        // Route change (headphones unplugged, BT switch): reopen on the new device.
        if (error == oboe::Result::ErrorDisconnected) (void)start(hw_sr_.load(std::memory_order_acquire), out_fmt_req_.load(std::memory_order_acquire));
    }

    // Creates the DSP instance for [hw] Hz and resets the audio-thread state. Audio must not be running.
    void initDspLocked(uint32_t hw) {
        rust_dsp_ = hanacx_create(hw);
        ir_on_applied_ = 2;                       // re-send IR switches to the new instance
        if (void* stale = pending_ir_.exchange(nullptr, std::memory_order_acq_rel); stale && stale != kRemoveIr) hanacx_ir_dispose(stale);
        {
            std::lock_guard<std::mutex> g(ir_mutex_);
            if (!ir_l_.empty()) {
                void* c = hanacx_ir_build(ir_l_.data(), ir_r_.data(), static_cast<uint32_t>(ir_l_.size()), ir_sr_, hw,
                                          ir_max_ms_, ir_normalize_ ? 1u : 0u, ir_trim_lead_ ? 1u : 0u);
                if (c) hanacx_ir_dispose(hanacx_ir_install(rust_dsp_, c));   // audio not running yet: safe to swap here
            }
        }
        applied_params_ = 0;                      // a new DSP instance must receive the current parameters again
        pause_gain_ = paused_.load(std::memory_order_relaxed) ? 0.0f : 1.0f;
        fade_cur_frame_ = 0;
    }

    void stopLocked() {
        sharing_mode_.store(-1, std::memory_order_release);
        {
            std::shared_ptr<hx::usb::Stream> u;
            { std::lock_guard<std::mutex> g(usb_mutex_); u = std::move(usb_); }
            if (u) {
                u->requestStop();
                for (int i = 0; i < 300 && u->running(); ++i) std::this_thread::sleep_for(std::chrono::milliseconds(5));
                u->close();
            }
        }
        if (stream_) {
            stream_->stop();      // blocks until the data callback has returned
            stream_->close();
            stream_.reset();
        }
        if (rust_dsp_) { hanacx_destroy(rust_dsp_); rust_dsp_ = nullptr; }
    }

    // Reads `frames` from one deck, applying the start-of-material ramp when the deck was just cleared.
    void readDeck(int deck, float* dst, size_t frames, uint32_t hw, bool adaptive) {
        auto& d = decks_[deck];
        size_t target = 0;
        if (adaptive) {
            const uint32_t src = src_rate_.load(std::memory_order_relaxed);
            target = std::max<size_t>(static_cast<size_t>(src) * capture_target_ms_.load(std::memory_order_relaxed) / 1000, 768);
        }
        const size_t under = d.readResampled(dst, frames, hw, target);
        const bool running = !paused_.load(std::memory_order_relaxed);
        if (adaptive && running) {
            const uint32_t cur = capture_target_ms_.load(std::memory_order_relaxed);
            if (under > 0) {
                // Starved: grow the jitter buffer a little (24 -> 90 ms max) so the glitch does not repeat.
                cap_calm_frames_ = 0;
                const uint32_t hiMs = cap_max_ms_.load(std::memory_order_relaxed);
                if (cur < hiMs) capture_target_ms_.store(std::min(cur + 6, hiMs), std::memory_order_relaxed);
            } else if (cur > cap_min_ms_.load(std::memory_order_relaxed)) {
                // Stable for ~2 s: give the latency back (3 ms per step) so the echo against the source app shrinks again.
                cap_calm_frames_ += frames;
                if (cap_calm_frames_ >= static_cast<uint64_t>(hw) * 2) {
                    cap_calm_frames_ = 0;
                    const uint32_t loMs = cap_min_ms_.load(std::memory_order_relaxed);
                    capture_target_ms_.store(cur > loMs + 3 ? cur - 3 : loMs, std::memory_order_relaxed);
                }
            }
        }
        // Count one starvation episode (its first burst), not every silent frame: an idle engine between tracks, or
        // a finished playlist, would otherwise add millions of "underrun" frames that are not glitches.
        if (under > 0 && running && !cap_starving_) underrun_frames_.fetch_add(under, std::memory_order_relaxed);
        cap_starving_ = under > 0;
        if (d.takeClearedFlag() && static_cast<uint32_t>(deck) == active_deck_.load(std::memory_order_relaxed)) {
            ramp_in_pos_ = 0;
            ramp_in_len_ = std::max<uint32_t>(32, hw / 125);   // ~8 ms
            if (static_cast<uint32_t>(deck) == active_deck_.load(std::memory_order_relaxed)) underrun_frames_.store(0, std::memory_order_relaxed);   // count per track/station
        }
    }

    void renderChunk(float* out, size_t frames) {
        const uint32_t hw = hw_sr_.load(std::memory_order_relaxed);
        const bool paused = paused_.load(std::memory_order_acquire);
        const bool adaptive = capture_mode_.load(std::memory_order_acquire);
        const uint32_t target_deck = active_deck_.load(std::memory_order_acquire);

        // Pause: ramp to silence in ~12 ms, then stop consuming so resume continues exactly there.
        const float pause_step = 1.0f / std::max(1.0f, static_cast<float>(hw) * 0.012f);
        const bool silent = paused && pause_gain_ <= 0.0f;

        if (silent) {
            std::fill(out, out + frames * 2, 0.0f);
        } else {
            if (target_deck != last_deck_) {
                fade_cur_frame_ = fade_total_frames_.load(std::memory_order_acquire);
                last_deck_ = target_deck;
            }
            readDeck(static_cast<int>(target_deck), out, frames, hw, adaptive);

            if (fade_cur_frame_ > 0) {
                const uint32_t tot = std::max(1u, fade_total_frames_.load(std::memory_order_relaxed));
                float* prev = scratch_.data();
                decks_[1u - target_deck].readResampled(prev, frames, hw, 0);
                for (size_t i = 0; i < frames; ++i) {
                    const float t = 1.0f - static_cast<float>(fade_cur_frame_) / static_cast<float>(tot);
                    const float g_in = std::sin(t * 1.5707963f);
                    const float g_out = std::cos(t * 1.5707963f);
                    out[i * 2] = out[i * 2] * g_in + prev[i * 2] * g_out;
                    out[i * 2 + 1] = out[i * 2 + 1] * g_in + prev[i * 2 + 1] * g_out;
                    if (fade_cur_frame_ > 0) --fade_cur_frame_;
                }
            }

            if (ramp_in_pos_ < ramp_in_len_) {
                for (size_t i = 0; i < frames && ramp_in_pos_ < ramp_in_len_; ++i, ++ramp_in_pos_) {
                    const float g = static_cast<float>(ramp_in_pos_) / static_cast<float>(ramp_in_len_);
                    out[i * 2] *= g;
                    out[i * 2 + 1] *= g;
                }
            }

            const float target_gain = paused ? 0.0f : 1.0f;
            if (pause_gain_ != target_gain) {
                for (size_t i = 0; i < frames; ++i) {
                    if (pause_gain_ < target_gain) pause_gain_ = std::min(target_gain, pause_gain_ + pause_step);
                    else pause_gain_ = std::max(target_gain, pause_gain_ - pause_step);
                    out[i * 2] *= pause_gain_;
                    out[i * 2 + 1] *= pause_gain_;
                }
            }
        }

        if (!rust_dsp_) return;

        const uint64_t ver = params_.version();
        if (ver != 0 && ver != applied_params_) {
            HanacxDspParams p;
            if (params_.tryRead(p, 4)) {
                hanacx_set_params(rust_dsp_, &p);
                applied_params_ = ver;
            }   // else: the UI thread is mid-write; the next callback (a few ms later) picks it up
        }

        if (void* np = pending_ir_.load(std::memory_order_acquire); np != nullptr) {
            np = pending_ir_.exchange(nullptr, std::memory_order_acq_rel);
            if (np) {
                void* old = hanacx_ir_install(rust_dsp_, np == kRemoveIr ? nullptr : np);
                if (old) {   // never free on the audio thread: park it for the next JNI call
                    bool parked = false;
                    for (auto& g : ir_garbage_) { void* e = nullptr; if (g.compare_exchange_strong(e, old, std::memory_order_acq_rel)) { parked = true; break; } }
                    (void)parked;   // all slots busy is practically impossible (drained on every IR call); worst case one leak
                }
            }
        }
        {
            const uint32_t on = ir_on_.load(std::memory_order_acquire);
            const float mix = ir_mix_.load(std::memory_order_relaxed), trim = ir_trim_db_.load(std::memory_order_relaxed);
            if (on != ir_on_applied_ || mix != ir_mix_applied_ || trim != ir_trim_applied_) {
                hanacx_set_ir_params(rust_dsp_, on, mix, trim);
                ir_on_applied_ = on; ir_mix_applied_ = mix; ir_trim_applied_ = trim;
            }
        }

        const auto t0 = std::chrono::steady_clock::now();
        std::array<float, HX_TEL_LEN> tel;
        hanacx_process(rust_dsp_, out, static_cast<uint32_t>(frames), tel.data());
        const auto us = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - t0).count();
        const auto us32 = static_cast<uint32_t>(std::max<long long>(1, us));
        dsp_cpu_us_.store(us32, std::memory_order_relaxed);
        uint32_t peak = dsp_cpu_peak_us_.load(std::memory_order_relaxed);
        if (us32 > peak) dsp_cpu_peak_us_.store(us32, std::memory_order_relaxed);
        tel_slot_.write(tel);
    }

public:
    // Called from the producer thread with the rate of the material being pushed (for diagnostics/targets).
    void noteSourceRate(uint32_t sr) noexcept { src_rate_.store(sr, std::memory_order_relaxed); }
    void noteBuffered(int deck) noexcept {
        const auto frames = decks_[deck].bufferedFrames();
        const uint32_t sr = std::max(8000u, src_rate_.load(std::memory_order_relaxed));
        buffered_ms_.store(static_cast<uint32_t>(frames * 1000 / sr), std::memory_order_relaxed);
    }
    void resetPeaks() noexcept { dsp_cpu_peak_us_.store(0, std::memory_order_relaxed); }
};

static AuraNativeAudio g_audio;

extern "C" {

/** Highest PCM rate (stereo, 16-32 bit) the USB DAC's playback alternates accept; 0 if unknown. */
JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_usbMaxPcmRate(JNIEnv* env, jobject, jint fd, jbyteArray desc) {
    const jsize n = env->GetArrayLength(desc);
    std::vector<uint8_t> d(static_cast<size_t>(n));
    env->GetByteArrayRegion(desc, 0, n, reinterpret_cast<jbyte*>(d.data()));
    auto info = hx::usb::parse(d.data(), d.size());
    const int dfd = ::dup(fd);
    if (dfd >= 0) { hx::usb::queryClockRanges(dfd, info); ::close(dfd); }
    uint32_t best = 0;
    for (const auto& a : info.alts) {
        if (!(a.pcm || a.flt) || a.channels < 2 || a.subslot < 2 || a.subslot > 4) continue;
        uint32_t m = a.rates.empty() ? a.rateMax : *std::max_element(a.rates.begin(), a.rates.end());
        best = std::max(best, m);
    }
    return static_cast<jint>(best);
}

JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_startEngine(JNIEnv*, jobject, jint sr) {
    auto r = g_audio.start(static_cast<uint32_t>(sr));
    return r ? static_cast<jint>(*r) : -1;
}

JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_startEngineEx(JNIEnv*, jobject, jint sr, jint fmt) {
    auto r = g_audio.start(static_cast<uint32_t>(sr), static_cast<int32_t>(fmt));
    return r ? static_cast<jint>(*r) : -1;
}

// 0 float, 1 int16, 2 int24, 3 int32: the format the hardware stream really opened with.
JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_outputFormat(JNIEnv*, jobject) {
    return static_cast<jint>(g_audio.outputFormat());
}

JNIEXPORT jstring JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_usbDescribe(JNIEnv* env, jobject, jint fd, jbyteArray desc) {
    const jsize n = env->GetArrayLength(desc);
    std::vector<uint8_t> d(static_cast<size_t>(n));
    env->GetByteArrayRegion(desc, 0, n, reinterpret_cast<jbyte*>(d.data()));
    auto info = hx::usb::parse(d.data(), d.size());
    const int dfd = ::dup(fd);
    if (dfd >= 0) { hx::usb::queryClockRanges(dfd, info); ::close(dfd); }
    return env->NewStringUTF(hx::usb::describe(info).c_str());
}

JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_startUsbEngine(JNIEnv* env, jobject, jint fd, jbyteArray desc, jint rate) {
    const jsize n = env->GetArrayLength(desc);
    std::vector<uint8_t> d(static_cast<size_t>(n));
    env->GetByteArrayRegion(desc, 0, n, reinterpret_cast<jbyte*>(d.data()));
    auto r = g_audio.startUsb(fd, d, static_cast<uint32_t>(rate));
    return r ? static_cast<jint>(*r) : -1;
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_usbRun(JNIEnv*, jobject) { g_audio.usbRun(); }

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_setUsbVolume(JNIEnv*, jobject, jfloat g) { g_audio.setUsbGain(g); }

JNIEXPORT jstring JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_usbStats(JNIEnv* env, jobject) {
    return env->NewStringUTF(g_audio.usbStats().c_str());
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_stopEngine(JNIEnv*, jobject) {
    g_audio.stop();
}

// samples: interleaved stereo floats; the frames [frameOffset, frameOffset + frameCount) are pushed.
JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_pushPcmDeck(
    JNIEnv* env, jobject, jint deck, jfloatArray samples, jint frameOffset, jint frameCount, jint srcSr) {
    if (!samples || frameCount <= 0 || frameOffset < 0 || srcSr <= 0) return 0;
    const jsize arr_len = env->GetArrayLength(samples);
    if (static_cast<int64_t>(frameOffset + frameCount) * 2 > arr_len) return 0;

    // Copy through a small thread-local buffer: no pinning of the Java array, no per-call allocation.
    thread_local std::array<float, 4096 * 2> tmp;
    const auto n = static_cast<size_t>(std::min<jint>(frameCount, 4096));
    env->GetFloatArrayRegion(samples, static_cast<jsize>(frameOffset) * 2, static_cast<jsize>(n) * 2, tmp.data());
    g_audio.noteSourceRate(static_cast<uint32_t>(srcSr));
    const size_t written = g_audio.pushDeck(deck, tmp.data(), n, static_cast<uint32_t>(srcSr));
    g_audio.noteBuffered(deck == 1 ? 1 : 0);
    return static_cast<jint>(written);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_endOfStream(JNIEnv*, jobject, jint deck) {
    g_audio.endOfStream(deck);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_setActiveDeck(JNIEnv*, jobject, jint deck, jint crossfadeMs) {
    g_audio.switchDeck(deck, crossfadeMs);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_clearDeck(JNIEnv*, jobject, jint deck) {
    g_audio.clearDeck(deck);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_setCaptureMode(JNIEnv*, jobject, jboolean enabled) {
    g_audio.setCaptureMode(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_setPaused(JNIEnv*, jobject, jboolean paused) {
    g_audio.setPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_rearmDsp(JNIEnv*, jobject) {
    g_audio.rearm();
    g_audio.resetPeaks();
}

JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_readTelemetry(JNIEnv* env, jobject, jfloatArray out) {
    if (!out || env->GetArrayLength(out) < static_cast<jsize>(HX_TEL_LEN)) return JNI_FALSE;
    auto tel = g_audio.readTelemetry();
    env->SetFloatArrayRegion(out, 0, HX_TEL_LEN, tel.data());
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_readEngineInfo(JNIEnv* env, jobject, jfloatArray out) {
    if (!out || env->GetArrayLength(out) < static_cast<jsize>(kInfoLen)) return JNI_FALSE;
    auto info = g_audio.readEngineInfo();
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(kInfoLen), info.data());
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_setImpulseResponse(
    JNIEnv* env, jobject, jfloatArray left, jfloatArray right, jint irSr, jint maxMs, jboolean normalize, jboolean trimLead) {
    if (!left || !right) return JNI_FALSE;
    const jsize n = std::min(env->GetArrayLength(left), env->GetArrayLength(right));
    if (n <= 0 || irSr < 8000) return JNI_FALSE;
    std::vector<float> l(static_cast<size_t>(n)), r(static_cast<size_t>(n));
    env->GetFloatArrayRegion(left, 0, n, l.data());
    env->GetFloatArrayRegion(right, 0, n, r.data());
    return g_audio.setImpulseResponse(l.data(), r.data(), static_cast<uint32_t>(n), static_cast<uint32_t>(irSr),
                                      static_cast<uint32_t>(std::max<jint>(100, maxMs)), normalize == JNI_TRUE, trimLead == JNI_TRUE)
               ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_clearImpulseResponse(JNIEnv*, jobject) {
    g_audio.clearImpulseResponse();
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_setIrParams(JNIEnv*, jobject, jboolean on, jfloat mixPct, jfloat trimDb) {
    if (!std::isfinite(mixPct) || !std::isfinite(trimDb)) return;
    g_audio.setIrParams(on == JNI_TRUE, mixPct, trimDb);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_updateDspVector(JNIEnv* env, jobject, jfloatArray vec) {
    constexpr jsize kVec = 312;
    if (!vec || env->GetArrayLength(vec) < kVec) return;
    float v[kVec];
    env->GetFloatArrayRegion(vec, 0, kVec, v);
    for (jsize i = 0; i < kVec; ++i) {
        if (!std::isfinite(v[i])) return;          // a NaN/Inf from the UI must never reach the DSP
    }

    HanacxDspParams p{};
    int k = 0;
    p.bypass            = v[k++] > 0.5f ? 1u : 0u;
    p.auto_preamp_on    = v[k] > 1.5f ? 2u : (v[k] > 0.5f ? 1u : 0u); ++k;   // 0 off, 1 safe, 2 balanced
    p.manual_trim_db    = v[k++];
    p.bass_db           = v[k++];
    p.bass_freq         = v[k++];
    p.mid_db            = v[k++];
    p.treble_db         = v[k++];
    p.mud_cut_db        = v[k++];
    p.clarity_db        = v[k++];
    p.deesser_on        = v[k++] > 0.5f ? 1u : 0u;
    p.deesser_thresh_db = v[k++];
    p.deesser_depth_db  = v[k++];
    p.bass_enhance_pct  = v[k++];
    p.monitor_gain_db   = v[k++];
    p.loudness_match_on = v[k++] > 0.5f ? 1u : 0u;
    p.limiter_on        = v[k++] > 0.5f ? 1u : 0u;
    p.true_peak_on      = v[k++] > 0.5f ? 1u : 0u;
    p.limiter_ceil_db   = v[k++];
    p.adv_release_ms    = v[k++];
    p.lim_adaptive      = v[k++] > 0.5f ? 1u : 0u;
    p.lim_clip_pct      = v[k++];
    p.exciter_pct       = v[k++];
    p.exciter_freq      = v[k++];
    p.exciter_warmth_pct= v[k++];
    p.air_pct           = v[k++];
    p.vbass_pct         = v[k++];
    p.vbass_freq        = v[k++];
    p.vbass_warmth_pct  = v[k++];
    p.glue_pct          = v[k++];
    p.glue_attack_ms    = v[k++];
    p.glue_release_ms   = v[k++];
    p.glue_mix_pct      = v[k++];
    p.glue_sc_hz        = v[k++];
    p.glue_makeup_db    = v[k++];
    p.mb_pct            = v[k++];
    p.mb_x1_hz          = v[k++];
    p.mb_x2_hz          = v[k++];
    p.mb_thresh_shift   = v[k++];
    p.mb_low_db         = v[k++];
    p.mb_mid_db         = v[k++];
    p.mb_high_db        = v[k++];
    p.width_pct         = v[k++];
    p.stage_pct         = v[k++];
    p.depth_pct         = v[k++];
    p.height_pct        = v[k++];
    p.room_mix_pct      = v[k++];
    p.room_size_pct     = v[k++];
    p.room_damping_pct  = v[k++];
    p.early_ref_pct     = v[k++];
    p.late_ref_pct      = v[k++];
    p.room_bleed_pct    = v[k++];
    p.crossfeed_on      = v[k++] > 0.5f ? 1u : 0u;
    p.crossfeed_level_db= v[k++];
    p.crossfeed_fc      = v[k++];
    p.crossfeed_delay_us= v[k++];
    p.speaker_guard_hz  = v[k++];
    p.deq_master_on     = v[k++] > 0.5f ? 1u : 0u;
    p.deq_rel_on        = v[k++] > 0.5f ? 1u : 0u;
    p.loud_auto_on      = v[k++] > 0.5f ? 1u : 0u;
    p.loud_target_lufs  = v[k++];
    p.loud_max_boost_db = v[k++];
    p.peq_count         = static_cast<uint32_t>(std::clamp(v[k++], 0.0f, static_cast<float>(HX_MAX_PEQ)));

    for (size_t i = 0; i < HX_MAX_PEQ; ++i) {
        PeqBandCfg b{};
        b.enabled     = v[k++] > 0.5f ? 1u : 0u;
        b.filter_type = static_cast<uint32_t>(std::max(0.0f, v[k++]));
        b.fc          = v[k++];
        b.gain_db     = v[k++];
        b.q           = v[k++];
        p.peq_bands[i] = b;
    }
    for (size_t i = 0; i < 4; ++i) {
        DynEqBandCfg d{};
        d.enabled    = v[k++] > 0.5f ? 1u : 0u;
        d.mode_below = v[k++] > 0.5f ? 1u : 0u;
        d.fc         = v[k++];
        d.q          = v[k++];
        d.range_db   = v[k++];
        d.thresh_db  = v[k++];
        d.attack_ms  = v[k++];
        d.release_ms = v[k++];
        p.dyn_bands[i] = d;
    }
    for (size_t i = 0; i < 4; ++i) {
        StemCfg s{};
        s.gain_db = v[k++];
        s.mute    = v[k++] > 0.5f ? 1u : 0u;
        s.solo    = v[k++] > 0.5f ? 1u : 0u;
        p.stems[i] = s;
    }
    p.stem_lo_hz = v[k++];
    p.stem_hi_hz = v[k++];
    p.dither_mode = v[k++];
    p.reso_on = v[k++];
    p.reso_depth_db = v[k++];
    p.reso_thr_db = v[k++];
    p.kick_on = v[k++]; p.kick_sens = v[k++]; p.kick_pass_ms = v[k++]; p.kick_x1 = v[k++]; p.kick_x2 = v[k++];
    for (int b = 0; b < 3; ++b) p.kick_depth_db[b] = v[k++];
    for (int b = 0; b < 3; ++b) p.kick_atk_ms[b] = v[k++];
    for (int b = 0; b < 3; ++b) p.kick_hold_ms[b] = v[k++];
    for (int b = 0; b < 3; ++b) p.kick_rel_ms[b] = v[k++];
    g_audio.setCaptureLatencyMode(static_cast<int>(v[k++] + 0.5f));
    p.room_lowcut_hz = v[k++]; p.sub_focus_pct = v[k++]; p.sub_focus_hz = v[k++];
    p.ens_mix_pct = v[k++]; p.ens_voices = v[k++]; p.ens_pitch_cents = v[k++]; p.ens_time_ms = v[k++]; p.ens_width_pct = v[k++];
    p.tape_drive_pct = v[k++]; p.tape_tone_hz = v[k++]; p.tape_bump_db = v[k++]; p.tape_mix_pct = v[k++];
    p.ms_width_pct = v[k++]; p.ms_mono_hz = v[k++];
    p.ens_timbre_pct = v[k++]; p.tape_warm_pct = v[k++]; p.ms_enhance_pct = v[k++];
    p.rack_on = v[k++]; p.rack_level = v[k++]; p.vox_exc_pct = v[k++]; p.loud_pct = v[k++]; p.loud_phon = v[k++];
    g_audio.updateParams(p);
}
}
