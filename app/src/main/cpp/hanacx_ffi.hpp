#pragma once
#include <cstdint>
#include <cstddef>

extern "C" {
    inline constexpr size_t HX_MAX_PEQ = 32;
    inline constexpr size_t HX_TEL_LEN = 192;

    struct PeqBandCfg {
        uint32_t enabled, filter_type;
        float fc, gain_db, q;
    };

    struct DynEqBandCfg {
        uint32_t enabled, mode_below;
        float fc, q, range_db, thresh_db, attack_ms, release_ms;
    };

    struct StemCfg {
        float gain_db;
        uint32_t mute, solo;
    };

    struct HanacxDspParams {
        uint32_t bypass, auto_preamp_on;
        float manual_trim_db, bass_db, bass_freq, mid_db, treble_db, mud_cut_db, clarity_db;
        uint32_t deesser_on;
        float deesser_thresh_db, deesser_depth_db, bass_enhance_pct, monitor_gain_db;
        uint32_t loudness_match_on, limiter_on, true_peak_on;
        float limiter_ceil_db, adv_release_ms;
        uint32_t lim_adaptive;
        float lim_clip_pct, exciter_pct, exciter_freq, exciter_warmth_pct, air_pct;
        float vbass_pct, vbass_freq, vbass_warmth_pct;
        float glue_pct, glue_attack_ms, glue_release_ms, glue_mix_pct, glue_sc_hz, glue_makeup_db;
        float mb_pct, mb_x1_hz, mb_x2_hz, mb_thresh_shift, mb_low_db, mb_mid_db, mb_high_db;
        float width_pct, stage_pct, depth_pct, height_pct;
        float room_mix_pct, room_size_pct, room_damping_pct, early_ref_pct, late_ref_pct, room_bleed_pct;
        uint32_t crossfeed_on;
        float crossfeed_level_db, crossfeed_fc, crossfeed_delay_us, speaker_guard_hz;
        uint32_t deq_master_on, deq_rel_on, loud_auto_on;
        float loud_target_lufs, loud_max_boost_db;
        uint32_t peq_count;
        PeqBandCfg peq_bands[HX_MAX_PEQ];
        DynEqBandCfg dyn_bands[4];
        StemCfg stems[4];
        float stem_lo_hz, stem_hi_hz;
        float dither_mode;
        float reso_on, reso_depth_db, reso_thr_db;
        float kick_on, kick_sens, kick_pass_ms, kick_x1, kick_x2;
        float kick_depth_db[3], kick_atk_ms[3], kick_hold_ms[3], kick_rel_ms[3];
        float room_lowcut_hz, sub_focus_pct, sub_focus_hz;
        float ens_mix_pct, ens_voices, ens_pitch_cents, ens_time_ms, ens_width_pct;
        float tape_drive_pct, tape_tone_hz, tape_bump_db, tape_mix_pct;
        float ms_width_pct, ms_mono_hz;
        float ens_timbre_pct, tape_warm_pct, ms_enhance_pct;
        float rack_on, rack_level, vox_exc_pct, loud_pct, loud_phon;
    };

    void* hanacx_create(uint32_t sample_rate);
    void  hanacx_destroy(void* engine);
    void  hanacx_set_params(void* engine, const HanacxDspParams* p);
    void  hanacx_process(void* engine, float* interleaved, uint32_t frames, float* out_tel);
    void  hanacx_rearm(void* engine);
    // Impulse-response convolver. build() does the FFTs (non-real-time thread); install() is a pointer swap
    // (audio thread) that returns the previous convolver, which must be released with dispose() off the audio thread.
    void* hanacx_ir_build(const float* left, const float* right, uint32_t len, uint32_t ir_sr, uint32_t engine_sr,
                          uint32_t max_ms, uint32_t normalize, uint32_t trim_lead);
    void* hanacx_ir_install(void* engine, void* convolver);
    void  hanacx_ir_dispose(void* convolver);
    void  hanacx_set_ir_params(void* engine, uint32_t on, float mix_pct, float trim_db);
}

static_assert(sizeof(PeqBandCfg) == 20, "PeqBandCfg layout mismatch with Rust");
static_assert(sizeof(DynEqBandCfg) == 32, "DynEqBandCfg layout mismatch with Rust");
static_assert(sizeof(StemCfg) == 12, "StemCfg layout mismatch with Rust");
static_assert(sizeof(HanacxDspParams) == 1244, "HanacxDspParams layout mismatch with Rust/Kotlin");
