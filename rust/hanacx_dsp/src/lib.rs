mod convolver;
use std::f64::consts::{LN_2, PI, SQRT_2};

pub const MAX_PEQ_BANDS: usize = 32;
pub const TELEMETRY_LEN: usize = 192;
pub const SPEC_BANDS: usize = 64;
/// Pre-DSP spectrum = every second analyser band (index 2k+1), reported in telemetry[160..192].
pub const PRE_BANDS: usize = 32;
/// Resonance suppressor bands: pre-spectrum bands RESO_FIRST .. RESO_FIRST+RESO_N (about 150 Hz .. 12 kHz).
const RESO_FIRST: usize = 8;
const RESO_N: usize = 22;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct PeqBandCfg {
    pub enabled: u32,
    pub filter_type: u32,
    pub fc: f32,
    pub gain_db: f32,
    pub q: f32,
}

#[repr(C)]
#[derive(Clone, Copy)]
pub struct DynEqBandCfg {
    pub enabled: u32,
    pub mode_below: u32,
    pub fc: f32,
    pub q: f32,
    pub range_db: f32,
    pub thresh_db: f32,
    pub attack_ms: f32,
    pub release_ms: f32,
}

#[repr(C)]
#[derive(Clone, Copy)]
pub struct StemCfg {
    pub gain_db: f32,
    pub mute: u32,
    pub solo: u32,
}

#[repr(C)]
#[derive(Clone, Copy)]
pub struct HanacxDspParams {
    pub bypass: u32,
    pub auto_preamp_on: u32,
    pub manual_trim_db: f32,
    pub bass_db: f32,
    pub bass_freq: f32,
    pub mid_db: f32,
    pub treble_db: f32,
    pub mud_cut_db: f32,
    pub clarity_db: f32,
    pub deesser_on: u32,
    pub deesser_thresh_db: f32,
    pub deesser_depth_db: f32,
    pub bass_enhance_pct: f32,
    pub monitor_gain_db: f32,
    pub loudness_match_on: u32,
    pub limiter_on: u32,
    pub true_peak_on: u32,
    pub limiter_ceil_db: f32,
    pub adv_release_ms: f32,
    pub lim_adaptive: u32,
    pub lim_clip_pct: f32,
    pub exciter_pct: f32,
    pub exciter_freq: f32,
    pub exciter_warmth_pct: f32,
    pub air_pct: f32,
    pub vbass_pct: f32,
    pub vbass_freq: f32,
    pub vbass_warmth_pct: f32,
    pub glue_pct: f32,
    pub glue_attack_ms: f32,
    pub glue_release_ms: f32,
    pub glue_mix_pct: f32,
    pub glue_sc_hz: f32,
    pub glue_makeup_db: f32,
    pub mb_pct: f32,
    pub mb_x1_hz: f32,
    pub mb_x2_hz: f32,
    pub mb_thresh_shift: f32,
    pub mb_low_db: f32,
    pub mb_mid_db: f32,
    pub mb_high_db: f32,
    pub width_pct: f32,
    pub stage_pct: f32,
    pub depth_pct: f32,
    pub height_pct: f32,
    pub room_mix_pct: f32,
    pub room_size_pct: f32,
    pub room_damping_pct: f32,
    pub early_ref_pct: f32,
    pub late_ref_pct: f32,
    pub room_bleed_pct: f32,
    pub crossfeed_on: u32,
    pub crossfeed_level_db: f32,
    pub crossfeed_fc: f32,
    pub crossfeed_delay_us: f32,
    pub speaker_guard_hz: f32,
    pub deq_master_on: u32,
    pub deq_rel_on: u32,
    pub loud_auto_on: u32,
    pub loud_target_lufs: f32,
    pub loud_max_boost_db: f32,
    pub peq_count: u32,
    pub peq_bands: [PeqBandCfg; MAX_PEQ_BANDS],
    pub dyn_bands: [DynEqBandCfg; 4],
    pub stems: [StemCfg; 4],
    pub stem_lo_hz: f32,
    pub stem_hi_hz: f32,
    /// 0 = off, 1 = TPDF dither at 16-bit LSB, 2 = TPDF dither at 24-bit LSB
    pub dither_mode: f32,
    /// Resonance suppressor (Soothe-style dynamic notches): on flag, max cut depth in dB, trigger threshold in dB above neighbours
    pub reso_on: f32,
    pub reso_depth_db: f32,
    pub reso_thr_db: f32,
    /// Kick-triggered sidechain ducker, 3 bands (LR4 split at x1/x2): on flag, detector sensitivity %, ms the kick's own click is
    /// let through before ducking starts, crossovers in Hz, then per band (low, mid, high) depth dB (<= 0), attack ms, hold ms, release ms.
    pub kick_on: f32,
    pub kick_sens: f32,
    pub kick_pass_ms: f32,
    pub kick_x1: f32,
    pub kick_x2: f32,
    pub kick_depth_db: [f32; 3],
    pub kick_atk_ms: [f32; 3],
    pub kick_hold_ms: [f32; 3],
    pub kick_rel_ms: [f32; 3],
    pub room_lowcut_hz: f32,
    pub sub_focus_pct: f32,
    pub sub_focus_hz: f32,
    pub ens_mix_pct: f32,
    pub ens_voices: f32,
    pub ens_pitch_cents: f32,
    pub ens_time_ms: f32,
    pub ens_width_pct: f32,
    pub tape_drive_pct: f32,
    pub tape_tone_hz: f32,
    pub tape_bump_db: f32,
    pub tape_mix_pct: f32,
    pub ms_width_pct: f32,
    pub ms_mono_hz: f32,
    pub ens_timbre_pct: f32,
    pub tape_warm_pct: f32,
    pub ms_enhance_pct: f32,
    pub rack_on: f32,
    pub rack_level: f32,
    pub vox_exc_pct: f32,
    pub loud_pct: f32,
    pub loud_phon: f32,
}

impl Default for HanacxDspParams {
    fn default() -> Self {
        let mut p: Self = unsafe { std::mem::zeroed() };
        p.auto_preamp_on = 1;
        p.stem_lo_hz = 220.0;
        p.dither_mode = 1.0;
        p.reso_depth_db = 6.0;
        p.reso_thr_db = 5.0;
        p.stem_hi_hz = 4000.0;
        p.bass_freq = 85.0;
        p.deesser_on = 1;
        p.deesser_thresh_db = -18.0;
        p.deesser_depth_db = 1.5;
        p.loudness_match_on = 1;
        p.limiter_on = 1;
        p.true_peak_on = 1;
        p.limiter_ceil_db = -0.3;
        p.adv_release_ms = 80.0;
        p.exciter_freq = 110.0;
        p.vbass_freq = 80.0;
        p.glue_attack_ms = 12.0;
        p.glue_release_ms = 220.0;
        p.glue_mix_pct = 100.0;
        p.glue_sc_hz = 20.0;
        p.mb_x1_hz = 160.0;
        p.mb_x2_hz = 3200.0;
        p.width_pct = 100.0;
        p.stage_pct = 50.0;
        p.depth_pct = 30.0;
        p.room_size_pct = 100.0;
        p.room_damping_pct = 35.0;
        p.early_ref_pct = 20.0;
        p.late_ref_pct = 15.0;
        p.crossfeed_level_db = 4.5;
        p.crossfeed_fc = 700.0;
        p.crossfeed_delay_us = 250.0;
        p.speaker_guard_hz = 10.0;
        p.kick_sens = 55.0; p.kick_pass_ms = 6.0; p.kick_x1 = 150.0; p.kick_x2 = 2500.0;
        p.kick_depth_db = [-9.0, -3.0, 0.0]; p.kick_atk_ms = [1.5, 2.0, 2.0];
        p.kick_hold_ms = [40.0, 30.0, 20.0]; p.kick_rel_ms = [160.0, 110.0, 80.0];
        p.room_lowcut_hz = 130.0; p.sub_focus_hz = 70.0;
        p.ens_voices = 6.0; p.ens_pitch_cents = 14.0; p.ens_time_ms = 25.0; p.ens_width_pct = 80.0;
        p.tape_tone_hz = 14000.0; p.ms_width_pct = 100.0; p.ens_timbre_pct = 60.0; p.tape_warm_pct = 30.0; p.rack_on = 1.0; p.rack_level = 0.0; p.loud_phon = 70.0;
        p.loud_target_lufs = -14.0;
        p.loud_max_boost_db = 9.0;
        p.peq_count = 10;
        let freqs = [31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0];
        for (i, &f) in freqs.iter().enumerate() {
            p.peq_bands[i] = PeqBandCfg { enabled: 1, filter_type: 0, fc: f, gain_db: 0.0, q: 1.41 };
        }
        p
    }
}

#[derive(Clone, Copy, Default)]
struct Biquad64 {
    b0: f64, b1: f64, b2: f64, a1: f64, a2: f64,
    z1_l: f64, z2_l: f64, z1_r: f64, z2_r: f64,
    // Target coefficients: set() only moves the targets and process() glides to them (~4 ms),
    // so dragging a PEQ node or a tone knob never produces zipper noise / clicks.
    tb0: f64, tb1: f64, tb2: f64, ta1: f64, ta2: f64,
    init: bool, moving: bool,
}

impl Biquad64 {
    fn set(&mut self, ftype: u32, fc: f64, gain_db: f64, q: f64, fs: f64) {
        let f = fc.clamp(15.0, fs * 0.48);
        let q = q.clamp(0.1, 18.0);
        let w0 = 2.0 * PI * f / fs;
        let cw = w0.cos();
        let sw = w0.sin();
        let a = 10.0_f64.powf(gain_db / 40.0);
        let alpha = sw / (2.0 * q);
        let (b0, b1, b2, a0, a1, a2) = match ftype {
            1 => {
                let beta = 2.0 * a.sqrt() * alpha;
                (
                    a * ((a + 1.0) - (a - 1.0) * cw + beta),
                    2.0 * a * ((a - 1.0) - (a + 1.0) * cw),
                    a * ((a + 1.0) - (a - 1.0) * cw - beta),
                    (a + 1.0) + (a - 1.0) * cw + beta,
                    -2.0 * ((a - 1.0) + (a + 1.0) * cw),
                    (a + 1.0) + (a - 1.0) * cw - beta,
                )
            }
            2 => {
                let beta = 2.0 * a.sqrt() * alpha;
                (
                    a * ((a + 1.0) + (a - 1.0) * cw + beta),
                    -2.0 * a * ((a - 1.0) + (a + 1.0) * cw),
                    a * ((a + 1.0) + (a - 1.0) * cw - beta),
                    (a + 1.0) - (a - 1.0) * cw + beta,
                    2.0 * ((a - 1.0) - (a + 1.0) * cw),
                    (a + 1.0) - (a - 1.0) * cw - beta,
                )
            }
            3 => ((1.0 - cw) * 0.5, 1.0 - cw, (1.0 - cw) * 0.5, 1.0 + alpha, -2.0 * cw, 1.0 - alpha),
            4 => ((1.0 + cw) * 0.5, -(1.0 + cw), (1.0 + cw) * 0.5, 1.0 + alpha, -2.0 * cw, 1.0 - alpha),
            5 => (1.0 - alpha, -2.0 * cw, 1.0 + alpha, 1.0 + alpha, -2.0 * cw, 1.0 - alpha),
            6 => (alpha, 0.0, -alpha, 1.0 + alpha, -2.0 * cw, 1.0 - alpha),
            _ => {
                if gain_db.abs() < 0.01 {
                    self.apply(1.0, 0.0, 0.0, 0.0, 0.0);
                    return;
                }
                (1.0 + alpha * a, -2.0 * cw, 1.0 - alpha * a, 1.0 + alpha / a, -2.0 * cw, 1.0 - alpha / a)
            }
        };
        self.apply(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0);
    }

    fn apply(&mut self, b0: f64, b1: f64, b2: f64, a1: f64, a2: f64) {
        self.tb0 = b0; self.tb1 = b1; self.tb2 = b2; self.ta1 = a1; self.ta2 = a2;
        if !self.init {
            self.b0 = b0; self.b1 = b1; self.b2 = b2; self.a1 = a1; self.a2 = a2;
            self.init = true;
            self.moving = false;
        } else {
            self.moving = true;
        }
    }

    #[inline(always)]
    fn glide(&mut self) {
        const K: f64 = 0.004;
        self.b0 += (self.tb0 - self.b0) * K;
        self.b1 += (self.tb1 - self.b1) * K;
        self.b2 += (self.tb2 - self.b2) * K;
        self.a1 += (self.ta1 - self.a1) * K;
        self.a2 += (self.ta2 - self.a2) * K;
        if (self.tb0 - self.b0).abs() + (self.tb1 - self.b1).abs() + (self.tb2 - self.b2).abs()
            + (self.ta1 - self.a1).abs() + (self.ta2 - self.a2).abs() < 1e-9 {
            self.b0 = self.tb0; self.b1 = self.tb1; self.b2 = self.tb2; self.a1 = self.ta1; self.a2 = self.ta2;
            self.moving = false;
        }
    }

    #[inline(always)]
    fn process(&mut self, l: f64, r: f64) -> (f64, f64) {
        if self.moving { self.glide(); }
        let yl = self.b0 * l + self.z1_l;
        self.z1_l = self.b1 * l - self.a1 * yl + self.z2_l;
        self.z2_l = self.b2 * l - self.a2 * yl;
        let yr = self.b0 * r + self.z1_r;
        self.z1_r = self.b1 * r - self.a1 * yr + self.z2_r;
        self.z2_r = self.b2 * r - self.a2 * yr;
        (yl, yr)
    }

    #[inline(always)]
    fn process_mono(&mut self, x: f64) -> f64 {
        if self.moving { self.glide(); }
        let y = self.b0 * x + self.z1_l;
        self.z1_l = self.b1 * x - self.a1 * y + self.z2_l;
        self.z2_l = self.b2 * x - self.a2 * y;
        y
    }

    fn flush(&mut self) {
        for z in [&mut self.z1_l, &mut self.z2_l, &mut self.z1_r, &mut self.z2_r] {
            if !z.is_finite() || z.abs() < 1e-30 { *z = 0.0; }
        }
    }

    fn mag_db(&self, freq_hz: f64, fs: f64) -> f64 {
        let w = 2.0 * PI * freq_hz.clamp(10.0, fs * 0.49) / fs;
        let (cw, sw) = (w.cos(), w.sin());
        let (c2, s2) = ((2.0 * w).cos(), (2.0 * w).sin());
        let nr = self.tb0 + self.tb1 * cw + self.tb2 * c2;
        let ni = -(self.tb1 * sw + self.tb2 * s2);
        let dr = 1.0 + self.ta1 * cw + self.ta2 * c2;
        let di = -(self.ta1 * sw + self.ta2 * s2);
        10.0 * ((nr * nr + ni * ni) / (dr * dr + di * di).max(1e-18)).log10()
    }
}

#[inline(always)]
fn ln_cosh_safe(x: f64) -> f64 {
    let a = x.abs();
    a + (-2.0 * a).exp().ln_1p() - LN_2
}

/// Schroeder all-pass used as an input diffuser so the FDN is fed a smeared, density-rich signal (no metallic ringing).
struct Allpass { buf: Vec<f64>, pos: usize }
impl Allpass {
    fn new(len: usize) -> Self { Self { buf: vec![0.0; len.max(8)], pos: 0 } }
    #[inline(always)]
    fn process(&mut self, x: f64, g: f64) -> f64 {
        let d = self.buf[self.pos];
        let y = -g * x + d;
        self.buf[self.pos] = x + g * y;
        self.pos += 1;
        if self.pos >= self.buf.len() { self.pos = 0; }
        y
    }
}

struct HallFdn {
    ap_l: [Allpass; 2],
    ap_r: [Allpass; 2],
    lines: [Vec<f64>; 8],
    pos: [usize; 8],
    lens: [usize; 8],
    damp_lp: [f64; 8],
    pre_l: Vec<f64>,
    pre_r: Vec<f64>,
    pre_pos: usize,
    hp: Biquad64,
    hp_fc: f64,
}

impl HallFdn {
    fn new(fs: f64) -> Self {
        let primes = [1487, 1741, 2089, 2393, 2713, 3049, 3457, 3821];
        let scale = fs / 48000.0;
        let lens = primes.map(|p| ((p as f64 * scale).round() as usize).max(64));
        let lines = std::array::from_fn(|i| vec![0.0; lens[i] * 2]);
        let pre_len = ((fs * 0.08).round() as usize).max(64);
        let mut hp = Biquad64::default();
        hp.set(4, 130.0, 0.0, SQRT_2 * 0.5, fs);
        let apl = |t: f64| ((fs * t).round() as usize).max(8);
        Self {
            ap_l: [Allpass::new(apl(0.0032)), Allpass::new(apl(0.0047))],
            ap_r: [Allpass::new(apl(0.0036)), Allpass::new(apl(0.0053))],
            lines, pos: [0; 8], lens, damp_lp: [0.0; 8], pre_l: vec![0.0; pre_len], pre_r: vec![0.0; pre_len], pre_pos: 0, hp, hp_fc: 130.0 }
    }

    #[inline(always)]
    fn process(&mut self, l: f64, r: f64, p: &HanacxDspParams, fs: f64) -> (f64, f64) {
        let mix = (p.room_mix_pct as f64 / 100.0).clamp(0.0, 1.0);
        if mix < 0.005 { return (l, r); }

        // user low-cut on what feeds the reverb: keeps bass/sub dry (no boom) while vocals and highs still get the room
        let want_fc = (p.room_lowcut_hz as f64).clamp(40.0, 500.0);
        if (want_fc - self.hp_fc).abs() > 0.5 { self.hp.set(4, want_fc, 0.0, SQRT_2 * 0.5, fs); self.hp_fc = want_fc; }
        let (hl, hr) = self.hp.process(l, r);
        let pn = self.pre_l.len();
        let pre_delay = (((0.004 + 0.016 * (p.stage_pct as f64 / 100.0)) * (p.room_size_pct as f64 / 100.0).clamp(0.65, 1.5)) * fs).round() as usize;
        let pre_tap = (self.pre_pos + pn - pre_delay.min(pn - 1)) % pn;
        let wl0 = self.pre_l[pre_tap];
        let wr0 = self.pre_r[pre_tap];
        let wl1 = self.ap_l[0].process(wl0, 0.55);
        let wl = self.ap_l[1].process(wl1, 0.55);
        let wr1 = self.ap_r[0].process(wr0, 0.55);
        let wr = self.ap_r[1].process(wr1, 0.55);
        self.pre_l[self.pre_pos] = hl;
        self.pre_r[self.pre_pos] = hr;
        self.pre_pos = (self.pre_pos + 1) % pn;

        let size = (p.room_size_pct as f64 / 100.0).clamp(0.65, 1.5);
        let rt60 = 0.9 + (size - 0.65) / 0.85 * 3.0;
        let damp = ((p.room_damping_pct as f64 - 5.0) / 75.0).clamp(0.0, 1.0);
        let damp_a = 1.0 - (-2.0 * PI * (12000.0 * (2500.0 / 12000.0_f64).powf(damp)) / fs).exp();

        let mut x = [0.0_f64; 8];
        let mut early_l = 0.0;
        let mut early_r = 0.0;
        for ch in 0..8 {
            let cap = self.lines[ch].len();
            let active_len = ((self.lens[ch] as f64 * size).round() as usize).clamp(32, cap - 1);
            let ridx = (self.pos[ch] + cap - active_len) % cap;
            let raw = self.lines[ch][ridx];
            self.damp_lp[ch] += damp_a * (raw - self.damp_lp[ch]);
            let rt_g = 10.0_f64.powf(-3.0 * (active_len as f64 / fs) / rt60);
            x[ch] = self.damp_lp[ch] * rt_g;
            if ch < 4 { early_l += x[ch] * 0.25; } else { early_r += x[ch] * 0.25; }
        }

        let mut s0 = [0.0; 8];
        for i in 0..4 { s0[i] = x[2 * i] + x[2 * i + 1]; s0[i + 4] = x[2 * i] - x[2 * i + 1]; }
        let mut s1 = [0.0; 8];
        for i in 0..2 {
            s1[i] = s0[2 * i] + s0[2 * i + 1]; s1[i + 2] = s0[2 * i] - s0[2 * i + 1];
            s1[i + 4] = s0[2 * i + 4] + s0[2 * i + 5]; s1[i + 6] = s0[2 * i + 4] - s0[2 * i + 5];
        }
        let mut y = [0.0; 8];
        for i in 0..4 { y[2 * i] = (s1[i] + s1[i + 4]) * 0.35355339; y[2 * i + 1] = (s1[i] - s1[i + 4]) * 0.35355339; }

        for ch in 0..8 {
            let inp = if ch % 2 == 0 { wl } else { wr } * 0.5;
            let cap = self.lines[ch].len();
            self.lines[ch][self.pos[ch]] = y[ch] + inp;
            self.pos[ch] = (self.pos[ch] + 1) % cap;
        }

        let late_l = (x[0] + x[2] - x[4] + x[6]) * 0.35;
        let late_r = (x[1] - x[3] + x[5] + x[7]) * 0.35;
        let depth_n = (p.depth_pct as f64 / 100.0).clamp(0.0, 1.0);
        let eg = mix * (p.early_ref_pct as f64 / 100.0) * 1.5 * (0.85 + depth_n * 0.3);
        let lg = mix * (p.late_ref_pct as f64 / 100.0) * 2.4 * (0.80 + depth_n * 0.5);
        let bleed = (p.room_bleed_pct as f64 / 100.0).clamp(0.0, 0.6);
        let wet_l = early_l * eg + early_r * eg * bleed + late_l * lg;
        let wet_r = early_r * eg + early_l * eg * bleed + late_r * lg;
        let dry_c = 1.0 / (1.0 + eg * eg + lg * lg).sqrt();
        (l * dry_c + wet_l, r * dry_c + wet_r)
    }
}

/// Kick-triggered sidechain ducker working per band. The kick is found inside the mix itself (30-140 Hz band, fast envelope against a slow one),
/// every hit starts a timer, and each of three phase-coherent LR4 bands follows its own pass-through / attack / hold / release curve.
/// "Pass-through" delays the start of the ducking by a few ms so the kick's click still arrives while the sustained bass/body under it is
/// pushed away, which is what makes a mixed-down kick punch through instead of simply getting quieter.
#[derive(Clone)]
struct KickDuck {
    det_lp: [Biquad64; 2], det_hp: Biquad64,
    lp1: [Biquad64; 2], hp1: [Biquad64; 2], lp2: [Biquad64; 2], hp2: [Biquad64; 2],
    ap_lp2: [Biquad64; 2], ap_hp2: [Biquad64; 2],
    ef: f64, es: f64, since: f64, armed: bool,
    ca_f: f64, cr_f: f64, ca_s: f64, cr_s: f64, ratio: f64, abs_thr: f64, refractory: f64, pass_s: f64,
    hold_s: [f64; 3], rel_c: [f64; 3], atk_c: [f64; 3], depth: [f64; 3],
    sh: [f64; 3], gain: [f64; 3], tick: u32,
    gr_db: [f32; 3], hit: f32, hit_decay: f32,
}

impl KickDuck {
    fn new() -> Self {
        Self {
            det_lp: [Biquad64::default(); 2], det_hp: Biquad64::default(),
            lp1: [Biquad64::default(); 2], hp1: [Biquad64::default(); 2], lp2: [Biquad64::default(); 2], hp2: [Biquad64::default(); 2],
            ap_lp2: [Biquad64::default(); 2], ap_hp2: [Biquad64::default(); 2],
            ef: 0.0, es: 0.0, since: 1e9, armed: true,
            ca_f: 0.0, cr_f: 0.0, ca_s: 0.0, cr_s: 0.0, ratio: 2.0, abs_thr: 0.01, refractory: 4000.0, pass_s: 0.0,
            hold_s: [0.0; 3], rel_c: [0.0; 3], atk_c: [1.0; 3], depth: [0.0; 3],
            sh: [0.0; 3], gain: [1.0; 3], tick: 0, gr_db: [0.0; 3], hit: 0.0, hit_decay: 0.9997,
        }
    }

    fn configure(&mut self, p: &HanacxDspParams, fs: f64) {
        let q = std::f64::consts::FRAC_1_SQRT_2;
        let x1 = (p.kick_x1 as f64).clamp(60.0, 400.0);
        let x2 = (p.kick_x2 as f64).clamp(x1 * 2.0, 9000.0);
        for f in self.lp1.iter_mut() { f.set(3, x1, 0.0, q, fs); }
        for f in self.hp1.iter_mut() { f.set(4, x1, 0.0, q, fs); }
        for f in self.lp2.iter_mut().chain(self.ap_lp2.iter_mut()) { f.set(3, x2, 0.0, q, fs); }
        for f in self.hp2.iter_mut().chain(self.ap_hp2.iter_mut()) { f.set(4, x2, 0.0, q, fs); }
        for f in self.det_lp.iter_mut() { f.set(3, 140.0, 0.0, q, fs); }
        self.det_hp.set(4, 30.0, 0.0, q, fs);
        let c = |ms: f64| 1.0 - (-1.0 / (fs * ms / 1000.0)).exp();
        self.ca_f = c(0.5); self.cr_f = c(25.0); self.ca_s = c(40.0); self.cr_s = c(350.0);
        let sens = (p.kick_sens as f64).clamp(0.0, 100.0);
        self.ratio = 1.0 + (100.0 - sens) * 0.03;                       // 1.0 (touchy) .. 4.0 (only clear hits)
        self.abs_thr = 10.0_f64.powf((-26.0 - sens * 0.16) / 20.0);     // -26 dBFS .. -42 dBFS on the 30-140 Hz band
        self.refractory = fs * 0.09;
        self.pass_s = (p.kick_pass_ms as f64).clamp(0.0, 25.0) * fs / 1000.0;
        for b in 0..3 {
            self.hold_s[b] = (p.kick_hold_ms[b] as f64).clamp(0.0, 400.0) * fs / 1000.0;
            self.rel_c[b] = 1.0 / ((p.kick_rel_ms[b] as f64).clamp(10.0, 1500.0) * fs / 1000.0);
            // coefficient per 4-sample control step
            self.atk_c[b] = 1.0 - (-4.0 / ((p.kick_atk_ms[b] as f64).clamp(0.3, 100.0) * fs / 1000.0)).exp();
            self.depth[b] = -(p.kick_depth_db[b] as f64).abs().min(24.0);
        }
        self.hit_decay = (-1.0 / (fs * 0.08)).exp() as f32;
    }

    #[inline]
    fn process(&mut self, l: f64, r: f64) -> (f64, f64) {
        // --- kick detector (mono, 30-140 Hz)
        let m = 0.5 * (l + r);
        let d0 = self.det_lp[0].process_mono(m);
        let d1 = self.det_lp[1].process_mono(d0);
        let d = self.det_hp.process_mono(d1).abs();
        self.ef += (d - self.ef) * if d > self.ef { self.ca_f } else { self.cr_f };
        self.es += (d - self.es) * if d > self.es { self.ca_s } else { self.cr_s };
        self.since += 1.0;
        if self.armed && self.ef > self.es * self.ratio && self.ef > self.abs_thr && self.since > self.refractory {
            self.since = 0.0; self.armed = false; self.hit = 1.0;
        }
        if self.ef < self.es * 1.15 { self.armed = true; }
        self.hit *= self.hit_decay;

        // --- per-band ducking curves, refreshed every 4 samples
        self.tick = self.tick.wrapping_add(1);
        if (self.tick & 3) == 0 {
            let u0 = self.since - self.pass_s;
            for b in 0..3 {
                let shape = if u0 < 0.0 { 0.0 } else if u0 < self.hold_s[b] { 1.0 } else { (-(u0 - self.hold_s[b]) * self.rel_c[b]).exp() };
                let c = if shape > self.sh[b] { self.atk_c[b] } else { 0.25 };
                self.sh[b] += (shape - self.sh[b]) * c;
                let g_db = self.depth[b] * self.sh[b];
                self.gain[b] = if g_db > -0.01 { 1.0 } else { 10.0_f64.powf(g_db / 20.0) };
                self.gr_db[b] = g_db as f32;
            }
        }

        // --- LR4 three-band split, low band all-pass-matched to the second crossover so the bands re-sum flat
        let (mut ll, mut lr) = self.lp1[0].process(l, r);
        (ll, lr) = self.lp1[1].process(ll, lr);
        let (mut hl, mut hr) = self.hp1[0].process(l, r);
        (hl, hr) = self.hp1[1].process(hl, hr);
        let (mut ml, mut mr) = self.lp2[0].process(hl, hr);
        (ml, mr) = self.lp2[1].process(ml, mr);
        let (mut tl, mut tr) = self.hp2[0].process(hl, hr);
        (tl, tr) = self.hp2[1].process(tl, tr);
        let (mut al, mut ar) = self.ap_lp2[0].process(ll, lr);
        (al, ar) = self.ap_lp2[1].process(al, ar);
        let (mut bl, mut br) = self.ap_hp2[0].process(ll, lr);
        (bl, br) = self.ap_hp2[1].process(bl, br);
        let (lo_l, lo_r) = (al + bl, ar + br);
        (lo_l * self.gain[0] + ml * self.gain[1] + tl * self.gain[2],
         lo_r * self.gain[0] + mr * self.gain[1] + tr * self.gain[2])
    }
}


pub struct HanacxEngine {
    dither_rng: u32,
    dither_hold: u32,
    reso: [Biquad64; RESO_N],
    reso_cut: [f64; RESO_N],
    reso_applied: [f64; RESO_N],
    kick: KickDuck,
    reso_max_cut: f32,
    fs: f64,
    params: HanacxDspParams,
    auto_preamp_db: f64,
    stem_gs: [f64; 4],
    stem_lo: [Biquad64; 3], stem_hi: [Biquad64; 2],
    stem_mid_lp: [Biquad64; 2], stem_high_hp: [Biquad64; 2], stem_direct_ap: [Biquad64; 2],
    mud: Biquad64, bass: Biquad64, mid: Biquad64, treble: Biquad64, clarity: Biquad64,
    peq: [Biquad64; MAX_PEQ_BANDS],
    deess_sc: Biquad64, deess_eq: Biquad64, deess_env: f64, deess_gr: f64,
    deq_sc: [Biquad64; 4], deq_eq: [Biquad64; 4], deq_env: [f64; 4], deq_dg: [f64; 4], deq_lt: f64,
    mb_lo: [Biquad64; 3], mb_up: [Biquad64; 2], mb_md: [Biquad64; 2], mb_hi: [Biquad64; 2],
    mb_env: [f64; 3], mb_gr: [f64; 3],
    guard_hpf: [Biquad64; 2],
    ex_lp: [f64; 4], ex_hp: [f64; 2],
    vb_lp: [f64; 4], vb_env: [f64; 2], vb_hp: [f64; 4], vb_out_lp: [f64; 4],
    sf_lp: [f64; 4],
    ens_buf: Vec<f64>, ens_pos: usize, ens_ph: [f64; 8], ens_in: [f64; 3],
    tp_lo: [f64; 2], tp_tone: [f64; 2],
    ms_lp: f64,
    ens_ph2: [f64; 8], ens_vlp: [f64; 8], tp_dc: [f64; 2],
    ms_hp: f64, ms_apx: [f64; 3], ms_apy: [f64; 3],
    rk_ei: f64, rk_eo: f64, rk_g: f64, ld_lp: [f64; 2], ld_hl: [f64; 2], vx: [f64; 2],
    air_hp: [f64; 2], air_u: [f64; 2], air_f: [f64; 2],
    glue_sc_hp: [f64; 2], glue_env: f64, glue_gr: f64,
    haas_l: Vec<f64>, haas_r: Vec<f64>, haas_pos: usize,
    height_shelf: Biquad64,
    cf_shelf: Biquad64, cf_lp: Biquad64, cf_dl: Vec<f64>, cf_dr: Vec<f64>, cf_pos: usize,
    hall: HallFdn,
    la_len: usize, la_l: Vec<f32>, la_r: Vec<f32>, la_pk: Vec<f32>, la_pos: usize, lim_gain: f32, lim_gs: f32,
    tp_hist_l: [f32; 16], tp_hist_r: [f32; 16], tp_idx: usize, tp_coefs: [[f32; 16]; 3],
    byp_l: Vec<f32>, byp_r: Vec<f32>, byp_pos: usize,
    k1_pre: Biquad64, k2_pre: Biquad64, k1_post: Biquad64, k2_post: Biquad64,
    lufs_acc_pre: f64, lufs_acc_post: f64, lufs_cnt: usize, lufs_n100: usize,
    lufs_ring_pre: [f64; 30], lufs_ring_post: [f64; 30], lufs_rpos: usize, lufs_filled: usize,
    lufs_hist_cnt: [u32; 751], lufs_hist_sum: [f64; 751],
    lufs_m: f32, lufs_s: f32, lufs_i: f32, lufs_src_s: f32, auto_norm_db: f64,
    dc_x1: [f64; 2], dc_y1: [f64; 2],
    spec_bp: [Biquad64; SPEC_BANDS], spec_env: [f64; SPEC_BANDS],
    pre_bp: [Biquad64; PRE_BANDS], pre_env: [f64; PRE_BANDS],
    spec_fc: [f64; SPEC_BANDS], spec_ca: [f64; SPEC_BANDS], spec_cr: [f64; SPEC_BANDS],
    fault_bypass: bool,
    /// True while the pure pass-through path (bypass) is running; `xf` holds one block of dry input for the cross-fades.
    direct_active: bool, xf: Vec<f32>, leave_active: bool, leave_k: usize,
    ir: Option<Box<convolver::Convolver>>, ir_on: bool, ir_mix: f32, ir_wet_gain: f32,
}

impl HanacxEngine {
    pub fn new(sample_rate: u32) -> Self {
        let fs = (sample_rate.max(8000)) as f64;
        let la_len = ((fs * 0.005).round() as usize).clamp(16, 960);
        let haas_len = ((fs * 0.015).round() as usize).max(64);
        let cf_len = ((fs * 0.002).round() as usize).max(16);

        let mut tp_coefs = [[0.0_f32; 16]; 3];
        for q in 1..=3 {
            let f = q as f64 / 4.0;
            let mut sm = 0.0;
            for k in 0..16 {
                let t = (k as f64) - 7.0 - f;
                let a = PI * t;
                let sn = if t.abs() < 1e-9 { 1.0 } else { a.sin() / a };
                let u = t / 8.0;
                let w = sn * (0.42 + 0.5 * (PI * u).cos() + 0.08 * (2.0 * PI * u).cos());
                tp_coefs[q - 1][k] = w as f32;
                sm += w;
            }
            for k in 0..16 { tp_coefs[q - 1][k] /= sm as f32; }
        }

        let mut eng = Self {
            fs, params: HanacxDspParams::default(), auto_preamp_db: 0.0,
            stem_gs: [1.0; 4],
            stem_lo: [Biquad64::default(); 3], stem_hi: [Biquad64::default(); 2],
            stem_mid_lp: [Biquad64::default(); 2], stem_high_hp: [Biquad64::default(); 2], stem_direct_ap: [Biquad64::default(); 2],
            mud: Biquad64::default(), bass: Biquad64::default(), mid: Biquad64::default(), treble: Biquad64::default(), clarity: Biquad64::default(),
            peq: [Biquad64::default(); MAX_PEQ_BANDS],
            deess_sc: Biquad64::default(), deess_eq: Biquad64::default(), deess_env: 0.0, deess_gr: 0.0,
            deq_sc: [Biquad64::default(); 4], deq_eq: [Biquad64::default(); 4], deq_env: [0.0; 4], deq_dg: [0.0; 4], deq_lt: 0.0,
            mb_lo: [Biquad64::default(); 3], mb_up: [Biquad64::default(); 2], mb_md: [Biquad64::default(); 2], mb_hi: [Biquad64::default(); 2],
            mb_env: [0.0; 3], mb_gr: [0.0; 3],
            guard_hpf: [Biquad64::default(); 2],
            ex_lp: [0.0; 4], ex_hp: [0.0; 2],
            vb_lp: [0.0; 4], vb_env: [0.0; 2], vb_hp: [0.0; 4], vb_out_lp: [0.0; 4],
            sf_lp: [0.0; 4],
            ens_buf: vec![0.0; ((fs * 0.12) as usize).max(1024)], ens_pos: 0, ens_ph: [0.0, 0.9, 1.8, 2.7, 3.6, 4.5, 5.4, 6.3], ens_in: [0.0; 3],
            tp_lo: [0.0; 2], tp_tone: [0.0; 2],
            ms_lp: 0.0,
            ens_ph2: [0.0, 1.3, 2.6, 3.9, 5.2, 0.7, 2.0, 3.3], ens_vlp: [0.0; 8], tp_dc: [0.0; 2],
            ms_hp: 0.0, ms_apx: [0.0; 3], ms_apy: [0.0; 3],
            rk_ei: 0.0, rk_eo: 0.0, rk_g: 1.0, ld_lp: [0.0; 2], ld_hl: [0.0; 2], vx: [0.0; 2],
            air_hp: [0.0; 2], air_u: [0.0; 2], air_f: [0.0; 2],
            glue_sc_hp: [0.0; 2], glue_env: 0.0, glue_gr: 0.0,
            haas_l: vec![0.0; haas_len], haas_r: vec![0.0; haas_len], haas_pos: 0,
            height_shelf: Biquad64::default(),
            cf_shelf: Biquad64::default(), cf_lp: Biquad64::default(), cf_dl: vec![0.0; cf_len], cf_dr: vec![0.0; cf_len], cf_pos: 0,
            hall: HallFdn::new(fs),
            la_len, la_l: vec![0.0; la_len], la_r: vec![0.0; la_len], la_pk: vec![0.0; la_len], la_pos: 0, lim_gain: 1.0, lim_gs: 1.0,
            tp_hist_l: [0.0; 16], tp_hist_r: [0.0; 16], tp_idx: 0, tp_coefs,
            byp_l: vec![0.0; la_len], byp_r: vec![0.0; la_len], byp_pos: 0,
            k1_pre: Biquad64::default(), k2_pre: Biquad64::default(), k1_post: Biquad64::default(), k2_post: Biquad64::default(),
            lufs_acc_pre: 0.0, lufs_acc_post: 0.0, lufs_cnt: 0, lufs_n100: (fs * 0.1).round() as usize,
            lufs_ring_pre: [0.0; 30], lufs_ring_post: [0.0; 30], lufs_rpos: 0, lufs_filled: 0,
            lufs_hist_cnt: [0; 751], lufs_hist_sum: [0.0; 751],
            lufs_m: -120.0, lufs_s: -120.0, lufs_i: -120.0, lufs_src_s: -120.0, auto_norm_db: 0.0,
            dc_x1: [0.0; 2], dc_y1: [0.0; 2],
            spec_bp: [Biquad64::default(); SPEC_BANDS], spec_env: [0.0; SPEC_BANDS],
            pre_bp: [Biquad64::default(); PRE_BANDS], pre_env: [0.0; PRE_BANDS],
            spec_fc: [0.0; SPEC_BANDS], spec_ca: [0.0; SPEC_BANDS], spec_cr: [0.0; SPEC_BANDS],
            dither_rng: 0x9E37_79B9, dither_hold: 0,
            reso: [Biquad64::default(); RESO_N], reso_cut: [0.0; RESO_N], reso_applied: [0.0; RESO_N], reso_max_cut: 0.0, kick: KickDuck::new(),
            fault_bypass: false, direct_active: false, xf: vec![0.0; 8192], leave_active: false, leave_k: 0, ir: None, ir_on: false, ir_mix: 1.0, ir_wet_gain: 1.0,
        };

        let q_bw = SQRT_2 * 0.5;
        eng.stem_lo[0].set(3, 220.0, 0.0, q_bw, fs);
        eng.stem_lo[1].set(3, 220.0, 0.0, q_bw, fs);
        eng.stem_lo[2].set(5, 4000.0, 0.0, q_bw, fs);
        eng.stem_hi[0].set(4, 220.0, 0.0, q_bw, fs);
        eng.stem_hi[1].set(4, 220.0, 0.0, q_bw, fs);
        eng.stem_mid_lp[0].set(3, 4000.0, 0.0, q_bw, fs);
        eng.stem_mid_lp[1].set(3, 4000.0, 0.0, q_bw, fs);
        eng.stem_high_hp[0].set(4, 4000.0, 0.0, q_bw, fs);
        eng.stem_high_hp[1].set(4, 4000.0, 0.0, q_bw, fs);
        eng.stem_direct_ap[0].set(5, 220.0, 0.0, q_bw, fs);
        eng.stem_direct_ap[1].set(5, 4000.0, 0.0, q_bw, fs);
        eng.deess_sc.set(6, 6800.0, 0.0, 1.8, fs);
        for idx in 0..SPEC_BANDS {
            let t = idx as f64 / (SPEC_BANDS - 1) as f64;
            let fc = 25.0 * (18000.0 / 25.0_f64).powf(t);
            eng.spec_bp[idx].set(6, fc, 0.0, 4.2, fs);
            if idx % 2 == 1 { eng.pre_bp[idx / 2].set(6, fc, 0.0, 4.2, fs); }
            // Envelope ballistics scale with the band: slow enough to smooth the rectified ripple of low bands
            // (2*fc), fast enough to stay lively at the top. attack ~ max(3 ms, 1/fc), release ~ max(90 ms, 4/fc).
            eng.spec_fc[idx] = fc;
            let t_att = (1.0 / fc).max(0.003);
            let t_rel = (4.0 / fc).max(0.090);
            eng.spec_ca[idx] = 1.0 - (-1.0 / (t_att * fs)).exp();
            eng.spec_cr[idx] = 1.0 - (-1.0 / (t_rel * fs)).exp();
        }
        eng.set_k_weighting();
        let def = HanacxDspParams::default();
        eng.update_params(&def);
        eng
    }

    fn set_k_weighting(&mut self) {
        let fs = self.fs;
        let k1 = (PI * 1681.974450955533 / fs).tan();
        let q1 = 0.7071752369554196;
        let vh = 10.0_f64.powf(3.999843853973347 / 20.0);
        let vb = vh.powf(0.4996667741545416);
        let a0_1 = 1.0 + k1 / q1 + k1 * k1;
        for f in [&mut self.k1_pre, &mut self.k1_post] {
            f.b0 = (vh + vb * k1 / q1 + k1 * k1) / a0_1;
            f.b1 = 2.0 * (k1 * k1 - vh) / a0_1;
            f.b2 = (vh - vb * k1 / q1 + k1 * k1) / a0_1;
            f.a1 = 2.0 * (k1 * k1 - 1.0) / a0_1;
            f.a2 = (1.0 - k1 / q1 + k1 * k1) / a0_1;
        }
        let k2 = (PI * 38.13547087602444 / fs).tan();
        let q2 = 0.5003270373238773;
        let a0_2 = 1.0 + k2 / q2 + k2 * k2;
        for f in [&mut self.k2_pre, &mut self.k2_post] {
            f.b0 = 1.0; f.b1 = -2.0; f.b2 = 1.0;
            f.a1 = 2.0 * (k2 * k2 - 1.0) / a0_2;
            f.a2 = (1.0 - k2 / q2 + k2 * k2) / a0_2;
        }
    }

    /// Stem band-split crossovers (LR4). Out-of-range / zero values fall back to 220 Hz / 4 kHz.
    fn set_stem_crossovers(&mut self, lo: f64, hi: f64) {
        let fs = self.fs;
        let lo = if lo.is_finite() && lo > 0.0 { lo.clamp(80.0, 600.0) } else { 220.0 };
        let hi = if hi.is_finite() && hi > 0.0 { hi.clamp(2000.0, 9000.0) } else { 4000.0 };
        let hi = hi.max(lo * 3.0);
        let q = SQRT_2 * 0.5;
        self.stem_lo[0].set(3, lo, 0.0, q, fs);
        self.stem_lo[1].set(3, lo, 0.0, q, fs);
        self.stem_lo[2].set(5, hi, 0.0, q, fs);
        self.stem_hi[0].set(4, lo, 0.0, q, fs);
        self.stem_hi[1].set(4, lo, 0.0, q, fs);
        self.stem_mid_lp[0].set(3, hi, 0.0, q, fs);
        self.stem_mid_lp[1].set(3, hi, 0.0, q, fs);
        self.stem_high_hp[0].set(4, hi, 0.0, q, fs);
        self.stem_high_hp[1].set(4, hi, 0.0, q, fs);
        self.stem_direct_ap[0].set(5, lo, 0.0, q, fs);
        self.stem_direct_ap[1].set(5, hi, 0.0, q, fs);
    }

    pub fn update_params(&mut self, p: &HanacxDspParams) {
        self.params = *p;
        let fs = self.fs;
        self.mud.set(0, 280.0, -(p.mud_cut_db.abs() as f64), 1.65, fs);
        let total_bass = p.bass_db as f64 + (p.bass_enhance_pct as f64 / 100.0) * 3.5;
        self.bass.set(1, p.bass_freq as f64, total_bass, SQRT_2 * 0.5, fs);
        self.mid.set(0, 1000.0, p.mid_db as f64, 1.1, fs);
        self.treble.set(2, 10000.0, p.treble_db as f64, SQRT_2 * 0.5, fs);
        self.clarity.set(0, 2800.0, p.clarity_db as f64, 1.25, fs);
        self.set_stem_crossovers(p.stem_lo_hz as f64, p.stem_hi_hz as f64);
        self.kick.configure(p, fs);

        let cnt = (p.peq_count as usize).min(MAX_PEQ_BANDS);
        for i in 0..cnt {
            let b = &p.peq_bands[i];
            if b.enabled != 0 { self.peq[i].set(b.filter_type, b.fc as f64, b.gain_db as f64, b.q as f64, fs); }
            else { self.peq[i].set(0, 1000.0, 0.0, 1.41, fs); }
        }

        if p.auto_preamp_on != 0 {
            // auto_preamp_on: 1 = safe (cut by the highest boost anywhere), 2 = balanced (cut by the boost weighted by where
            // music actually has energy, never less than 6 dB under the worst peak; the limiter catches the rare overshoot).
            let mut max_boost = 0.0_f64;
            let (mut sum_w, mut sum_p) = (0.0_f64, 0.0_f64);
            let (lmin, lmax) = (20.0_f64.log10(), 20000.0_f64.log10());
            for i in 0..=48 {
                let f = 10.0_f64.powf(lmin + (i as f64 / 48.0) * (lmax - lmin));
                let mut g = self.mud.mag_db(f, fs) + self.bass.mag_db(f, fs) + self.mid.mag_db(f, fs)
                    + self.treble.mag_db(f, fs) + self.clarity.mag_db(f, fs);
                for b in 0..cnt {
                    if p.peq_bands[b].enabled != 0 { g += self.peq[b].mag_db(f, fs); }
                }
                if g > max_boost { max_boost = g; }
                // music energy per log-frequency step: flat 40 Hz..4 kHz, falling 6 dB/oct outside
                let w = if f < 40.0 { (f / 40.0).powi(2) } else if f > 4000.0 { (4000.0 / f).powi(2) } else { 1.0 };
                sum_w += w;
                sum_p += w * 10.0_f64.powf(g / 10.0);
            }
            let cut = if p.auto_preamp_on == 2 {
                let rms = 10.0 * (sum_p / sum_w).log10();
                rms.max(max_boost - 6.0).max(0.0)
            } else { max_boost };
            self.auto_preamp_db = if cut > 0.05 { -cut.min(18.0) } else { 0.0 };
        } else {
            self.auto_preamp_db = 0.0;
        }

        for i in 0..4 {
            let db = &p.dyn_bands[i];
            self.deq_sc[i].set(6, db.fc as f64, 0.0, (db.q as f64).max(0.7), fs);
        }

        let x1 = (p.mb_x1_hz as f64).clamp(60.0, 600.0);
        let x2 = (p.mb_x2_hz as f64).clamp(1200.0, 10000.0);
        let q_bw = SQRT_2 * 0.5;
        self.mb_lo[0].set(3, x1, 0.0, q_bw, fs);
        self.mb_lo[1].set(3, x1, 0.0, q_bw, fs);
        self.mb_lo[2].set(5, x2, 0.0, q_bw, fs);
        self.mb_up[0].set(4, x1, 0.0, q_bw, fs);
        self.mb_up[1].set(4, x1, 0.0, q_bw, fs);
        self.mb_md[0].set(3, x2, 0.0, q_bw, fs);
        self.mb_md[1].set(3, x2, 0.0, q_bw, fs);
        self.mb_hi[0].set(4, x2, 0.0, q_bw, fs);
        self.mb_hi[1].set(4, x2, 0.0, q_bw, fs);

        let g_hz = (p.speaker_guard_hz as f64).clamp(8.0, 200.0);
        self.guard_hpf[0].set(4, g_hz, 0.0, q_bw, fs);
        self.guard_hpf[1].set(4, g_hz, 0.0, q_bw, fs);

        self.height_shelf.set(2, 6200.0, (p.height_pct as f64 * 0.025).clamp(0.0, 2.5), q_bw, fs);
        let cf_c = 10.0_f64.powf(-(p.crossfeed_level_db as f64) / 20.0);
        let cf_dir_db = 20.0 * (1.0 - cf_c).max(0.05).log10();
        self.cf_shelf.set(1, p.crossfeed_fc as f64, cf_dir_db, q_bw, fs);
        self.cf_lp.set(3, p.crossfeed_fc as f64, 0.0, q_bw, fs);
    }

    #[inline(always)]
    fn tp_oversample_max(&mut self, l: f32, r: f32) -> f32 {
        self.tp_idx = (self.tp_idx + 1) & 15;
        self.tp_hist_l[self.tp_idx] = l;
        self.tp_hist_r[self.tp_idx] = r;
        let mut mx = l.abs().max(r.abs());
        for q in 0..3 {
            let cf = &self.tp_coefs[q];
            let (mut sl, mut sr) = (0.0_f32, 0.0_f32);
            for k in 0..16 {
                let idx = (self.tp_idx + 1 + k) & 15;
                sl += cf[k] * self.tp_hist_l[idx];
                sr += cf[k] * self.tp_hist_r[idx];
            }
            mx = mx.max(sl.abs()).max(sr.abs());
        }
        mx
    }

    /// Bypass is a real pass-through: the whole chain is skipped (so DSD / 176.4 kHz+ playback costs almost nothing) and the
    /// samples reach the DAC untouched, apart from the monitor gain when it is not 0 dB. Switching in and out is cross-faded
    /// over one block against the full chain, so there is no click.
    pub fn process_block(&mut self, buf: &mut [f32], frames: usize, out_tel: &mut [f32; TELEMETRY_LEN]) {
        let want = self.params.bypass != 0 && !self.fault_bypass;
        let n2 = frames * 2;
        if want == self.direct_active {
            if want { self.process_direct(buf, frames, out_tel); } else { self.process_full(buf, frames, out_tel); }
            return;
        }
        let fits = n2 <= self.xf.len() && buf.len() >= n2;
        if fits { self.xf[..n2].copy_from_slice(&buf[..n2]); }
        if !want { self.leave_active = true; self.leave_k = 0; }
        self.process_full(buf, frames, out_tel);
        if fits {
            let mon = 10.0_f32.powf(self.params.monitor_gain_db / 20.0);
            let m = frames.max(1) as f32;
            for i in 0..frames {
                let t = (i as f32 + 0.5) / m;                       // 0 -> 1 across the block
                let (wet_w, dry_w) = if want { (1.0 - t, t) } else { (t, 1.0 - t) };
                for c in 0..2 {
                    let d = self.xf[i * 2 + c];
                    let d = if d.is_finite() { d * if want { mon } else { 1.0 } } else { 0.0 };
                    buf[i * 2 + c] = buf[i * 2 + c] * wet_w + d * dry_w;
                }
            }
        }
        self.direct_active = want;
        if want {
            // Old reverb tails must not come back when the chain is switched on again.
            for l in self.hall.lines.iter_mut() { l.iter_mut().for_each(|x| *x = 0.0); }
            self.hall.pre_l.iter_mut().for_each(|x| *x = 0.0);
            self.hall.pre_r.iter_mut().for_each(|x| *x = 0.0);
            self.hall.damp_lp = [0.0; 8];
            self.cf_dl.iter_mut().for_each(|x| *x = 0.0);
            self.cf_dr.iter_mut().for_each(|x| *x = 0.0);
            self.lim_gain = 1.0; self.lim_gs = 1.0;
        }
    }

    fn process_direct(&mut self, buf: &mut [f32], frames: usize, out_tel: &mut [f32; TELEMETRY_LEN]) {
        let p = self.params;
        let fs = self.fs;
        let mon_db = p.monitor_gain_db;
        let mon = if mon_db.abs() > 0.01 { 10.0_f32.powf(mon_db / 20.0) } else { 1.0 };
        let (mut sum_l, mut sum_r, mut sum_lr, mut pk) = (0.0_f64, 0.0_f64, 0.0_f64, 0.0_f32);
        let dc_r = 1.0 - (2.0 * PI * 7.0 / fs).min(0.05);
        let auto_norm_lin = if p.loud_auto_on != 0 { 10.0_f64.powf(self.auto_norm_db / 20.0) } else { 1.0 };
        let trim_lin = 10.0_f64.powf((p.manual_trim_db as f64) / 20.0) * auto_norm_lin;
        let ld0 = |v: f32| v as f64;
        for i in 0..frames {
            let (mut l, mut r) = (buf[i * 2], buf[i * 2 + 1]);
            if !l.is_finite() { l = 0.0; }
            if !r.is_finite() { r = 0.0; }
            if mon != 1.0 { l *= mon; r *= mon; }
            buf[i * 2] = l; buf[i * 2 + 1] = r;
            // Keep the input stage (DC blocker, all-pass) warm and the delay lines filled with exactly what the full chain
            // would see, so leaving bypass has no start-up transient. None of this reaches the output.
            let dcl = ld0(l) - self.dc_x1[0] + dc_r * self.dc_y1[0];
            self.dc_x1[0] = ld0(l); self.dc_y1[0] = dcl;
            let dcr = ld0(r) - self.dc_x1[1] + dc_r * self.dc_y1[1];
            self.dc_x1[1] = ld0(r); self.dc_y1[1] = dcr;
            let (a1l, a1r) = self.stem_direct_ap[0].process(dcl * trim_lin, dcr * trim_lin);
            let (a2l, a2r) = self.stem_direct_ap[1].process(a1l, a1r);
            let (wl, wr) = (a2l as f32, a2r as f32);
            let wi = self.la_pos;
            self.la_l[wi] = wl; self.la_r[wi] = wr;
            self.la_pk[wi] = wl.abs().max(wr.abs());
            self.byp_l[self.byp_pos] = wl; self.byp_r[self.byp_pos] = wr;
            self.la_pos = (wi + 1) % self.la_len;
            self.byp_pos = (self.byp_pos + 1) % self.la_len;
            let (ld, rd) = (l as f64, r as f64);
            sum_l += ld * ld; sum_r += rd * rd; sum_lr += ld * rd;
            pk = pk.max(l.abs()).max(r.abs());
            let (p1l, p1r) = self.k1_post.process(ld, rd);
            let (pl, pr) = self.k2_post.process(p1l, p1r);
            self.lufs_acc_post += pl * pl + pr * pr;
            self.lufs_acc_pre += pl * pl + pr * pr;
            self.lufs_cnt += 1;
            if self.lufs_cnt >= self.lufs_n100 { self.step_lufs_100ms(); }
        }
        let n = frames.max(1) as f64;
        let rms_db = (10.0 * ((sum_l + sum_r) / (2.0 * n) + 1e-12).log10()) as f32;
        let tp_db = (20.0 * pk.max(1e-6).log10()).max(-96.0);
        out_tel[0] = rms_db; out_tel[1] = rms_db;
        out_tel[2] = 0.0; out_tel[3] = 0.0; out_tel[4] = 0.0;
        out_tel[5] = self.lufs_m; out_tel[6] = self.lufs_s; out_tel[7] = self.lufs_i;
        out_tel[8] = (sum_lr / (sum_l * sum_r + 1e-24).sqrt()).clamp(-1.0, 1.0) as f32;
        out_tel[9] = (10.0 * (sum_l / n + 1e-12).log10()) as f32;
        out_tel[10] = (10.0 * (sum_r / n + 1e-12).log10()) as f32;
        out_tel[11] = 0.0; out_tel[12] = 0.0; out_tel[13] = 0.0;
        out_tel[14] = 0.0; out_tel[15] = 0.0;
        for i in 16..48 { out_tel[i] = 0.0; }
        for s in 0..SPEC_BANDS { self.spec_env[s] *= 0.9; }   // analyser is idle in pass-through: let the bars fall quietly
        for s in 0..SPEC_BANDS { out_tel[48 + s] = 0.0; }
        out_tel[112] = tp_db; out_tel[113] = (tp_db - rms_db).clamp(0.0, 30.0); out_tel[114] = self.lufs_src_s;
        for i in 115..=127 { out_tel[i] = 0.0; }
        for i in 160..192 { out_tel[i] = 0.0; }
    }

    fn process_full(&mut self, buf: &mut [f32], frames: usize, out_tel: &mut [f32; TELEMETRY_LEN]) {
        let p = self.params;
        let fs = self.fs;
        let bypassed = p.bypass != 0 || self.fault_bypass;
        // keep running while any cut is still ringing out so switching it off never clicks
        let kick_active = p.kick_on > 0.5 && !bypassed;
        let reso_active = p.reso_on > 0.5 || self.reso_applied.iter().any(|c| *c > 0.02);
        let dither_lsb: f32 = match p.dither_mode as u32 { 1 => 1.0 / 32768.0, 2 => 1.0 / 8388608.0, _ => 0.0 };

        // Impulse-response convolver (room / headphone / speaker correction) runs first, ahead of the nonlinear
        // stages, so the limiter still protects the final output. Inactive = bit-transparent, no latency.
        if let Some(c) = self.ir.as_mut() {
            let target = if self.ir_on && !bypassed { 1.0 } else { 0.0 };
            if target > 0.0 || c.gain > 1e-4 {
                if target > 0.0 && c.gain == 0.0 { c.reset(); }
                c.process(buf, frames, target, self.ir_mix, self.ir_wet_gain, 1.0 / 1024.0);
            } else {
                c.gain = 0.0;
            }
        }

        let any_solo = p.stems.iter().any(|s| s.solo != 0);
        let stem_active = any_solo || p.stems.iter().any(|s| s.mute != 0 || s.gain_db.abs() > 0.05)
            || self.stem_gs.iter().any(|g| (g - 1.0).abs() > 1e-3);   // keep the split path until a fade back to unity has finished
        let stem_coef = 1.0 - (-1.0 / (0.008 * fs)).exp();   // ~8 ms: no clicks on mute / solo / gain moves
        let stem_g: [f64; 4] = std::array::from_fn(|i| {
            let s = &p.stems[i];
            let audible = if any_solo { s.solo != 0 && s.mute == 0 } else { s.mute == 0 };
            if audible { 10.0_f64.powf(s.gain_db as f64 / 20.0) } else { 0.0 }
        });

        let loud_comp_db = if !bypassed && p.loudness_match_on != 0 {
            -((p.bass_db.max(0.0) * 0.35 + p.treble_db.max(0.0) * 0.25 + p.clarity_db.max(0.0) * 0.25).min(6.0) as f64)
        } else { 0.0 };
        let auto_norm_lin = if p.loud_auto_on != 0 { 10.0_f64.powf(self.auto_norm_db / 20.0) } else { 1.0 };
        let trim_lin = 10.0_f64.powf((p.manual_trim_db as f64) / 20.0) * auto_norm_lin;
        let pre_lin = if bypassed { 1.0 } else { 10.0_f64.powf((self.auto_preamp_db + loud_comp_db) / 20.0) };
        let mon_lin = 10.0_f64.powf(p.monitor_gain_db as f64 / 20.0);

        let peq_cnt = (p.peq_count as usize).min(MAX_PEQ_BANDS);
        let w = (p.width_pct as f64) / 100.0;
        let wn = if w > 1.0 { 1.0 / w.sqrt() } else { 1.0 };
        let depth_att = 10.0_f64.powf((-1.2 * (p.depth_pct as f64 / 100.0).clamp(0.0, 1.0)) / 20.0);
        let stage_samps = (((p.stage_pct as f64 / 100.0).clamp(0.0, 1.0) * 0.006) * fs).round() as usize;

        let ex_g = (p.exciter_pct as f64 / 100.0) * 0.55;
        let ex_a = 1.0 - (-2.0 * PI * (p.exciter_freq as f64) / fs).exp();
        let ex_a2 = 1.0 - (-2.0 * PI * (p.exciter_freq as f64 * 150.0 / 110.0) / fs).exp();
        let ex_bs = (p.exciter_warmth_pct as f64 / 100.0) * 0.15;
        let ex_tb = (ex_bs * 5.0).tanh();

        let vb_g = (p.vbass_pct as f64 / 100.0) * 1.6;
        let vb_a = 1.0 - (-2.0 * PI * (p.vbass_freq as f64) / fs).exp();
        let vb_h = 1.0 - (-2.0 * PI * (p.vbass_freq as f64 * 1.3) / fs).exp();
        let vb_l = 1.0 - (-2.0 * PI * 450.0 / fs).exp();
        let vb_ea = 1.0 - (-1.0 / (fs * 0.003)).exp();
        let vb_er = 1.0 - (-1.0 / (fs * 0.080)).exp();
        let vb_bi = (p.vbass_warmth_pct as f64 / 100.0) * 0.9;
        let vb_bt = vb_bi.tanh();

        // Sub Focus: the band below sub_focus_hz is soft-saturated (tanh = dense, tight, adds harmonics the ear reads as weight)
        // and added back; only that band changes, so vocal level is untouched. Max about +6 dB of sub weight.
        let sf_amt = (p.sub_focus_pct as f64 / 100.0).clamp(0.0, 1.0);
        let sf_a = 1.0 - (-2.0 * PI * (p.sub_focus_hz as f64).clamp(30.0, 140.0) / fs).exp();
        let sf_g = sf_amt * 1.0;
        let sf_drive = 1.6 + 1.4 * sf_amt;

        // ---- Plugin rack: Vocal Ensemble, Tape, Mid/Side
        let ens_mix = (p.ens_mix_pct as f64 / 100.0).clamp(0.0, 1.0);
        let ens_n = (p.ens_voices.round() as usize).clamp(2, 8);
        let ens_len = self.ens_buf.len();
        const ENS_FRAC: [f64; 8] = [0.15, 0.55, 0.9, 0.35, 0.7, 0.25, 0.8, 0.45];
        const ENS_RATE: [f64; 8] = [0.23, 0.31, 0.19, 0.37, 0.27, 0.43, 0.21, 0.33];
        const ENS_PAN: [f64; 8] = [-0.8, 0.6, -0.3, 0.9, -0.6, 0.3, -0.95, 0.15];
        let ens_wid = (p.ens_width_pct as f64 / 100.0).clamp(0.0, 1.0);
        let ens_t = (p.ens_time_ms as f64).clamp(0.0, 40.0);
        let ens_c = (p.ens_pitch_cents as f64).clamp(0.0, 40.0);
        let ens_hp_a = 1.0 - (-2.0 * PI * 200.0 / fs).exp();
        let ens_lp_a = 1.0 - (-2.0 * PI * 5000.0 / fs).exp();
        let ens_scale = ens_mix * 1.1 / (ens_n as f64).sqrt();
        // per-voice character: every singer gets their own brightness and level so the choir is not one voice copied N times
        const ENS_TONE: [f64; 8] = [0.9, 0.35, 0.7, 0.15, 0.55, 1.0, 0.25, 0.8];
        const ENS_LVL: [f64; 8] = [0.0, 0.6, 0.25, 1.0, 0.4, 0.8, 0.15, 0.5];
        const ENS_RATE2: [f64; 8] = [0.71, 0.53, 0.89, 0.61, 0.97, 0.47, 0.83, 0.67];
        let ens_tb = (p.ens_timbre_pct as f64 / 100.0).clamp(0.0, 1.0);
        let mut ens_va = [1.0f64; 8];
        let mut ens_vg = [1.0f64; 8];
        for v in 0..8 {
            let fc = 8500.0 - ens_tb * ENS_TONE[v] * 5200.0;
            ens_va[v] = 1.0 - (-2.0 * PI * fc / fs).exp();
            ens_vg[v] = 1.0 - ens_tb * ENS_LVL[v] * 0.45;
        }
        let tp_warm = (p.tape_warm_pct as f64 / 100.0).clamp(0.0, 1.0) * 0.45;
        let tp_dc_a = 1.0 - (-2.0 * PI * 12.0 / fs).exp();
        let ms_enh = (p.ms_enhance_pct as f64 / 100.0).clamp(0.0, 1.0) * 0.6;
        let ms_hp_a = 1.0 - (-2.0 * PI * 320.0 / fs).exp();
        let tp_mix = (p.tape_mix_pct as f64 / 100.0).clamp(0.0, 1.0);
        let tp_dr = 1.0 + (p.tape_drive_pct as f64 / 100.0).clamp(0.0, 1.0) * 5.0;
        let tp_bump = 10.0_f64.powf((p.tape_bump_db as f64).clamp(0.0, 6.0) / 20.0) - 1.0;
        let tp_lo_a = 1.0 - (-2.0 * PI * 75.0 / fs).exp();
        let tp_tone_a = 1.0 - (-2.0 * PI * (p.tape_tone_hz as f64).clamp(2000.0, 20000.0) / fs).exp();
        let ms_g = (p.ms_width_pct as f64 / 100.0).clamp(0.0, 2.0);
        let ms_mono = p.ms_mono_hz as f64 >= 20.0;
        let ms_a = 1.0 - (-2.0 * PI * (p.ms_mono_hz as f64).clamp(20.0, 400.0) / fs).exp();
        // master switch for the whole rack
        let rack_on = p.rack_on > 0.5;
        let sf_g = if rack_on { sf_g } else { 0.0 };
        let ens_mix = if rack_on { ens_mix } else { 0.0 };
        let ens_scale = if rack_on { ens_scale } else { 0.0 };
        let tp_mix = if rack_on { tp_mix } else { 0.0 };
        let ms_g = if rack_on { ms_g } else { 1.0 };
        let ms_mono = ms_mono && rack_on;
        let ms_enh = if rack_on { ms_enh } else { 0.0 };
        let vx_amt = if rack_on { (p.vox_exc_pct as f64 / 100.0).clamp(0.0, 1.0) * 0.5 } else { 0.0 };
        let vx_hp_a = 1.0 - (-2.0 * PI * 2500.0 / fs).exp();
        let vx_lp_a = 1.0 - (-2.0 * PI * 7000.0 / fs).exp();
        // Dynamic Loudness: equal-loudness compensation for quiet listening (reference 85 phon = no change)
        let ld_a = if rack_on { (p.loud_pct as f64 / 100.0).clamp(0.0, 1.0) } else { 0.0 };
        let ld_def = (85.0 - (p.loud_phon as f64).clamp(40.0, 85.0)).max(0.0);
        let ld_gb = 10.0_f64.powf((ld_def * 0.22 * ld_a).min(10.0) / 20.0) - 1.0;
        let ld_gt = 10.0_f64.powf((ld_def * 0.09 * ld_a).min(4.0) / 20.0) - 1.0;
        let ld_lp_a = 1.0 - (-2.0 * PI * 110.0 / fs).exp();
        let ld_hp_a = 1.0 - (-2.0 * PI * 7000.0 / fs).exp();
        let rk_any = sf_g > 0.0 || ens_mix > 0.001 || tp_mix > 0.001 || (ms_g - 1.0).abs() > 0.001 || ms_mono || ms_enh > 0.001 || vx_amt > 0.0 || (ld_a > 0.0 && ld_def > 0.0);
        let rk_lm = rk_any && p.rack_level > 0.5;
        let rk_sm = 1.0 - (-1.0 / (0.4 * fs)).exp();
        let rk_gs = 1.0 - (-1.0 / (0.15 * fs)).exp();

        let air_g = (p.air_pct as f64 / 100.0) * 1.8;
        let air_a = 1.0 - (-2.0 * PI * 5000.0 / fs).exp();

        let glue_on = p.glue_pct > 0.5;
        let glue_th = -8.0 - (p.glue_pct as f64) * 0.16;
        let glue_rat = 1.0 + (p.glue_pct as f64 / 100.0) * 2.5;
        let glue_ea = 1.0 - (-1.0 / (fs * (p.glue_attack_ms as f64).max(1.0) / 1000.0)).exp();
        let glue_er = 1.0 - (-1.0 / (fs * (p.glue_release_ms as f64).max(20.0) / 1000.0)).exp();
        let glue_sa = 1.0 - (-2.0 * PI * (p.glue_sc_hz as f64) / fs).exp();
        let glue_mix = p.glue_mix_pct as f64 / 100.0;
        let glue_mk = 10.0_f64.powf(p.glue_makeup_db as f64 / 20.0);

        let mb_active = p.mb_pct > 0.5 || p.mb_low_db.abs() > 0.05 || p.mb_mid_db.abs() > 0.05 || p.mb_high_db.abs() > 0.05;
        let mb_rat = 1.0 + (p.mb_pct as f64) * 0.03;
        let mb_trims = [
            10.0_f64.powf(p.mb_low_db as f64 / 20.0),
            10.0_f64.powf(p.mb_mid_db as f64 / 20.0),
            10.0_f64.powf(p.mb_high_db as f64 / 20.0),
        ];

        let ceil = 10.0_f32.powf(p.limiter_ceil_db / 20.0);
        let cd = if p.true_peak_on != 0 { ceil * 0.9772 } else { ceil };
        let att_c = 1.0 - (-1.0 / (self.la_len as f32 * if p.true_peak_on != 0 { 0.18 } else { 0.33 })).exp();
        let rel_ms = (p.adv_release_ms as f32).clamp(20.0, 400.0);
        let rel_c = 1.0 - (-1.0 / (fs as f32 * rel_ms / 1000.0)).exp();
        let rel_f = 1.0 - (-1.0 / (fs as f32 * (rel_ms * 0.3) / 1000.0)).exp();
        let rel_s = 1.0 - (-1.0 / (fs as f32 * (rel_ms * 2.5) / 1000.0)).exp();
        let gsa = 1.0 - (-1.0 / (fs as f32 * 0.4)).exp();

        let cf_c = 10.0_f64.powf(-(p.crossfeed_level_db as f64) / 20.0);
        let cf_samps = ((p.crossfeed_delay_us as f64 * 1e-6) * fs).round() as usize;

        let (mut sum_pre, mut sum_post, mut sum_l, mut sum_r, mut sum_lr) = (0.0_f64, 0.0_f64, 0.0_f64, 0.0_f64, 0.0_f64);
        let mut min_lim_g = 1.0_f32;
        let mut max_post_tp = 0.0_f32;
        let (mut sp_b, mut sp_m, mut sp_h) = (0.0_f64, 0.0_f64, 0.0_f64);
        let scope_step = (frames / 16).max(1);
        let mut scope_l = [0.0_f32; 16];
        let mut scope_r = [0.0_f32; 16];
        let mut scope_wr = 0usize;

        let dc_r = 1.0 - (2.0 * PI * 7.0 / fs).min(0.05);
        for i in 0..frames {
            let raw_in_l = if buf[i * 2].is_finite() { buf[i * 2] as f64 } else { 0.0 };
            let raw_in_r = if buf[i * 2 + 1].is_finite() { buf[i * 2 + 1] as f64 } else { 0.0 };
            let dc_l = raw_in_l - self.dc_x1[0] + dc_r * self.dc_y1[0];
            self.dc_x1[0] = raw_in_l;
            self.dc_y1[0] = dc_l;
            let dc_r_out = raw_in_r - self.dc_x1[1] + dc_r * self.dc_y1[1];
            self.dc_x1[1] = raw_in_r;
            self.dc_y1[1] = dc_r_out;

            let mut in_l = dc_l * trim_lin;
            let mut in_r = dc_r_out * trim_lin;

            if stem_active {
                let (mut bl, mut br) = self.stem_lo[0].process(in_l, in_r);
                (bl, br) = self.stem_lo[1].process(bl, br);
                (bl, br) = self.stem_lo[2].process(bl, br);
                let (mut ul, mut ur) = self.stem_hi[0].process(in_l, in_r);
                (ul, ur) = self.stem_hi[1].process(ul, ur);
                let (mut ml, mut mr) = self.stem_mid_lp[0].process(ul, ur);
                (ml, mr) = self.stem_mid_lp[1].process(ml, mr);
                let (mut hl, mut hr) = self.stem_high_hp[0].process(ul, ur);
                (hl, hr) = self.stem_high_hp[1].process(hl, hr);
                let mid_c = 0.5 * (ml + mr);
                let side_s = 0.5 * (ml - mr);
                for k in 0..4 { self.stem_gs[k] += (stem_g[k] - self.stem_gs[k]) * stem_coef; }
                let g = self.stem_gs;
                in_l = bl * g[2] + mid_c * g[0] + side_s * g[3] + hl * g[1];
                in_r = br * g[2] + mid_c * g[0] - side_s * g[3] + hr * g[1];
            } else {
                let (dl, dr) = self.stem_direct_ap[0].process(in_l, in_r);
                let (dl, dr) = self.stem_direct_ap[1].process(dl, dr);
                in_l = dl; in_r = dr;
            }
            sum_pre += in_l * in_l + in_r * in_r;
            {
                let mono_in = 0.5 * (in_l + in_r);
                for s in 0..PRE_BANDS {
                    let bp = self.pre_bp[s].process_mono(mono_in).abs();
                    let c = if bp > self.pre_env[s] { self.spec_ca[2 * s + 1] } else { self.spec_cr[2 * s + 1] };
                    self.pre_env[s] += (bp - self.pre_env[s]) * c;
                }
            }

            let (k1l, k1r) = self.k1_pre.process(in_l, in_r);
            let (kl, kr) = self.k2_pre.process(k1l, k1r);
            self.lufs_acc_pre += kl * kl + kr * kr;

            let b_out_l = self.byp_l[self.byp_pos];
            let b_out_r = self.byp_r[self.byp_pos];
            self.byp_l[self.byp_pos] = in_l as f32;
            self.byp_r[self.byp_pos] = in_r as f32;
            self.byp_pos = (self.byp_pos + 1) % self.la_len;

            let mut l = in_l * pre_lin;
            let mut r = in_r * pre_lin;
            (l, r) = self.mud.process(l, r);
            (l, r) = self.bass.process(l, r);
            (l, r) = self.mid.process(l, r);
            (l, r) = self.treble.process(l, r);
            for b in 0..peq_cnt { (l, r) = self.peq[b].process(l, r); }
            if reso_active {
                if i % 64 == 0 { self.update_resonance(&p, fs); }
                for b in 0..RESO_N { if self.reso_applied[b] > 0.02 || self.reso_cut[b] > 0.02 { (l, r) = self.reso[b].process(l, r); } }
            }
            (l, r) = self.clarity.process(l, r);

            if p.deesser_on != 0 {
                let sib = self.deess_sc.process_mono(0.5 * (l + r)).abs();
                self.deess_env += (sib - self.deess_env) * if sib > self.deess_env { 0.015 } else { 0.002 };
                let thr = 10.0_f64.powf(p.deesser_thresh_db as f64 / 20.0);
                let tgt = if self.deess_env > thr {
                    ((self.deess_env / thr).log10() * 20.0 * 0.6).min(p.deesser_depth_db as f64)
                } else { 0.0 };
                self.deess_gr += (tgt - self.deess_gr) * 0.01;
                if (i & 15) == 0 { self.deess_eq.set(0, 6500.0, -self.deess_gr, 2.4, fs); }
                (l, r) = self.deess_eq.process(l, r);
            }

            let mid_s = 0.5 * (l + r);
            let side_s = 0.5 * (l - r) * w;
            l = (mid_s + side_s) * wn;
            r = (mid_s - side_s) * wn;
            (l, r) = self.height_shelf.process(l, r);

            let hn = self.haas_l.len();
            let htap = (self.haas_pos + hn - stage_samps.min(hn - 1)) % hn;
            let (hl_out, hr_out) = (self.haas_l[htap], self.haas_r[htap]);
            self.haas_l[self.haas_pos] = l;
            self.haas_r[self.haas_pos] = r;
            self.haas_pos = (self.haas_pos + 1) % hn;
            l = hl_out * depth_att;
            r = hr_out * depth_att;

            (l, r) = self.hall.process(l, r, &p, fs);

            if p.crossfeed_on != 0 {
                let (dl, dr) = self.cf_shelf.process(l, r);
                let (cl, cr) = self.cf_lp.process(l, r);
                let cfn = self.cf_dl.len();
                let ctap = (self.cf_pos + cfn - cf_samps.min(cfn - 1)) % cfn;
                let (c_from_r, c_from_l) = (self.cf_dr[ctap] * cf_c, self.cf_dl[ctap] * cf_c);
                self.cf_dl[self.cf_pos] = cl;
                self.cf_dr[self.cf_pos] = cr;
                self.cf_pos = (self.cf_pos + 1) % cfn;
                l = dl + c_from_r;
                r = dr + c_from_l;
            }

            if mb_active {
                let (mut l0, mut r0) = self.mb_lo[0].process(l, r);
                (l0, r0) = self.mb_lo[1].process(l0, r0);
                (l0, r0) = self.mb_lo[2].process(l0, r0);
                let (mut ul, mut ur) = self.mb_up[0].process(l, r);
                (ul, ur) = self.mb_up[1].process(ul, ur);
                let (mut l1, mut r1) = self.mb_md[0].process(ul, ur);
                (l1, r1) = self.mb_md[1].process(l1, r1);
                let (mut l2, mut r2) = self.mb_hi[0].process(ul, ur);
                (l2, r2) = self.mb_hi[1].process(l2, r2);

                let bands_lr = [(l0, r0), (l1, r1), (l2, r2)];
                let bases = [-15.0, -17.0, -21.0];
                let mut g = [1.0; 3];
                for k in 0..3 {
                    let lv = bands_lr[k].0.abs().max(bands_lr[k].1.abs());
                    let c = if lv > self.mb_env[k] { 0.002 } else { 0.0002 };
                    self.mb_env[k] += (lv - self.mb_env[k]) * c;
                    let over = 20.0 * (self.mb_env[k] + 1e-9).log10() - (bases[k] - p.mb_pct as f64 * 0.1 + p.mb_thresh_shift as f64);
                    let gr = if over < -3.0 { 0.0 } else if over > 3.0 { over } else { (over + 3.0).powi(2) / 12.0 } * (1.0 - 1.0 / mb_rat);
                    self.mb_gr[k] = gr;
                    g[k] = 10.0_f64.powf(-gr / 20.0) * mb_trims[k];
                }
                l = l0 * g[0] + l1 * g[1] + l2 * g[2];
                r = r0 * g[0] + r1 * g[1] + r2 * g[2];
            }

            if p.deq_master_on != 0 {
                let mono = 0.5 * (l + r);
                self.deq_lt += (mono * mono - self.deq_lt) * 0.00001;
                let rel_off = if p.deq_rel_on != 0 { (10.0 * (self.deq_lt + 1e-12).log10() + 20.0).clamp(-15.0, 15.0) } else { 0.0 };
                for b in 0..4 {
                    let db = &p.dyn_bands[b];
                    if db.enabled == 0 { continue; }
                    let det = self.deq_sc[b].process_mono(mono).abs();
                    self.deq_env[b] += (det - self.deq_env[b]) * if det > self.deq_env[b] { 0.005 } else { 0.0003 };
                    let lvl = 20.0 * (self.deq_env[b] + 1e-9).log10();
                    let th = db.thresh_db as f64 + rel_off;
                    let over = if db.mode_below != 0 { th - lvl } else { lvl - th };
                    let tgt = db.range_db as f64 * (over / 12.0).clamp(0.0, 1.0);
                    self.deq_dg[b] += (tgt - self.deq_dg[b]) * 0.002;
                    if (i & 15) == 0 { self.deq_eq[b].set(0, db.fc as f64, self.deq_dg[b], db.q as f64, fs); }
                    (l, r) = self.deq_eq[b].process(l, r);
                }
            }

            if p.speaker_guard_hz > 12.0 {
                (l, r) = self.guard_hpf[0].process(l, r);
                (l, r) = self.guard_hpf[1].process(l, r);
            }

            if ex_g > 0.0 {
                for ch in 0..2 {
                    let v = if ch == 0 { l } else { r };
                    let o = ch * 2;
                    self.ex_lp[o] += ex_a * (v - self.ex_lp[o]);
                    self.ex_lp[o + 1] += ex_a * (self.ex_lp[o] - self.ex_lp[o + 1]);
                    let h = (((self.ex_lp[o + 1] + ex_bs) * 5.0).tanh() - ex_tb) * 0.5;
                    self.ex_hp[ch] += ex_a2 * (h - self.ex_hp[ch]);
                    if ch == 0 { l += (h - self.ex_hp[0]) * ex_g; } else { r += (h - self.ex_hp[1]) * ex_g; }
                }
            }
            if vb_g > 0.0 {
                for ch in 0..2 {
                    let v = if ch == 0 { l } else { r };
                    let o = ch * 2;
                    self.vb_lp[o] += vb_a * (v - self.vb_lp[o]);
                    self.vb_lp[o + 1] += vb_a * (self.vb_lp[o] - self.vb_lp[o + 1]);
                    let sb = self.vb_lp[o + 1];
                    let ab = sb.abs();
                    self.vb_env[ch] += (ab - self.vb_env[ch]) * if ab > self.vb_env[ch] { vb_ea } else { vb_er };
                    let e = self.vb_env[ch];
                    let y = ((3.0 * sb / (e + 0.002) + vb_bi).tanh() - vb_bt) * e;
                    self.vb_hp[o] += vb_h * (y - self.vb_hp[o]);
                    let h1 = y - self.vb_hp[o];
                    self.vb_hp[o + 1] += vb_h * (h1 - self.vb_hp[o + 1]);
                    let h2 = h1 - self.vb_hp[o + 1];
                    self.vb_out_lp[o] += vb_l * (h2 - self.vb_out_lp[o]);
                    self.vb_out_lp[o + 1] += vb_l * (self.vb_out_lp[o] - self.vb_out_lp[o + 1]);
                    if ch == 0 { l += self.vb_out_lp[1] * vb_g; } else { r += self.vb_out_lp[3] * vb_g; }
                }
            }
            let rk_ein = if rk_lm { l * l + r * r } else { 0.0 };
            if sf_g > 0.0 {
                for ch in 0..2 {
                    let v = if ch == 0 { l } else { r };
                    let o = ch * 2;
                    self.sf_lp[o] += sf_a * (v - self.sf_lp[o]);
                    self.sf_lp[o + 1] += sf_a * (self.sf_lp[o] - self.sf_lp[o + 1]);
                    let low = self.sf_lp[o + 1];
                    let dense = (low * sf_drive).tanh() / sf_drive;
                    if ch == 0 { l += dense * sf_g; } else { r += dense * sf_g; }
                }
            }
            if ens_mix > 0.001 {
                // vocal-band mono feed (200 Hz - 5 kHz keeps bass and cymbals out of the choir)
                let mid = 0.5 * (l + r);
                self.ens_in[0] += ens_lp_a * (mid - self.ens_in[0]);
                self.ens_in[1] += ens_hp_a * (self.ens_in[0] - self.ens_in[1]);
                let vox = self.ens_in[0] - self.ens_in[1];
                self.ens_buf[self.ens_pos] = vox;
                let (mut el, mut er) = (0.0, 0.0);
                for v in 0..ens_n {
                    let f = ENS_RATE[v];
                    // delay wobble amplitude from the requested pitch drift: ratio dev = c/1200*ln2 = D * 2*pi*f
                    let dev = ens_c / 1200.0 * std::f64::consts::LN_2;
                    let depth = (dev / (2.0 * PI * f)).min(0.012);
                    self.ens_ph[v] += 2.0 * PI * f / fs;
                    if self.ens_ph[v] > 2.0 * PI { self.ens_ph[v] -= 2.0 * PI; }
                    self.ens_ph2[v] += 2.0 * PI * ENS_RATE2[v] / fs;
                    if self.ens_ph2[v] > 2.0 * PI { self.ens_ph2[v] -= 2.0 * PI; }
                    // two unrelated slow sines ~ a random walk: no audible fixed-rate chorus wobble
                    let wob = 0.62 * self.ens_ph[v].sin() + 0.38 * self.ens_ph2[v].sin();
                    let dly = (0.013 + ens_t * 0.001 * ENS_FRAC[v] + depth * (1.0 + wob)) * fs;
                    let rp = self.ens_pos as f64 - dly;
                    let rp = if rp < 0.0 { rp + ens_len as f64 } else { rp };
                    let i0 = rp.floor() as usize % ens_len;
                    let i1 = (i0 + 1) % ens_len;
                    let fr = rp - rp.floor();
                    let s0 = self.ens_buf[i0] * (1.0 - fr) + self.ens_buf[i1] * fr;
                    self.ens_vlp[v] += ens_va[v] * (s0 - self.ens_vlp[v]);
                    let s = self.ens_vlp[v] * ens_vg[v];
                    let ang = (ENS_PAN[v] * ens_wid + 1.0) * PI / 4.0;
                    el += s * ang.cos(); er += s * ang.sin();
                }
                self.ens_pos = (self.ens_pos + 1) % ens_len;
                l += el * ens_scale; r += er * ens_scale;
            }
            if tp_mix > 0.001 {
                for ch in 0..2 {
                    let x = if ch == 0 { l } else { r };
                    self.tp_lo[ch] += tp_lo_a * (x - self.tp_lo[ch]);
                    // a small bias makes the curve asymmetric: even harmonics (tube/tape warmth) instead of only odd (fuzz)
                    let sat0 = ((x * tp_dr + tp_warm).tanh() - tp_warm.tanh()) / tp_dr;
                    self.tp_dc[ch] += tp_dc_a * (sat0 - self.tp_dc[ch]);
                    let sat = sat0 - self.tp_dc[ch];
                    let wet = sat + self.tp_lo[ch] * tp_bump;
                    self.tp_tone[ch] += tp_tone_a * (wet - self.tp_tone[ch]);
                    let y = x + (self.tp_tone[ch] - x) * tp_mix;
                    if ch == 0 { l = y; } else { r = y; }
                }
            }
            if (ms_g - 1.0).abs() > 0.001 || ms_mono || ms_enh > 0.001 {
                let m = 0.5 * (l + r);
                let mut s = 0.5 * (l - r);
                if ms_enh > 0.001 {
                    // Enhance: a phase-scrambled copy of the mids above 320 Hz is injected as pure Side. It widens mono / narrow
                    // recordings (where scaling Side does nothing) and cancels exactly in a mono fold-down.
                    self.ms_hp += ms_hp_a * (m - self.ms_hp);
                    let mut y = m - self.ms_hp;
                    const AP: [f64; 3] = [0.62, -0.38, 0.81];
                    for k in 0..3 {
                        let o = -AP[k] * y + self.ms_apx[k] + AP[k] * self.ms_apy[k];
                        self.ms_apx[k] = y; self.ms_apy[k] = o; y = o;
                    }
                    s += y * ms_enh;
                }
                if ms_mono { self.ms_lp += ms_a * (s - self.ms_lp); s -= self.ms_lp; }   // bass side signal removed: sub stays mono
                s *= ms_g;
                l = m + s; r = m - s;
            }
            if vx_amt > 0.0 {
                let m = 0.5 * (l + r);
                self.vx[0] += vx_hp_a * (m - self.vx[0]);
                let b0 = m - self.vx[0];
                self.vx[1] += vx_lp_a * (b0 - self.vx[1]);
                let b = self.vx[1];
                let gen = (b * 3.0 + 0.3).tanh() - 0.3_f64.tanh() - b * 2.75;
                l += gen * vx_amt; r += gen * vx_amt;
            }
            if ld_a > 0.0 && ld_def > 0.0 {
                for ch in 0..2 {
                    let mut x = if ch == 0 { l } else { r };
                    self.ld_lp[ch] += ld_lp_a * (x - self.ld_lp[ch]);
                    x += ld_gb * self.ld_lp[ch];
                    self.ld_hl[ch] += ld_hp_a * (x - self.ld_hl[ch]);
                    x += ld_gt * (x - self.ld_hl[ch]);
                    if ch == 0 { l = x; } else { r = x; }
                }
            }
            if rk_lm {
                // Level match: the rack never changes the loudness, so A/B shows quality, not volume
                self.rk_ei += rk_sm * (rk_ein - self.rk_ei);
                self.rk_eo += rk_sm * (l * l + r * r - self.rk_eo);
                let tg = ((self.rk_ei + 1e-12) / (self.rk_eo + 1e-12)).sqrt().clamp(0.5, 1.6);
                self.rk_g += rk_gs * (tg - self.rk_g);
                l *= self.rk_g; r *= self.rk_g;
            } else if self.rk_g != 1.0 {
                self.rk_g += rk_gs * (1.0 - self.rk_g);
                if (self.rk_g - 1.0).abs() < 1e-6 { self.rk_g = 1.0; }
                l *= self.rk_g; r *= self.rk_g;
            }
            if air_g > 0.0 {
                for ch in 0..2 {
                    let v = if ch == 0 { l } else { r };
                    self.air_hp[ch] += air_a * (v - self.air_hp[ch]);
                    let hv = v - self.air_hp[ch];
                    let u = hv * 4.0;
                    let u1 = self.air_u[ch];
                    let fu = ln_cosh_safe(u);
                    let d = u - u1;
                    let y = if d.abs() < 1e-5 { ((u + u1) * 0.5).tanh() } else { (fu - self.air_f[ch]) / d };
                    self.air_u[ch] = u;
                    self.air_f[ch] = fu;
                    let add = (y * 0.25 - (hv + u1 * 0.25) * 0.5) * air_g;
                    if ch == 0 { l += add; } else { r += add; }
                }
            }
            if kick_active {
                (l, r) = self.kick.process(l, r);
            }
            if glue_on {
                self.glue_sc_hp[0] += glue_sa * (l - self.glue_sc_hp[0]);
                self.glue_sc_hp[1] += glue_sa * (r - self.glue_sc_hp[1]);
                let lv = (l - self.glue_sc_hp[0]).abs().max((r - self.glue_sc_hp[1]).abs());
                self.glue_env += (lv - self.glue_env) * if lv > self.glue_env { glue_ea } else { glue_er };
                let ov = 20.0 * (self.glue_env + 1e-9).log10() - glue_th;
                let gr = if ov < -3.0 { 0.0 } else if ov > 3.0 { ov } else { (ov + 3.0).powi(2) / 12.0 } * (1.0 - 1.0 / glue_rat);
                self.glue_gr = gr;
                // makeup follows the mix: at 0% mix the glue stage must be transparent, not a plain +dB boost into the limiter
                let gd = (1.0 + (10.0_f64.powf(-gr / 20.0) - 1.0) * glue_mix) * (1.0 + (glue_mk - 1.0) * glue_mix);
                l *= gd; r *= gd;
            }

            let (mut v0, mut v1) = (l as f32, r as f32);
            if p.limiter_on != 0 && p.lim_clip_pct > 0.5 {
                let th = ceil * (1.0 - 0.5 * (p.lim_clip_pct / 100.0));
                let rg = ceil - th;
                if v0.abs() > th { v0 = v0.signum() * (th + rg * ((v0.abs() - th) / rg).tanh()); }
                if v1.abs() > th { v1 = v1.signum() * (th + rg * ((v1.abs() - th) / rg).tanh()); }
            }

            let wi = self.la_pos;
            let (dl, dr) = (self.la_l[wi], self.la_r[wi]);
            self.la_l[wi] = v0;
            self.la_r[wi] = v1;
            self.la_pk[wi] = if p.true_peak_on != 0 { self.tp_oversample_max(v0, v1) } else { v0.abs().max(v1.abs()) };
            self.la_pos = (wi + 1) % self.la_len;

            let mut win_max = 0.0_f32;
            for &pk in &self.la_pk { if pk > win_max { win_max = pk; } }
            let tg = if p.limiter_on != 0 && win_max > cd { cd / win_max } else { 1.0 };
            let rce = if p.lim_adaptive != 0 {
                self.lim_gs += (self.lim_gain - self.lim_gs) * gsa;
                let dep = ((1.0 - self.lim_gs) / 0.25).clamp(0.0, 1.0);
                rel_f + (rel_s - rel_f) * dep
            } else { rel_c };
            self.lim_gain += (tg - self.lim_gain) * if tg < self.lim_gain { att_c } else { rce };
            if self.lim_gain < min_lim_g { min_lim_g = self.lim_gain; }

            let dsp_l = (dl * self.lim_gain).clamp(-ceil, ceil) as f64;
            let dsp_r = (dr * self.lim_gain).clamp(-ceil, ceil) as f64;
            // After leaving pass-through the limiter look-ahead still holds the raw signal for `la_len` samples; the processed
            // signal only reaches the output after that, so blend from the raw (delayed) signal to it instead of jumping.
            let (mix_l, mix_r) = if bypassed { (b_out_l as f64, b_out_r as f64) }
            else if self.leave_active {
                let w = ((self.leave_k as f64 - self.la_len as f64 - fs * 0.012) / (fs * 0.02)).clamp(0.0, 1.0);   // start once the chain's filters have settled
                self.leave_k += 1;
                if w >= 1.0 { self.leave_active = false; }
                (b_out_l as f64 * (1.0 - w) + dsp_l * w, b_out_r as f64 * (1.0 - w) + dsp_r * w)
            } else { (dsp_l, dsp_r) };
            let final_l = mix_l * mon_lin;
            let final_r = mix_r * mon_lin;

            let mut out_l = final_l as f32;
            let mut out_r = final_r as f32;
            if dither_lsb > 0.0 && !bypassed {
                // TPDF dither (two uniform draws) decorrelates the quantiser of whatever 16/24-bit stage sits after us.
                // Held on for 0.5 s after the last audible sample so digital silence stays digitally silent.
                if out_l.abs().max(out_r.abs()) > 1e-5 { self.dither_hold = (fs * 0.5) as u32; }
                if self.dither_hold > 0 {
                    self.dither_hold -= 1;
                    let mut x = self.dither_rng;
                    x ^= x << 13; x ^= x >> 17; x ^= x << 5;
                    let mut y = x; y ^= y << 13; y ^= y >> 17; y ^= y << 5;
                    let mut z = y; z ^= z << 13; z ^= z >> 17; z ^= z << 5;
                    self.dither_rng = z;
                    let u = |v: u32| (v as f32) * (1.0 / 4294967296.0) - 0.5;
                    out_l = (out_l + (u(x) + u(y)) * dither_lsb).clamp(-1.0, 1.0);
                    out_r = (out_r + (u(y.rotate_left(11) ^ z) + u(z)) * dither_lsb).clamp(-1.0, 1.0);
                }
            }
            buf[i * 2] = out_l;
            buf[i * 2 + 1] = out_r;
            let tp_samp = self.la_pk[wi].min(ceil) * (mon_lin as f32);
            if tp_samp > max_post_tp { max_post_tp = tp_samp; }
            if scope_wr < 16 && (i % scope_step == 0) {
                scope_l[scope_wr] = final_l as f32;
                scope_r[scope_wr] = final_r as f32;
                scope_wr += 1;
            }

            sum_post += final_l * final_l + final_r * final_r;
            sum_l += final_l * final_l;
            sum_r += final_r * final_r;
            sum_lr += final_l * final_r;

            let (p1l, p1r) = self.k1_post.process(final_l, final_r);
            let (pl, pr) = self.k2_post.process(p1l, p1r);
            self.lufs_acc_post += pl * pl + pr * pr;
            self.lufs_cnt += 1;
            if self.lufs_cnt >= self.lufs_n100 { self.step_lufs_100ms(); }

            let mono_out = 0.5 * (final_l + final_r);
            sp_b += self.vb_lp[1].abs();
            sp_h += self.air_hp[0].abs();
            sp_m += (mono_out - self.vb_lp[1] - self.air_hp[0]).abs();
            for s in 0..SPEC_BANDS {
                let bp = self.spec_bp[s].process_mono(mono_out).abs();
                let c = if bp > self.spec_env[s] { self.spec_ca[s] } else { self.spec_cr[s] };
                self.spec_env[s] += (bp - self.spec_env[s]) * c;
            }
        }

        for f in [&mut self.mud, &mut self.bass, &mut self.mid, &mut self.treble, &mut self.clarity] { f.flush(); }
        for b in 0..peq_cnt { self.peq[b].flush(); }
        for s in 0..SPEC_BANDS { self.spec_bp[s].flush(); }
        for s in 0..PRE_BANDS { self.pre_bp[s].flush(); }

        let n2 = (frames.max(1) * 2) as f64;
        let post_rms_db = (10.0 * (sum_post / n2 + 1e-12).log10()) as f32;
        let tp_db = (20.0 * max_post_tp.max(1e-6).log10()).max(-96.0);
        out_tel[0] = (10.0 * (sum_pre / n2 + 1e-12).log10()) as f32;
        out_tel[1] = post_rms_db;
        out_tel[2] = -20.0 * (min_lim_g + 1e-6).log10();
        out_tel[3] = self.deess_gr as f32;
        out_tel[4] = self.glue_gr as f32;
        out_tel[5] = self.lufs_m;
        out_tel[6] = self.lufs_s;
        out_tel[7] = self.lufs_i;
        out_tel[8] = (sum_lr / (sum_l * sum_r + 1e-24).sqrt()).clamp(-1.0, 1.0) as f32;
        out_tel[9] = (10.0 * (sum_l / frames.max(1) as f64 + 1e-12).log10()) as f32;
        out_tel[10] = (10.0 * (sum_r / frames.max(1) as f64 + 1e-12).log10()) as f32;
        out_tel[11] = ((sp_b / frames.max(1) as f64) * 3.0).clamp(0.0, 1.0) as f32;
        out_tel[12] = ((sp_m / frames.max(1) as f64) * 3.0).clamp(0.0, 1.0) as f32;
        out_tel[13] = ((sp_h / frames.max(1) as f64) * 4.0).clamp(0.0, 1.0) as f32;
        out_tel[14] = self.auto_preamp_db as f32;
        out_tel[15] = if self.fault_bypass { 1.0 } else { 0.0 };

        let (lmin, lmax) = (20.0_f64.log10(), 20000.0_f64.log10());
        for i in 0..32 {
            let f = 10.0_f64.powf(lmin + (i as f64 / 31.0) * (lmax - lmin));
            let mut g = self.mud.mag_db(f, fs) + self.bass.mag_db(f, fs) + self.mid.mag_db(f, fs)
                + self.treble.mag_db(f, fs) + self.clarity.mag_db(f, fs);
            for b in 0..peq_cnt {
                if p.peq_bands[b].enabled != 0 { g += self.peq[b].mag_db(f, fs); }
            }
            out_tel[16 + i] = g as f32;
        }
        for s in 0..SPEC_BANDS {
            // Mean of |x| for a sine of amplitude A is 2A/pi, so the band's sine-equivalent level is env*pi/2 (dBFS).
            // +4.5 dB/oct tilt about 1 kHz (the usual RTA "pink" weighting) so typical music fills the graph evenly
            // instead of piling up in the bass. Display window -84..-6 dB.
            let lvl = 20.0 * (self.spec_env[s] * std::f64::consts::FRAC_PI_2 + 1e-9).log10();
            let tilt = 4.5 * (self.spec_fc[s] / 1000.0).log2();
            out_tel[48 + s] = (((lvl + tilt) + 84.0) / 78.0).clamp(0.0, 1.0) as f32;
        }
        out_tel[112] = tp_db;
        out_tel[113] = (tp_db - post_rms_db).clamp(0.0, 30.0);
        out_tel[114] = self.lufs_src_s;
        out_tel[115] = self.mb_gr[0] as f32;
        out_tel[116] = self.mb_gr[1] as f32;
        out_tel[117] = self.mb_gr[2] as f32;
        out_tel[118] = self.deq_dg[0] as f32;
        out_tel[119] = self.deq_dg[1] as f32;
        out_tel[120] = self.deq_dg[2] as f32;
        out_tel[121] = self.deq_dg[3] as f32;
        out_tel[122] = self.auto_norm_db as f32;
        for s in 0..PRE_BANDS {
            let k = 2 * s + 1;
            let lvl = 20.0 * (self.pre_env[s] * std::f64::consts::FRAC_PI_2 + 1e-9).log10();
            let tilt = 4.5 * (self.spec_fc[k] / 1000.0).log2();
            out_tel[160 + s] = (((lvl + tilt) + 84.0) / 78.0).clamp(0.0, 1.0) as f32;
        }
        for i in 123..128 { out_tel[i] = 0.0; }
        out_tel[123] = self.reso_max_cut;
        if kick_active { out_tel[124] = self.kick.gr_db[0]; out_tel[125] = self.kick.gr_db[1]; out_tel[126] = self.kick.gr_db[2]; out_tel[127] = self.kick.hit; }
        else { out_tel[124] = 0.0; out_tel[125] = 0.0; out_tel[126] = 0.0; out_tel[127] = 0.0; }
        for j in 0..16 {
            out_tel[128 + j * 2] = scope_l[j];
            out_tel[128 + j * 2 + 1] = scope_r[j];
        }
    }

    /// Every 64 samples: compare each band of the pre-DSP spectrum with its neighbours (skipping the two nearest, which the
    /// band filters overlap into). A band that stands out by more than the threshold gets a narrow dynamic cut.
    fn update_resonance(&mut self, p: &HanacxDspParams, fs: f64) {
        let on = p.reso_on > 0.5;
        let depth = (p.reso_depth_db as f64).clamp(0.0, 15.0);
        let thr = (p.reso_thr_db as f64).clamp(0.5, 15.0);
        let atk = 1.0 - (-64.0 / (fs * 0.008)).exp();
        let rel = 1.0 - (-64.0 / (fs * 0.12)).exp();
        let mut lv = [-120.0f64; PRE_BANDS];
        for s in 0..PRE_BANDS { lv[s] = 20.0 * (self.pre_env[s] * std::f64::consts::FRAC_PI_2 + 1e-9).log10(); }
        let mut maxc = 0.0f64;
        for b in 0..RESO_N {
            let s = RESO_FIRST + b;
            let at = |d: isize| lv[((s as isize + d).clamp(0, PRE_BANDS as isize - 1)) as usize];
            let reference = 0.25 * (at(-4) + at(-3) + at(3) + at(4));
            let excess = lv[s] - reference;
            let target = if on && lv[s] > -65.0 { ((excess - thr) * 0.9).clamp(0.0, depth) } else { 0.0 };
            let c = self.reso_cut[b];
            self.reso_cut[b] = c + (target - c) * if target > c { atk } else { rel };
            if (self.reso_cut[b] - self.reso_applied[b]).abs() > 0.05 || (self.reso_cut[b] < 0.02 && self.reso_applied[b] > 0.0) {
                let g = if self.reso_cut[b] < 0.02 { 0.0 } else { -self.reso_cut[b] };
                self.reso[b].set(0, self.spec_fc[2 * s + 1], g, 4.5, fs);
                self.reso_applied[b] = -g;
            }
            if self.reso_cut[b] > maxc { maxc = self.reso_cut[b]; }
        }
        self.reso_max_cut = maxc as f32;
    }

    fn step_lufs_100ms(&mut self) {
        let n = self.lufs_cnt.max(1) as f64;
        let e_pre = self.lufs_acc_pre / n;
        let e_post = self.lufs_acc_post / n;
        self.lufs_acc_pre = 0.0; self.lufs_acc_post = 0.0; self.lufs_cnt = 0;

        self.lufs_ring_pre[self.lufs_rpos] = e_pre;
        self.lufs_ring_post[self.lufs_rpos] = e_post;
        self.lufs_rpos = (self.lufs_rpos + 1) % 30;
        if self.lufs_filled < 30 { self.lufs_filled += 1; }

        let lu = |e: f64| if e > 1e-12 { (-0.691 + 10.0 * e.log10()) as f32 } else { -120.0 };
        let f = self.lufs_filled;
        let m4 = f.min(4);
        let (mut sm, mut ss, mut sp) = (0.0, 0.0, 0.0);
        for j in 0..m4 { sm += self.lufs_ring_post[(self.lufs_rpos + 59 - j) % 30]; }
        for j in 0..f {
            let idx = (self.lufs_rpos + 59 - j) % 30;
            ss += self.lufs_ring_post[idx]; sp += self.lufs_ring_pre[idx];
        }
        let em = sm / m4 as f64;
        self.lufs_m = lu(em);
        self.lufs_s = lu(ss / f as f64);
        self.lufs_src_s = lu(sp / f as f64);

        if f >= 4 {
            let l_m = lu(em) as f64;
            if l_m > -70.0 {
                let bi = (((l_m + 70.0) * 10.0).floor() as usize).min(750);
                self.lufs_hist_cnt[bi] += 1; self.lufs_hist_sum[bi] += em;
            }
        }
        let (mut c1, mut s1) = (0_u32, 0.0_f64);
        for i in 0..751 { c1 += self.lufs_hist_cnt[i]; s1 += self.lufs_hist_sum[i]; }
        if c1 > 0 {
            let g_rel = (-0.691 + 10.0 * (s1 / c1 as f64).log10()) - 10.0;
            let gi = (((g_rel + 70.0) * 10.0).ceil() as isize).clamp(0, 750) as usize;
            let (mut c2, mut s2) = (0_u32, 0.0_f64);
            for i in gi..751 { c2 += self.lufs_hist_cnt[i]; s2 += self.lufs_hist_sum[i]; }
            if c2 > 0 { self.lufs_i = lu(s2 / c2 as f64); }
        }
        if self.params.loud_auto_on != 0 && self.lufs_src_s > -65.0 {
            let want = (self.params.loud_target_lufs - self.lufs_src_s) as f64;
            let target_db = want.clamp(-24.0, self.params.loud_max_boost_db as f64);
            self.auto_norm_db += (target_db - self.auto_norm_db) * 0.1;
        } else {
            self.auto_norm_db *= 0.85;
        }
    }
}

#[no_mangle]
pub extern "C" fn hanacx_create(sample_rate: u32) -> *mut HanacxEngine {
    Box::into_raw(Box::new(HanacxEngine::new(sample_rate)))
}

#[no_mangle]
pub unsafe extern "C" fn hanacx_destroy(ptr: *mut HanacxEngine) {
    if !ptr.is_null() { drop(Box::from_raw(ptr)); }
}

#[no_mangle]
pub unsafe extern "C" fn hanacx_set_params(ptr: *mut HanacxEngine, p: *const HanacxDspParams) {
    if !ptr.is_null() && !p.is_null() { (*ptr).update_params(&*p); }
}

#[no_mangle]
pub unsafe extern "C" fn hanacx_process(ptr: *mut HanacxEngine, interleaved: *mut f32, frames: u32, out_tel: *mut f32) {
    if ptr.is_null() || interleaved.is_null() || out_tel.is_null() { return; }
    enable_flush_to_zero();
    let slice = std::slice::from_raw_parts_mut(interleaved, (frames as usize) * 2);
    let tel = &mut *(out_tel as *mut [f32; TELEMETRY_LEN]);
    (*ptr).process_block(slice, frames as usize, tel);
}

/// Build a convolver from a raw stereo IR on a NON-real-time thread (does the FFTs and allocates).
/// Returns an opaque handle for `hanacx_ir_install`, or null for an unusable IR.
#[no_mangle]
pub unsafe extern "C" fn hanacx_ir_build(left: *const f32, right: *const f32, len: u32, ir_sr: u32, engine_sr: u32,
                                         max_ms: u32, normalize: u32, trim_lead: u32) -> *mut convolver::Convolver {
    if left.is_null() || right.is_null() || len == 0 { return std::ptr::null_mut(); }
    let l = std::slice::from_raw_parts(left, len as usize);
    let r = std::slice::from_raw_parts(right, len as usize);
    match convolver::IrKernel::build(l, r, ir_sr, engine_sr, max_ms, normalize != 0, trim_lead != 0) {
        Some(k) => Box::into_raw(Box::new(convolver::Convolver::new(k))),
        None => std::ptr::null_mut(),
    }
}

/// Swap the engine's convolver (pointer swap only, safe on the audio thread). `new` may be null to remove the IR.
/// Returns the previous convolver; free it later with `hanacx_ir_dispose` from a non-real-time thread.
#[no_mangle]
pub unsafe extern "C" fn hanacx_ir_install(ptr: *mut HanacxEngine, new: *mut convolver::Convolver) -> *mut convolver::Convolver {
    if ptr.is_null() { return new; }
    let old = std::mem::replace(&mut (*ptr).ir, if new.is_null() { None } else { Some(Box::from_raw(new)) });
    match old { Some(b) => Box::into_raw(b), None => std::ptr::null_mut() }
}

#[no_mangle]
pub unsafe extern "C" fn hanacx_ir_dispose(c: *mut convolver::Convolver) {
    if !c.is_null() { drop(Box::from_raw(c)); }
}

#[no_mangle]
pub unsafe extern "C" fn hanacx_set_ir_params(ptr: *mut HanacxEngine, on: u32, mix_pct: f32, trim_db: f32) {
    if ptr.is_null() { return; }
    let e = &mut *ptr;
    e.ir_on = on != 0;
    e.ir_mix = (mix_pct / 100.0).clamp(0.0, 1.0);
    e.ir_wet_gain = 10.0_f32.powf(trim_db.clamp(-24.0, 12.0) / 20.0);
}

#[no_mangle]
pub unsafe extern "C" fn hanacx_rearm(ptr: *mut HanacxEngine) {
    if !ptr.is_null() { (*ptr).fault_bypass = false; }
}


/// Denormals cost ~100x on ARM/x86 and show up as CPU spikes (xruns -> crackle) when music pauses or a
/// reverb/filter tail decays. Flush them to zero for this thread (idempotent, a couple of cycles).
#[inline]
fn enable_flush_to_zero() {
    #[cfg(target_arch = "aarch64")]
    unsafe {
        let mut fpcr: u64;
        std::arch::asm!("mrs {}, fpcr", out(reg) fpcr, options(nomem, nostack));
        if fpcr & (1 << 24) == 0 {
            fpcr |= 1 << 24;
            std::arch::asm!("msr fpcr, {}", in(reg) fpcr, options(nomem, nostack));
        }
    }
    #[cfg(target_arch = "x86_64")]
    unsafe {
        #[allow(deprecated)]
        {
            let m = std::arch::x86_64::_mm_getcsr();
            std::arch::x86_64::_mm_setcsr(m | 0x8040);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const FS: f64 = 48000.0;

    fn measure_db(b: &mut Biquad64, f: f64) -> f64 {
        let n = 48000usize;
        let (mut s_in, mut s_out) = (0.0, 0.0);
        for i in 0..n {
            let x = (2.0 * PI * f * i as f64 / FS).sin();
            let (y, _) = b.process(x, x);
            if i > n / 2 { s_in += x * x; s_out += y * y; }
        }
        10.0 * (s_out / s_in).log10()
    }

    #[test]
    fn shelf_matches_rbj_s1_reference() {
        // Low shelf +6 dB @200 Hz, Q=1/sqrt2 (Web Audio / S=1): +6 dB far below, 0 dB far above, +3 dB at fc.
        let mut b = Biquad64::default();
        b.set(1, 200.0, 6.0, SQRT_2 * 0.5, FS);
        assert!((b.mag_db(20.0, FS) - 6.0).abs() < 0.15, "LF {}", b.mag_db(20.0, FS));
        assert!(b.mag_db(8000.0, FS).abs() < 0.15, "HF {}", b.mag_db(8000.0, FS));
        assert!((b.mag_db(200.0, FS) - 3.0).abs() < 0.1, "fc {}", b.mag_db(200.0, FS));
        let mut h = Biquad64::default();
        h.set(2, 6000.0, -5.0, SQRT_2 * 0.5, FS);
        assert!((h.mag_db(200.0, FS)).abs() < 0.15);
        assert!((h.mag_db(6000.0, FS) + 2.5).abs() < 0.1, "hs fc {}", h.mag_db(6000.0, FS));
    }

    #[test]
    fn mag_db_matches_measured_response() {
        for (t, fc, g, q) in [(0u32, 1000.0, 9.0, 3.8), (0, 6500.0, -7.0, 1.4), (1, 120.0, 5.0, std::f64::consts::FRAC_1_SQRT_2), (2, 9000.0, 4.0, std::f64::consts::FRAC_1_SQRT_2), (3, 8000.0, 0.0, std::f64::consts::FRAC_1_SQRT_2), (4, 80.0, 0.0, std::f64::consts::FRAC_1_SQRT_2)] {
            let mut b = Biquad64::default();
            b.set(t, fc, g, q, FS);
            for f in [60.0, 250.0, 1000.0, 3000.0, 7000.0, 15000.0] {
                let mut m = b; m.z1_l = 0.0; m.z2_l = 0.0; m.z1_r = 0.0; m.z2_r = 0.0;
                let meas = measure_db(&mut m, f);
                assert!((meas - b.mag_db(f, FS)).abs() < 0.05, "type {t} fc {fc} @ {f}: measured {meas} vs {}", b.mag_db(f, FS));
            }
        }
    }

    #[test]
    fn coefficient_glide_converges_and_is_click_free() {
        let mut b = Biquad64::default();
        b.set(0, 1000.0, 0.0, 1.0, FS);
        let mut prev = 0.0;
        let mut max_jump: f64 = 0.0;
        for i in 0..48000 {
            if i == 2000 { b.set(0, 1000.0, 12.0, 1.0, FS); }
            let x = 0.3 * (2.0 * PI * 200.0 * i as f64 / FS).sin();
            let (y, _) = b.process(x, x);
            if i > 1 { max_jump = max_jump.max((y - prev).abs()); }
            prev = y;
        }
        assert!(!b.moving, "must settle on the target");
        assert!((b.b0 - b.tb0).abs() < 1e-9);
        assert!(max_jump < 0.2, "click: {max_jump}");
    }

    #[test]
    fn stereo_k_weighting_channels_are_independent() {
        let mut a = Biquad64::default(); a.set(2, 1681.0, 4.0, std::f64::consts::FRAC_1_SQRT_2, FS);
        let mut b = a;
        let mut m = Biquad64::default(); m.set(2, 1681.0, 4.0, std::f64::consts::FRAC_1_SQRT_2, FS);
        for i in 0..2000 {
            let x = (i as f64 * 0.05).sin();
            let (yl, yr) = a.process(x, 0.0);
            let ym = m.process_mono(x);
            assert!((yl - ym).abs() < 1e-12 && yr.abs() < 1e-12);
            let _ = b.process(x, x);
        }
    }

    #[test]
    fn engine_runs_and_reports_loudness_for_a_1khz_tone() {
        let mut e = HanacxEngine::new(48000);
        let mut buf = vec![0.0f32; 2 * 480];
        let mut tel = [0.0f32; TELEMETRY_LEN];
        for blk in 0..400 {
            for i in 0..480 {
                let t = (blk * 480 + i) as f64 / FS;
                let v = (0.1 * (2.0 * PI * 1000.0 * t).sin()) as f32;
                buf[2 * i] = v; buf[2 * i + 1] = v;
            }
            e.process_block(&mut buf, 480, &mut tel);
        }
        assert!(tel.iter().all(|v| v.is_finite()));
        assert!(buf.iter().all(|v| v.is_finite() && v.abs() < 1.0));
    }

    #[test]
    fn rta_is_calibrated_and_peaks_at_the_tone() {
        // 1 kHz sine at -20 dBFS: the 1 kHz band must read about -20 dB (tilt is 0 dB at 1 kHz) and be the maximum.
        let mut e = HanacxEngine::new(48000);
        let mut buf = vec![0.0f32; 2 * 480];
        let mut tel = [0.0f32; TELEMETRY_LEN];
        let amp = 10f64.powf(-20.0 / 20.0);
        for blk in 0..300 {
            for i in 0..480 {
                let t = (blk * 480 + i) as f64 / FS;
                let v = (amp * (2.0 * PI * 1000.0 * t).sin()) as f32;
                buf[2 * i] = v; buf[2 * i + 1] = v;
            }
            e.process_block(&mut buf, 480, &mut tel);
        }
        let (mut best, mut bi) = (0.0f32, 0usize);
        for s in 0..SPEC_BANDS { if tel[48 + s] > best { best = tel[48 + s]; bi = s; } }
        let fc = 25.0 * (18000.0f64 / 25.0).powf(bi as f64 / (SPEC_BANDS - 1) as f64);
        assert!((fc / 1000.0).log2().abs() < 0.2, "peak band {fc} Hz");
        let db = best as f64 * 78.0 - 84.0;
        assert!((db + 20.0).abs() < 2.5, "reads {db} dB");
    }

    #[test]
    fn hall_tail_grows_with_size_and_stays_stable() {
        fn tail(size: f32) -> (f64, f64) {
            let mut h = HallFdn::new(FS);
            let mut p = HanacxDspParams::default();
            p.room_mix_pct = 40.0; p.room_size_pct = size; p.room_damping_pct = 20.0;
            p.early_ref_pct = 40.0; p.late_ref_pct = 70.0; p.stage_pct = 50.0; p.depth_pct = 50.0;
            let (mut e_mid, mut e_end) = (0.0, 0.0);
            for i in 0..(FS as usize * 6) {
                let x = if i == 0 { 1.0 } else { 0.0 };
                let (l, r) = h.process(x, x, &p, FS);
                assert!(l.is_finite() && r.is_finite() && l.abs() < 8.0 && r.abs() < 8.0, "unstable at {i}");
                if i > FS as usize && i < FS as usize * 2 { e_mid += l * l + r * r; }
                if i > FS as usize * 5 { e_end += l * l + r * r; }
            }
            (e_mid, e_end)
        }
        let (small_mid, _) = tail(70.0);
        let (big_mid, big_end) = tail(150.0);
        assert!(big_mid > small_mid * 2.0, "cathedral tail at 1-2 s must be far stronger: {big_mid} vs {small_mid}");
        assert!(big_end < big_mid, "tail must decay");
    }

    #[test]
    fn stem_mute_fades_without_clicks_and_unity_is_flat() {
        let mut eng = HanacxEngine::new(FS as u32);
        let mut p = HanacxDspParams::default();
        p.stems = [StemCfg { gain_db: 0.0, mute: 0, solo: 0 }; 4];
        eng.update_params(&p);
        let mut buf = vec![0.0f32; 2 * 4800];
        let sine = |n: usize| (2.0 * PI * 1000.0 * n as f64 / FS).sin() as f32 * 0.3;
        let mut tel = [0.0f32; TELEMETRY_LEN];
        for n in 0..4800 { buf[2 * n] = sine(n); buf[2 * n + 1] = sine(n); }
        eng.process_block(&mut buf, 4800, &mut tel);
        // mute the centre stem, then process: output must decay smoothly, never jump
        p.stems[0].mute = 1;
        eng.update_params(&p);
        let mut buf2 = vec![0.0f32; 2 * 4800];
        for n in 0..4800 { buf2[2 * n] = sine(n + 4800); buf2[2 * n + 1] = sine(n + 4800); }
        eng.process_block(&mut buf2, 4800, &mut tel);
        let mut max_step = 0.0f32;
        for n in 1..4800 { max_step = max_step.max((buf2[2 * n] - buf2[2 * (n - 1)]).abs()); }
        assert!(max_step < 0.2, "click: step {}", max_step);
        let tail: f32 = buf2[2 * 4000..2 * 4800].iter().map(|x| x.abs()).fold(0.0, f32::max);
        assert!(tail < 0.02, "mute did not reach silence: {}", tail);
    }

    #[test]
    fn sub_focus_adds_sub_weight_without_touching_vocal_band() {
        fn level(freq: f64, focus: f32) -> f64 {
            let mut eng = HanacxEngine::new(FS as u32);
            let mut p = HanacxDspParams::default();
            p.auto_preamp_on = 0; p.loudness_match_on = 0; p.limiter_on = 0; p.sub_focus_pct = focus;
            eng.update_params(&p);
            let mut tel = [0.0f32; TELEMETRY_LEN];
            let mut acc = 0.0; let mut cnt = 0.0;
            for blk in 0..20 {
                let mut buf = vec![0.0f32; 2 * 4800];
                for n in 0..4800 { let v = ((2.0 * PI * freq * (blk * 4800 + n) as f64 / FS).sin() * 0.2) as f32; buf[2 * n] = v; buf[2 * n + 1] = v; }
                eng.process_block(&mut buf, 4800, &mut tel);
                if blk >= 10 { for n in 0..4800 { acc += (buf[2 * n] as f64).powi(2); cnt += 1.0; } }
            }
            10.0 * (acc / cnt + 1e-12).log10()
        }
        let sub_gain = level(50.0, 100.0) - level(50.0, 0.0);
        let vocal_gain = level(1000.0, 100.0) - level(1000.0, 0.0);
        assert!(sub_gain > 2.0, "sub weight should rise, got {sub_gain} dB");
        assert!(vocal_gain.abs() < 0.3, "vocal band must stay put, got {vocal_gain} dB");
    }

    #[test]
    fn reverb_lowcut_keeps_bass_out_of_the_room() {
        fn wet_bass(cut: f32) -> f64 {
            let mut h = HallFdn::new(FS);
            let mut p = HanacxDspParams::default();
            p.room_mix_pct = 50.0; p.early_ref_pct = 60.0; p.late_ref_pct = 80.0; p.room_lowcut_hz = cut;
            let mut e = 0.0;
            for i in 0..(FS as usize * 3) {
                let x = (2.0 * PI * 60.0 * i as f64 / FS).sin() * 0.3;
                let (l, r) = h.process(x, x, &p, FS);
                let dn = p.depth_pct as f64 / 100.0;
                let eg = 0.5 * 0.6 * 1.5 * (0.85 + dn * 0.3); let lg = 0.5 * 0.8 * 2.4 * (0.80 + dn * 0.5);
                let dry_c = 1.0 / (1.0 + eg * eg + lg * lg).sqrt();
                if i > FS as usize { e += (l - x * dry_c).powi(2) + (r - x * dry_c).powi(2); }
            }
            e
        }
        assert!(wet_bass(450.0) < wet_bass(130.0) * 0.5, "higher low-cut must put less bass into the reverb");
    }

    #[test]
    fn rack_ensemble_widens_vocals_ms_keeps_bass_mono_tape_is_bounded() {
        fn run(f: impl Fn(&mut HanacxDspParams), l_sig: impl Fn(f64) -> f64) -> (f64, f64, f32) {
            let mut eng = HanacxEngine::new(FS as u32);
            let mut p = HanacxDspParams::default();
            p.auto_preamp_on = 0; p.loudness_match_on = 0; p.limiter_on = 0; p.stage_pct = 0.0; p.depth_pct = 0.0; p.width_pct = 100.0; p.dither_mode = 0.0;
            f(&mut p); eng.update_params(&p);
            let mut tel = [0.0f32; TELEMETRY_LEN];
            let (mut ss, mut mm, mut pk) = (0.0, 0.0, 0.0f32);
            for blk in 0..30 {
                let mut buf = vec![0.0f32; 2 * 4800];
                for n in 0..4800 { let v = l_sig((blk * 4800 + n) as f64 / FS) as f32; buf[2 * n] = v; buf[2 * n + 1] = v; }
                eng.process_block(&mut buf, 4800, &mut tel);
                if blk >= 15 { for n in 0..4800 {
                    let (l, r) = (buf[2 * n] as f64, buf[2 * n + 1] as f64);
                    ss += ((l - r) * 0.5).powi(2); mm += ((l + r) * 0.5).powi(2); pk = pk.max(buf[2 * n].abs());
                    assert!(buf[2 * n].is_finite());
                } }
            }
            (ss, mm, pk)
        }
        let voice = |t: f64| (2.0 * PI * 440.0 * t).sin() * 0.2 + (2.0 * PI * 880.0 * t).sin() * 0.1;
        let (s0, _, _) = run(|_| {}, voice);
        let (s1, m1, _) = run(|p| p.ens_mix_pct = 60.0, voice);
        assert!(s0 < 1e-9, "mono input must be mono without the rack");
        assert!(s1 > 1e-4 && s1 < m1, "ensemble must add stereo spread but stay lower than the centre: side {s1} mid {m1}");
        let bass = |t: f64| (2.0 * PI * 50.0 * t).sin() * 0.3;
        let (sb, mb, _) = run(|p| { p.ens_mix_pct = 100.0; p.ms_width_pct = 180.0; p.ms_mono_hz = 120.0; }, bass);
        assert!(sb < mb * 0.01, "bass must stay centred (side {sb}, mid {mb})");
        let (_, _, pk) = run(|p| { p.tape_mix_pct = 100.0; p.tape_drive_pct = 100.0; p.tape_bump_db = 6.0; }, |t| (2.0 * PI * 100.0 * t).sin() * 0.9);
        assert!(pk < 1.6, "tape saturation must stay bounded, peak {pk}");
        // Level Match keeps loudness constant (so A/B is fair)
        let (_, m_off, _) = run(|p| { p.ens_mix_pct = 100.0; p.tape_mix_pct = 100.0; p.tape_drive_pct = 100.0; p.rack_level = 1.0; }, voice);
        let (_, m_base, _) = run(|_| {}, voice);
        assert!((m_off / m_base).sqrt() > 0.8 && (m_off / m_base).sqrt() < 1.25, "level match ratio {}", (m_off / m_base).sqrt());
        // master switch off = rack does nothing
        let (s_off, _, _) = run(|p| { p.rack_on = 0.0; p.ens_mix_pct = 100.0; p.ms_width_pct = 200.0; p.ms_enhance_pct = 100.0; }, voice);
        assert!(s_off < 1e-9, "rack off must be transparent");
        // vocal exciter + loudness stay bounded and finite
        let (_, _, pkv) = run(|p| { p.vox_exc_pct = 100.0; p.loud_pct = 100.0; p.loud_phon = 40.0; }, voice);
        assert!(pkv < 1.5, "exciter/loudness peak {pkv}");
        // M/S Enhance: widens a mono source, leaves 50 Hz bass centred
        let (se, me, _) = run(|p| p.ms_enhance_pct = 100.0, voice);
        assert!(se > 1e-4 && se < me, "enhance must create side from a mono source: side {se} mid {me}");
        let (sbe, mbe, _) = run(|p| p.ms_enhance_pct = 100.0, bass);
        assert!(sbe < mbe * 0.05, "enhance must not widen bass (side {sbe}, mid {mbe})");
        // tape warmth must not leave DC
        let (_, _, pkw) = run(|p| { p.tape_mix_pct = 100.0; p.tape_drive_pct = 80.0; p.tape_warm_pct = 100.0; }, |t| (2.0 * PI * 200.0 * t).sin() * 0.5);
        assert!(pkw < 1.2, "warm tape peak {pkw}");
    }

    #[test]
    fn params_layout_matches_cpp_header() {
        assert_eq!(std::mem::size_of::<HanacxDspParams>(), 1244);
    }

    #[test]
    fn pre_spectrum_tracks_post_when_flat() {
        let mut eng = HanacxEngine::new(FS as u32);
        let mut p = HanacxDspParams::default();
        p.stems = [StemCfg { gain_db: 0.0, mute: 0, solo: 0 }; 4];
        eng.update_params(&p);
        let mut tel = [0.0f32; TELEMETRY_LEN];
        for blk in 0..40 {
            let mut buf = vec![0.0f32; 2 * 2400];
            for n in 0..2400 { let v = (2.0 * PI * 1000.0 * (blk * 2400 + n) as f64 / FS).sin() as f32 * 0.3; buf[2 * n] = v; buf[2 * n + 1] = v; }
            eng.process_block(&mut buf, 2400, &mut tel);
        }
        let mut best = 0usize;
        for k in 0..PRE_BANDS { if tel[160 + k] > tel[160 + best] { best = k; } }
        let fc = 25.0 * (18000.0f64 / 25.0).powf((2 * best + 1) as f64 / 63.0);
        assert!(fc > 700.0 && fc < 1400.0, "pre peak at {} Hz", fc);
        let post = tel[48 + 2 * best + 1]; let pre = tel[160 + best];
        assert!((post - pre).abs() * 78.0 < 4.0, "flat delta {} dB", (post - pre) * 78.0);
    }

    #[test]
    fn dither_is_quiet_and_silence_stays_silent() {
        let mut e = HanacxEngine::new(48000);
        let mut p = HanacxDspParams::default();
        p.dither_mode = 1.0;
        e.update_params(&p);
        let mut tel = [0.0f32; TELEMETRY_LEN];
        // digital silence in -> exact silence out
        let mut buf = vec![0.0f32; 2 * 4800];
        e.process_block(&mut buf, 4800, &mut tel);
        assert!(buf.iter().all(|v| *v == 0.0), "dither must not hiss on digital silence");
        // quiet tone in -> noise floor no louder than ~ -90 dBFS vs the same tone with dither off
        let tone = |n: usize| (0..n).flat_map(|i| { let v = 0.1 * (i as f32 * 0.05).sin(); [v, v] }).collect::<Vec<f32>>();
        let mut on = tone(9600); e.process_block(&mut on, 9600, &mut tel);
        p.dither_mode = 0.0; e.update_params(&p);
        let mut off = tone(9600); e.process_block(&mut off, 9600, &mut tel);
        let mut err = 0.0f64;
        for i in 4800..9600 { let d = (on[i * 2] - off[i * 2]) as f64; err += d * d; }
        let rms_db = 10.0 * (err / 4800.0 + 1e-20).log10();
        assert!(rms_db < -85.0, "dither too loud: {rms_db} dB");
    }

    #[test]
    fn balanced_auto_preamp_cuts_less_than_safe_but_never_below_peak_minus_6() {
        let mut p = HanacxDspParams::default();
        p.clarity_db = 9.0; p.mid_db = 4.5; p.auto_preamp_on = 1;
        let mut safe = HanacxEngine::new(48000); safe.update_params(&p);
        let safe_db = safe.auto_preamp_db;
        p.auto_preamp_on = 2;
        let mut bal = HanacxEngine::new(48000); bal.update_params(&p);
        let bal_db = bal.auto_preamp_db;
        assert!(safe_db < -5.0, "safe preamp should be a big cut, got {safe_db}");
        assert!(bal_db > safe_db + 1.0, "balanced must cut less: {bal_db} vs {safe_db}");
        assert!(bal_db <= safe_db + 6.001, "balanced must stay within 6 dB of safe: {bal_db} vs {safe_db}");
        p.clarity_db = 0.0; p.mid_db = 0.0;
        let mut flat = HanacxEngine::new(48000); flat.update_params(&p);
        assert!(flat.auto_preamp_db.abs() < 0.06);
    }

    #[test]
    fn resonance_suppressor_cuts_a_standing_peak_but_not_flat_noise() {
        let fs = 48000usize;
        let mut e = HanacxEngine::new(fs as u32);
        let mut p = HanacxDspParams::default();
        p.reso_on = 1.0; p.reso_depth_db = 9.0; p.reso_thr_db = 3.0; p.dither_mode = 0.0;
        e.update_params(&p);
        let mut tel = [0.0f32; TELEMETRY_LEN];
        let mut rng = 12345u32;
        let mut noise = move || { rng ^= rng << 13; rng ^= rng >> 17; rng ^= rng << 5; (rng as f32 / 4294967296.0 - 0.5) * 0.05 };
        // pink-ish noise floor + a strong 2.5 kHz resonance
        let mk = |n: usize, f: f32, amp: f32, noise: &mut dyn FnMut() -> f32, t0: usize| -> Vec<f32> {
            (0..n).flat_map(|i| { let v = noise() + amp * (2.0 * std::f32::consts::PI * f * (t0 + i) as f32 / fs as f32).sin(); [v, v] }).collect()
        };
        let mut gain_after = 0.0f32;
        for blk in 0..40 {
            let mut buf = mk(4800, 2500.0, 0.2, &mut noise, blk * 4800);
            e.process_block(&mut buf, 4800, &mut tel);
            if blk == 39 { gain_after = tel[123]; }
        }
        assert!(gain_after > 3.0, "expected a cut on the 2.5 kHz resonance, got {gain_after} dB");
        // noise only: nothing stands out -> cut relaxes back toward 0
        for _ in 0..60 {
            let mut buf = mk(4800, 2500.0, 0.0, &mut noise, 0);
            e.process_block(&mut buf, 4800, &mut tel);
        }
        assert!(tel[123] < 1.5, "flat noise must not be suppressed, got {} dB", tel[123]);
    }

    fn kick_mix(fs: usize, secs: usize) -> Vec<f32> {
        // steady 1 kHz (mid band) + 3 kHz (high band) + a 55 Hz kick every 500 ms with a 60 ms exponential decay
        (0..fs * secs).flat_map(|i| {
            let t = i as f32 / fs as f32;
            let ph = (t % 0.5) as f32;
            let kick = if ph < 0.25 { (-ph * 45.0).exp() * (2.0 * std::f32::consts::PI * (55.0 + 80.0 * (-ph * 60.0).exp()) * ph).sin() * 0.7 } else { 0.0 };
            let v = kick + 0.12 * (2.0 * std::f32::consts::PI * 1000.0 * t).sin() + 0.05 * (2.0 * std::f32::consts::PI * 3000.0 * t).sin();
            [v, v]
        }).collect()
    }

    fn amp_at(buf: &[f32], fs: usize, f: f32, from_s: f32, len_s: f32) -> f32 {
        let a = (from_s * fs as f32) as usize; let n = (len_s * fs as f32) as usize;
        let (mut sc, mut ss) = (0.0f64, 0.0f64);
        for i in a..a + n {
            let ph = 2.0 * std::f64::consts::PI * f as f64 * i as f64 / fs as f64;
            sc += buf[i * 2] as f64 * ph.cos(); ss += buf[i * 2] as f64 * ph.sin();
        }
        (2.0 * (sc * sc + ss * ss).sqrt() / n as f64) as f32
    }

    #[test]
    fn kick_sidechain_ducks_only_the_band_that_is_set_and_only_after_a_kick() {
        let fs = 48000usize;
        let mut p = HanacxDspParams::default();
        p.dither_mode = 0.0; p.auto_preamp_on = 0; p.kick_on = 1.0; p.kick_pass_ms = 0.0;
        p.kick_depth_db = [0.0, -12.0, 0.0]; p.kick_hold_ms = [30.0, 60.0, 30.0]; p.kick_rel_ms = [100.0, 100.0, 100.0];
        let mut e = HanacxEngine::new(fs as u32);
        e.update_params(&p);
        let mut tel = [0.0f32; TELEMETRY_LEN];
        let mut sig = kick_mix(fs, 4);
        let mut out = Vec::with_capacity(sig.len());
        let mut max_hit = 0.0f32; let mut min_mid = 0.0f32;
        for ch in sig.chunks_mut(2 * 480) {
            let n = ch.len() / 2;
            e.process_block(ch, n, &mut tel);
            max_hit = max_hit.max(tel[127]); min_mid = min_mid.min(tel[125]);
            out.extend_from_slice(ch);
        }
        assert!(max_hit > 0.5, "kick detector never fired");
        assert!(min_mid < -6.0, "mid band should have been pushed down, got {min_mid} dB");
        // kicks land at t = 0.5 k. 1 kHz right after the kick (20..80 ms) vs just before the next one (400..480 ms)
        let after = amp_at(&out, fs, 1000.0, 2.02, 0.06);
        let before = amp_at(&out, fs, 1000.0, 2.40, 0.08);
        assert!(after < before * 0.5, "1 kHz must dip after a kick: after={after} before={before}");
        // the band that is not ducked keeps its level
        let hi_after = amp_at(&out, fs, 3000.0, 2.02, 0.06);
        let hi_before = amp_at(&out, fs, 3000.0, 2.40, 0.08);
        assert!((hi_after / hi_before - 1.0).abs() < 0.25, "3 kHz must not be ducked: {hi_after} vs {hi_before}");
    }

    #[test]
    fn kick_sidechain_with_zero_depth_is_transparent_in_level() {
        let fs = 48000usize;
        let mut p = HanacxDspParams::default();
        p.dither_mode = 0.0; p.auto_preamp_on = 0; p.kick_on = 1.0; p.kick_depth_db = [0.0; 3];
        let mut e = HanacxEngine::new(fs as u32);
        e.update_params(&p);
        let mut tel = [0.0f32; TELEMETRY_LEN];
        let src = kick_mix(fs, 2);
        let mut sig = src.clone();
        for ch in sig.chunks_mut(2 * 480) { let n = ch.len() / 2; e.process_block(ch, n, &mut tel); }
        let rms = |b: &[f32]| (b.iter().skip(48000).map(|x| (*x as f64).powi(2)).sum::<f64>() / (b.len() - 48000) as f64).sqrt();
        let d = 20.0 * (rms(&sig) / rms(&src)).log10();
        assert!(d.abs() < 0.5, "band split must re-sum flat, level changed by {d} dB");
    }

    #[test]
    fn bypass_is_bit_exact_and_switching_does_not_click() {
        let mut e = HanacxEngine::new(176400);
        let mut prm = e.params;
        prm.bypass = 0; e.update_params(&prm);
        let mut tel = [0.0_f32; TELEMETRY_LEN];
        let mut phase = 0.0_f64;
        let mut gen = |n: usize| -> Vec<f32> {
            let mut v = vec![0.0_f32; n * 2];
            for i in 0..n { let x = (0.3 * (phase).sin()) as f32; phase += 2.0 * std::f64::consts::PI * 997.0 / 176400.0; v[2 * i] = x; v[2 * i + 1] = x * 0.7; }
            v
        };
        let mut last = 0.0_f32;
        for _ in 0..40 { let mut b = gen(256); e.process_block(&mut b, 256, &mut tel); last = b[510]; }
        prm.bypass = 1; e.update_params(&prm);
        let mut max_step = 0.0_f32;
        for blk in 0..40 {
            let src = gen(256); let mut b = src.clone();
            e.process_block(&mut b, 256, &mut tel);
            if blk >= 3 { assert!(b.iter().zip(src.iter()).all(|(a, c)| a.to_bits() == c.to_bits()), "pass-through must be bit exact"); }
            for i in 0..256 { max_step = max_step.max((b[2 * i] - last).abs()); last = b[2 * i]; }
        }
        assert!(max_step < 0.06, "click on entering bypass: step {}", max_step);
        prm.bypass = 0; e.update_params(&prm);
        let mut max_step2 = 0.0_f32;
        for blk in 0..40 {
            let mut b = gen(256); e.process_block(&mut b, 256, &mut tel);
            for i in 0..256 { let st = (b[2 * i] - last).abs(); if st > 0.05 { eprintln!("blk {} i {} step {} v {}", blk, i, st, b[2*i]); } max_step2 = max_step2.max(st); last = b[2 * i]; }
        }
        assert!(max_step2 < 0.06, "click on leaving bypass: step {}", max_step2);
    }
}
