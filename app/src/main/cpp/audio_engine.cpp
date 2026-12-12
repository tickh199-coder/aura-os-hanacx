#include "hanacx_ffi.hpp"
#include <oboe/Oboe.h>
#include <jni.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstddef>
#include <expected>
#include <memory>
#include <span>

template <typename T>
class SeqLockSlot {
    alignas(64) std::atomic<uint64_t> seq_{0};
    T data_{};

public:
    void write(const T& val) noexcept {
        uint64_t s = seq_.load(std::memory_order_relaxed);
        seq_.store(s + 1, std::memory_order_release);
        data_ = val;
        seq_.store(s + 2, std::memory_order_release);
    }

    T read() const noexcept {
        T copy{};
        for (;;) {
            uint64_t s1 = seq_.load(std::memory_order_acquire);
            if (s1 & 1u) continue;
            copy = data_;
            std::atomic_thread_fence(std::memory_order_acquire);
            if (seq_.load(std::memory_order_relaxed) == s1) return copy;
        }
    }
};

template <size_t CapFrames>
class StereoResamplingDeck {
    static_assert((CapFrames & (CapFrames - 1)) == 0, "CapFrames must be power of 2");
    std::array<float, CapFrames * 2> ring_{};
    alignas(64) std::atomic<size_t> head_{0};
    alignas(64) std::atomic<size_t> tail_{0};
    std::atomic<uint32_t> src_sr_{48000};
    double frac_pos_{0.0};

public:
    void setSourceRate(uint32_t sr) noexcept { src_sr_.store(std::max(8000u, sr), std::memory_order_relaxed); }

    void clear() noexcept {
        tail_.store(head_.load(std::memory_order_acquire), std::memory_order_release);
        frac_pos_ = 0.0;
    }

    size_t writeInterleaved(std::span<const float> src, size_t frames) noexcept {
        const size_t h = head_.load(std::memory_order_relaxed);
        const size_t t = tail_.load(std::memory_order_acquire);
        const size_t free_f = CapFrames - (h - t);
        const size_t n = std::min(frames, free_f);
        for (size_t i = 0; i < n; ++i) {
            const size_t idx = ((h + i) & (CapFrames - 1)) * 2;
            ring_[idx]     = src[i * 2];
            ring_[idx + 1] = src[i * 2 + 1];
        }
        head_.store(h + n, std::memory_order_release);
        return n;
    }

    void readResampled(std::span<float> dst, size_t out_frames, uint32_t out_sr) noexcept {
        const size_t h = head_.load(std::memory_order_acquire);
        size_t t = tail_.load(std::memory_order_relaxed);
        const double ratio = static_cast<double>(src_sr_.load(std::memory_order_relaxed)) / static_cast<double>(out_sr);

        for (size_t i = 0; i < out_frames; ++i) {
            const size_t avail = h - t;
            if (avail < 2) {
                dst[i * 2] = 0.0f;
                dst[i * 2 + 1] = 0.0f;
                continue;
            }
            const size_t i0 = t & (CapFrames - 1);
            const size_t i1 = (t + 1) & (CapFrames - 1);
            const float a = static_cast<float>(frac_pos_);
            dst[i * 2]     = ring_[i0 * 2]     + (ring_[i1 * 2]     - ring_[i0 * 2]) * a;
            dst[i * 2 + 1] = ring_[i0 * 2 + 1] + (ring_[i1 * 2 + 1] - ring_[i0 * 2 + 1]) * a;

            frac_pos_ += ratio;
            const auto adv = static_cast<size_t>(frac_pos_);
            if (adv > 0) {
                t += std::min(adv, avail - 1);
                frac_pos_ -= static_cast<double>(adv);
            }
        }
        tail_.store(t, std::memory_order_release);
    }
};

class AuraNativeAudio final : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
    std::shared_ptr<oboe::AudioStream> stream_;
    void* rust_dsp_{nullptr};
    uint32_t hw_sr_{48000};

    StereoResamplingDeck<131072> decks_[2];
    std::atomic<uint32_t> active_deck_{0};
    std::atomic<uint32_t> fade_total_frames_{0};
    uint32_t fade_cur_frame_{0};
    uint32_t last_deck_{0};

    std::array<float, 4096 * 2> scratch_{};
    std::array<HanacxDspParams, 2> param_slots_{};
    std::atomic<uint32_t> param_slot_{0};
    std::atomic<uint64_t> param_seq_{0};
    uint64_t applied_seq_{0};

    std::atomic<uint32_t> fade_in_frames_{0};
    std::atomic<bool> capture_mode_{false};
    std::atomic<uint32_t> burst_frames_{192};
    std::atomic<uint32_t> buffer_frames_{384};
    std::atomic<int32_t> sharing_mode_{-1};
    std::atomic<int32_t> audio_api_{1};
    std::atomic<uint32_t> dsp_cpu_us_{0};
    SeqLockSlot<std::array<float, HX_TEL_LEN>> tel_slot_;

public:
    AuraNativeAudio() = default;
    ~AuraNativeAudio() override { stop(); }
    AuraNativeAudio(const AuraNativeAudio&) = delete("Singleton hardware audio engine");
    AuraNativeAudio& operator=(const AuraNativeAudio&) = delete("Singleton hardware audio engine");

    std::expected<uint32_t, oboe::Result> start(uint32_t preferred_sr) {
        stop();
        auto tryOpen = [&](oboe::SharingMode sharing) -> oboe::Result {
            oboe::AudioStreamBuilder b;
            b.setDirection(oboe::Direction::Output)
             ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
             ->setSharingMode(sharing)
             ->setFormat(oboe::AudioFormat::Float)
             ->setChannelCount(oboe::ChannelCount::Stereo)
             ->setUsage(oboe::Usage::Media)
             ->setContentType(oboe::ContentType::Music)
             ->setSampleRate(static_cast<int32_t>(preferred_sr))
             ->setDataCallback(this)
             ->setErrorCallback(this);
            return b.openStream(stream_);
        };

        auto res = tryOpen(oboe::SharingMode::Exclusive);
        if (res != oboe::Result::OK) {
            res = tryOpen(oboe::SharingMode::Shared);
        }
        if (res != oboe::Result::OK) return std::unexpected(res);

        hw_sr_ = static_cast<uint32_t>(stream_->getSampleRate());
        burst_frames_.store(static_cast<uint32_t>(std::max<int32_t>(1, stream_->getFramesPerBurst())), std::memory_order_release);
        buffer_frames_.store(static_cast<uint32_t>(std::max<int32_t>(1, stream_->getBufferSizeInFrames())), std::memory_order_release);
        sharing_mode_.store(stream_->getSharingMode() == oboe::SharingMode::Exclusive ? 1 : 0, std::memory_order_release);
        audio_api_.store(stream_->getAudioApi() == oboe::AudioApi::AAudio ? 1 : 0, std::memory_order_release);
        rust_dsp_ = hanacx_create(hw_sr_);
        if (auto r = stream_->requestStart(); r != oboe::Result::OK) return std::unexpected(r);
        return hw_sr_;
    }

    void stop() {
        sharing_mode_.store(-1, std::memory_order_release);
        if (stream_) { stream_->stop(); stream_->close(); stream_.reset(); }
        if (rust_dsp_) { hanacx_destroy(rust_dsp_); rust_dsp_ = nullptr; }
    }

    size_t pushDeck(int deck, std::span<const float> pcm, size_t frames, uint32_t sr) noexcept {
        if (deck < 0 || deck > 1) return 0;
        decks_[deck].setSourceRate(sr);
        return decks_[deck].writeInterleaved(pcm, frames);
    }

    void switchDeck(int deck, int crossfade_ms) noexcept {
        if (deck < 0 || deck > 1) return;
        const uint32_t f = (crossfade_ms > 0) ? (hw_sr_ * static_cast<uint32_t>(crossfade_ms) / 1000u) : 0u;
        fade_total_frames_.store(f, std::memory_order_release);
        active_deck_.store(static_cast<uint32_t>(deck), std::memory_order_release);
    }

    void clearDeck(int deck) noexcept {
        if (deck == 0 || deck == 1) {
            decks_[deck].clear();
            fade_in_frames_.store(hw_sr_ / 80u, std::memory_order_release); // ~12.5ms zero-click ramp
        }
    }

    void setCaptureMode(bool enabled) noexcept {
        capture_mode_.store(enabled, std::memory_order_release);
        if (enabled) {
            fade_in_frames_.store(hw_sr_ / 60u, std::memory_order_release);
        }
    }

    void updateParams(const HanacxDspParams& p) noexcept {
        const uint32_t next = 1u - param_slot_.load(std::memory_order_relaxed);
        param_slots_[next] = p;
        param_slot_.store(next, std::memory_order_release);
        param_seq_.fetch_add(1, std::memory_order_release);
    }

    void rearm() noexcept { if (rust_dsp_) hanacx_rearm(rust_dsp_); }
    std::array<float, HX_TEL_LEN> readTelemetry() const noexcept { return tel_slot_.read(); }
    std::array<float, 8> readEngineInfo() const noexcept {
        int32_t xruns = 0;
        if (stream_) {
            auto xr = stream_->getXRunCount();
            if (xr) xruns = xr.value();
        }
        return {
            static_cast<float>(hw_sr_),
            static_cast<float>(burst_frames_.load(std::memory_order_acquire)),
            static_cast<float>(buffer_frames_.load(std::memory_order_acquire)),
            static_cast<float>(sharing_mode_.load(std::memory_order_acquire)),
            static_cast<float>(audio_api_.load(std::memory_order_acquire)),
            static_cast<float>(xruns),
            static_cast<float>(dsp_cpu_us_.load(std::memory_order_acquire)),
            capture_mode_.load(std::memory_order_acquire) ? 1.0f : 0.0f
        };
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream*, void* audioData, int32_t numFrames) override {
        const auto frames = static_cast<size_t>(std::min<int32_t>(numFrames, 4096));
        std::span<float> out(static_cast<float*>(audioData), frames * 2);

        const uint32_t target_deck = active_deck_.load(std::memory_order_acquire);
        if (target_deck != last_deck_) {
            fade_cur_frame_ = fade_total_frames_.load(std::memory_order_acquire);
            last_deck_ = target_deck;
        }

        decks_[target_deck].readResampled(out, frames, hw_sr_);

        if (fade_cur_frame_ > 0) {
            const uint32_t tot = std::max(1u, fade_total_frames_.load(std::memory_order_relaxed));
            std::span<float> prev_buf(scratch_.data(), frames * 2);
            decks_[1u - target_deck].readResampled(prev_buf, frames, hw_sr_);
            for (size_t i = 0; i < frames; ++i) {
                const float t = 1.0f - static_cast<float>(fade_cur_frame_) / static_cast<float>(tot);
                const float g_in  = std::sin(t * 1.5707963f);
                const float g_out = std::cos(t * 1.5707963f);
                out[i * 2]     = out[i * 2]     * g_in + prev_buf[i * 2]     * g_out;
                out[i * 2 + 1] = out[i * 2 + 1] * g_in + prev_buf[i * 2 + 1] * g_out;
                if (fade_cur_frame_ > 0) --fade_cur_frame_;
            }
        }

        uint32_t ramp = fade_in_frames_.load(std::memory_order_acquire);
        if (ramp > 0) {
            const uint32_t total_ramp = std::max(1u, hw_sr_ / 60u);
            for (size_t i = 0; i < frames && ramp > 0; ++i, --ramp) {
                const float g = 1.0f - static_cast<float>(ramp) / static_cast<float>(total_ramp);
                out[i * 2] *= g;
                out[i * 2 + 1] *= g;
            }
            fade_in_frames_.store(ramp, std::memory_order_release);
        }

        if (rust_dsp_) {
            const uint64_t seq = param_seq_.load(std::memory_order_acquire);
            if (seq != applied_seq_) {
                hanacx_set_params(rust_dsp_, &param_slots_[param_slot_.load(std::memory_order_acquire)]);
                applied_seq_ = seq;
            }
            const auto t0 = std::chrono::steady_clock::now();
            std::array<float, HX_TEL_LEN> tel{};
            hanacx_process(rust_dsp_, out.data(), static_cast<uint32_t>(frames), tel.data());
            const auto us = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - t0).count();
            dsp_cpu_us_.store(static_cast<uint32_t>(std::max<long long>(1, us)), std::memory_order_release);
            tel_slot_.write(tel);
        }
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream*, oboe::Result error) override {
        if (error == oboe::Result::ErrorDisconnected) (void)start(hw_sr_);
    }
};

static AuraNativeAudio g_audio;

extern "C" {

JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_startEngine(JNIEnv*, jobject, jint sr) {
    auto r = g_audio.start(static_cast<uint32_t>(sr));
    return r ? static_cast<jint>(*r) : -1;
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_stopEngine(JNIEnv*, jobject) {
    g_audio.stop();
}

JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_pushPcmDeck(
    JNIEnv* env, jobject, jint deck, jfloatArray samples, jint frames, jint srcSr) {
    if (!samples || frames <= 0) return 0;
    const jsize arr_len = env->GetArrayLength(samples);
    if (arr_len < frames * 2) return 0;
    jfloat* ptr = env->GetFloatArrayElements(samples, nullptr);
    if (!ptr) return 0;
    const size_t written = g_audio.pushDeck(
        deck,
        std::span<const float>(ptr, static_cast<size_t>(frames) * 2),
        static_cast<size_t>(frames),
        static_cast<uint32_t>(srcSr)
    );
    env->ReleaseFloatArrayElements(samples, ptr, JNI_ABORT);
    return static_cast<jint>(written);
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

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_rearmDsp(JNIEnv*, jobject) {
    g_audio.rearm();
}

JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_readTelemetry(JNIEnv* env, jobject, jfloatArray out) {
    if (!out || env->GetArrayLength(out) < static_cast<jsize>(HX_TEL_LEN)) return JNI_FALSE;
    auto tel = g_audio.readTelemetry();
    env->SetFloatArrayRegion(out, 0, HX_TEL_LEN, tel.data());
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_readEngineInfo(JNIEnv* env, jobject, jfloatArray out) {
    if (!out || env->GetArrayLength(out) < 8) return JNI_FALSE;
    auto info = g_audio.readEngineInfo();
    env->SetFloatArrayRegion(out, 0, 8, info.data());
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeAudioBridge_updateDspVector(JNIEnv* env, jobject, jfloatArray vec) {
    if (!vec || env->GetArrayLength(vec) < 266) return;
    jfloat* v = env->GetFloatArrayElements(vec, nullptr);
    if (!v) return;
    HanacxDspParams p{};
    int k = 0;
    p.bypass            = v[k++] > 0.5f ? 1u : 0u;
    p.auto_preamp_on    = v[k++] > 0.5f ? 1u : 0u;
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
    p.peq_count         = static_cast<uint32_t>(v[k++]);

    for (size_t i = 0; i < HX_MAX_PEQ; ++i) {
        p.peq_bands[i] = { v[k++] > 0.5f ? 1u : 0u, static_cast<uint32_t>(v[k++]), v[k++], v[k++], v[k++] };
    }
    for (size_t i = 0; i < 4; ++i) {
        p.dyn_bands[i] = { v[k++] > 0.5f ? 1u : 0u, v[k++] > 0.5f ? 1u : 0u, v[k++], v[k++], v[k++], v[k++], v[k++], v[k++] };
    }
    for (size_t i = 0; i < 4; ++i) {
        p.stems[i] = { v[k++], v[k++] > 0.5f ? 1u : 0u, v[k++] > 0.5f ? 1u : 0u };
    }

    env->ReleaseFloatArrayElements(vec, v, JNI_ABORT);
    g_audio.updateParams(p);
}
}
