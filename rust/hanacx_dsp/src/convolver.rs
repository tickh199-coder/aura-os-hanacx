//! Uniform-partitioned stereo FFT convolver (overlap-save) for user impulse responses (room / headphone / speaker
//! correction). No dependencies, no allocation after construction, so `process` is safe on the audio thread.
//!
//! * partition size `B` = 512 samples, FFT size `N` = 1024 -> fixed latency of exactly `B` samples (10.7 ms @ 48 kHz);
//!   the dry path is delayed by the same amount so dry/wet stay phase-aligned.
//! * the IR (built off the audio thread by [`IrKernel::build`]) is limited to [`MAX_IR_SECONDS`].

use std::f32::consts::PI;

pub const B: usize = 512;
pub const N: usize = 2 * B;
pub const K: usize = N / 2 + 1;
pub const MAX_IR_SECONDS: f64 = 4.0;

/// In-place iterative radix-2 complex FFT on split re/im arrays (size N).
struct Fft {
    rev: Vec<u16>,
    cos: Vec<f32>,
    sin: Vec<f32>,
}

impl Fft {
    fn new() -> Self {
        let bits = N.trailing_zeros();
        let rev = (0..N).map(|i| (i.reverse_bits() >> (usize::BITS - bits)) as u16).collect();
        let cos = (0..N / 2).map(|i| (2.0 * PI * i as f32 / N as f32).cos()).collect();
        let sin = (0..N / 2).map(|i| -(2.0 * PI * i as f32 / N as f32).sin()).collect();
        Fft { rev, cos, sin }
    }

    /// `inverse` conjugates the twiddles; caller scales by 1/N.
    fn run(&self, re: &mut [f32; N], im: &mut [f32; N], inverse: bool) {
        for i in 0..N {
            let j = self.rev[i] as usize;
            if j > i { re.swap(i, j); im.swap(i, j); }
        }
        let mut len = 2;
        while len <= N {
            let half = len / 2;
            let step = N / len;
            let mut start = 0;
            while start < N {
                for k in 0..half {
                    let wr = self.cos[k * step];
                    let wi = if inverse { -self.sin[k * step] } else { self.sin[k * step] };
                    let a = start + k;
                    let b = a + half;
                    let tr = re[b] * wr - im[b] * wi;
                    let ti = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - tr; im[b] = im[a] - ti;
                    re[a] += tr; im[a] += ti;
                }
                start += len;
            }
            len <<= 1;
        }
    }
}

/// Frequency-domain IR partitions for both channels. Built on a worker thread, then handed to the audio thread.
pub struct IrKernel {
    pub parts: usize,
    /// [ch][part][re(K) | im(K)]
    h: [Vec<f32>; 2],
    pub length_samples: usize,
}

fn resample_cubic(x: &[f32], ratio: f64) -> Vec<f32> {
    // ratio = out_sr / in_sr
    if (ratio - 1.0).abs() < 1e-9 { return x.to_vec(); }
    let n_out = ((x.len() as f64) * ratio).round().max(1.0) as usize;
    let at = |i: isize| -> f32 { if i < 0 || i as usize >= x.len() { 0.0 } else { x[i as usize] } };
    // when decimating, pre-smooth with a short box to limit aliasing of the IR's HF
    let src: Vec<f32>;
    let xs: &[f32] = if ratio < 1.0 {
        let w = (1.0 / ratio).round().max(1.0) as usize | 1;
        let h = (w / 2) as isize;
        src = (0..x.len() as isize).map(|i| { let mut s = 0.0; for k in -h..=h { s += at(i + k); } s / w as f32 }).collect();
        &src
    } else { x };
    let at2 = |i: isize| -> f32 { if i < 0 || i as usize >= xs.len() { 0.0 } else { xs[i as usize] } };
    (0..n_out).map(|o| {
        let p = o as f64 / ratio;
        let i = p.floor() as isize;
        let t = (p - i as f64) as f32;
        let (y0, y1, y2, y3) = (at2(i - 1), at2(i), at2(i + 1), at2(i + 2));
        let a = -0.5 * y0 + 1.5 * y1 - 1.5 * y2 + 0.5 * y3;
        let b = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
        let c = -0.5 * y0 + 0.5 * y2;
        ((a * t + b) * t + c) * t + y1
    }).collect()
}

impl IrKernel {
    /// `left`/`right` are the raw IR (mono: pass the same slice twice). Returns None for an empty/invalid IR.
    pub fn build(left: &[f32], right: &[f32], ir_sr: u32, engine_sr: u32, max_ms: u32, normalize: bool, trim_lead: bool) -> Option<IrKernel> {
        if left.is_empty() || right.is_empty() || ir_sr == 0 || engine_sr == 0 { return None; }
        let ratio = engine_sr as f64 / ir_sr as f64;
        let mut ch: [Vec<f32>; 2] = [resample_cubic(left, ratio), resample_cubic(right, ratio)];
        for c in ch.iter_mut() { for v in c.iter_mut() { if !v.is_finite() { *v = 0.0; } } }

        if trim_lead && !normalize {
            // drop the silent run-in (measurement latency); one shared offset so the stereo image is untouched
            let peak = ch.iter().flat_map(|c| c.iter()).fold(0.0f32, |m, v| m.max(v.abs()));
            if peak > 0.0 {
                let thr = peak * 0.01;
                let first = ch.iter().map(|c| c.iter().position(|v| v.abs() >= thr).unwrap_or(c.len())).min().unwrap_or(0);
                if first > 0 && first < ch[0].len().min(ch[1].len()) { for c in ch.iter_mut() { c.drain(0..first.min(c.len())); } }
            }
        }
        let cap = ((max_ms as f64 / 1000.0).min(MAX_IR_SECONDS) * engine_sr as f64).round().max(16.0) as usize;
        for c in ch.iter_mut() {
            if c.len() > cap {
                c.truncate(cap);
                // short fade-out only on a truncated tail: avoids a click-shaped comb in the response
                let n = c.len(); let f = (n / 16).min(2048);
                for i in 0..f { let g = 0.5 - 0.5 * (PI * i as f32 / f as f32).cos(); c[n - 1 - i] *= g; }
            }
        }
        if normalize {
            let total: f64 = ch.iter().map(|c| c.len() as f64).sum();
            let ss: f64 = ch.iter().flat_map(|c| c.iter()).map(|v| (*v as f64) * (*v as f64)).sum();
            let power = (ss / total.max(1.0)).sqrt();
            if power > 1e-12 {
                // same calibration idea as the Web Audio ConvolverNode so both builds sound equally loud
                let scale = (0.00125 / power * (44100.0 / engine_sr as f64)) as f32;
                for c in ch.iter_mut() { for v in c.iter_mut() { *v *= scale; } }
            }
        }
        let len = ch[0].len().max(ch[1].len());
        if len == 0 { return None; }
        let parts = (len + B - 1) / B;
        let fft = Fft::new();
        let mut h: [Vec<f32>; 2] = [vec![0.0; parts * 2 * K], vec![0.0; parts * 2 * K]];
        let mut re = [0.0f32; N];
        let mut im = [0.0f32; N];
        for c in 0..2 {
            for p in 0..parts {
                re.fill(0.0); im.fill(0.0);
                let s = p * B;
                for i in 0..B { if let Some(v) = ch[c].get(s + i) { re[i] = *v; } }
                fft.run(&mut re, &mut im, false);
                let base = p * 2 * K;
                h[c][base..base + K].copy_from_slice(&re[..K]);
                h[c][base + K..base + 2 * K].copy_from_slice(&im[..K]);
            }
        }
        Some(IrKernel { parts, h, length_samples: len })
    }
}

pub struct Convolver {
    fft: Fft,
    kernel: IrKernel,
    fdl: [Vec<f32>; 2],
    head: usize,
    prev_in: [[f32; B]; 2],
    cur_in: [[f32; B]; 2],
    out: [[f32; B]; 2],
    in_pos: usize,
    re: [f32; N],
    im: [f32; N],
    acc_re: [f32; K],
    acc_im: [f32; K],
    /// 0 = fully dry (undelayed), 1 = fully convolved path
    pub gain: f32,
}

impl Convolver {
    pub fn new(kernel: IrKernel) -> Self {
        let parts = kernel.parts;
        Convolver {
            fft: Fft::new(),
            fdl: [vec![0.0; parts * 2 * K], vec![0.0; parts * 2 * K]],
            kernel, head: 0,
            prev_in: [[0.0; B]; 2], cur_in: [[0.0; B]; 2], out: [[0.0; B]; 2], in_pos: 0,
            re: [0.0; N], im: [0.0; N], acc_re: [0.0; K], acc_im: [0.0; K], gain: 0.0,
        }
    }

    pub fn latency(&self) -> usize { B }

    /// Clear all history (called before the convolver becomes audible again after being idle).
    pub fn reset(&mut self) {
        for c in 0..2 { self.fdl[c].fill(0.0); self.prev_in[c] = [0.0; B]; self.cur_in[c] = [0.0; B]; self.out[c] = [0.0; B]; }
        self.in_pos = 0; self.head = 0;
    }

    fn run_block(&mut self) {
        let parts = self.kernel.parts;
        self.head = if self.head == 0 { parts - 1 } else { self.head - 1 };
        for c in 0..2 {
            self.re[..B].copy_from_slice(&self.prev_in[c]);
            self.re[B..].copy_from_slice(&self.cur_in[c]);
            self.im.fill(0.0);
            self.fft.run(&mut self.re, &mut self.im, false);
            let slot = self.head * 2 * K;
            self.fdl[c][slot..slot + K].copy_from_slice(&self.re[..K]);
            self.fdl[c][slot + K..slot + 2 * K].copy_from_slice(&self.im[..K]);

            self.acc_re.fill(0.0); self.acc_im.fill(0.0);
            let h = &self.kernel.h[c];
            let fdl = &self.fdl[c];
            for p in 0..parts {
                let hs = p * 2 * K;
                let mut fi = self.head + p; if fi >= parts { fi -= parts; }
                let fs = fi * 2 * K;
                let (hr, hi) = (&h[hs..hs + K], &h[hs + K..hs + 2 * K]);
                let (xr, xi) = (&fdl[fs..fs + K], &fdl[fs + K..fs + 2 * K]);
                for k in 0..K {
                    self.acc_re[k] += xr[k] * hr[k] - xi[k] * hi[k];
                    self.acc_im[k] += xr[k] * hi[k] + xi[k] * hr[k];
                }
            }
            // rebuild the full Hermitian spectrum for a complex inverse FFT
            self.re[..K].copy_from_slice(&self.acc_re);
            self.im[..K].copy_from_slice(&self.acc_im);
            for k in 1..N / 2 { self.re[N - k] = self.acc_re[k]; self.im[N - k] = -self.acc_im[k]; }
            self.fft.run(&mut self.re, &mut self.im, true);
            let inv = 1.0 / N as f32;
            for i in 0..B { self.out[c][i] = self.re[B + i] * inv; }
            self.prev_in[c] = self.cur_in[c];
        }
    }

    /// Process an interleaved stereo block in place.
    /// `target`: 1.0 = convolved path (dry/wet by `mix`, wet scaled by `wet_gain`), 0.0 = plain undelayed dry.
    pub fn process(&mut self, buf: &mut [f32], frames: usize, target: f32, mix: f32, wet_gain: f32, ramp: f32) {
        for f in 0..frames {
            let l = buf[2 * f]; let r = buf[2 * f + 1];
            let (dl, dr) = (self.prev_in[0][self.in_pos], self.prev_in[1][self.in_pos]); // dry delayed by B
            let (wl, wr) = (self.out[0][self.in_pos], self.out[1][self.in_pos]);
            self.cur_in[0][self.in_pos] = l; self.cur_in[1][self.in_pos] = r;
            self.in_pos += 1;
            if self.in_pos == B { self.run_block(); self.in_pos = 0; }
            self.gain += (target - self.gain) * ramp;
            let g = self.gain;
            let pl = dl * (1.0 - mix) + wl * mix * wet_gain;
            let pr = dr * (1.0 - mix) + wr * mix * wet_gain;
            buf[2 * f] = l + (pl - l) * g;
            buf[2 * f + 1] = r + (pr - r) * g;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn lcg(seed: &mut u64) -> f32 { *seed = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407); ((*seed >> 33) as f32 / 2147483648.0) - 1.0 }

    #[test]
    fn matches_direct_convolution_with_latency() {
        let mut s = 7u64;
        let irl: Vec<f32> = (0..3100).map(|i| lcg(&mut s) * (-(i as f32) / 900.0).exp()).collect();
        let irr: Vec<f32> = (0..2500).map(|i| lcg(&mut s) * (-(i as f32) / 700.0).exp()).collect();
        let k = IrKernel::build(&irl, &irr, 48000, 48000, 4000, false, false).unwrap();
        let mut c = Convolver::new(k);
        c.gain = 1.0;
        let n = 12000usize;
        let xl: Vec<f32> = (0..n).map(|_| lcg(&mut s) * 0.5).collect();
        let xr: Vec<f32> = (0..n).map(|_| lcg(&mut s) * 0.5).collect();
        let mut buf: Vec<f32> = (0..n).flat_map(|i| [xl[i], xr[i]]).collect();
        // irregular block sizes
        let mut pos = 0; let sizes = [1usize, 7, 300, 513, 1024, 64, 2000];
        let mut si = 0;
        while pos < n { let m = sizes[si % sizes.len()].min(n - pos); si += 1;
            c.process(&mut buf[2 * pos..2 * (pos + m)], m, 1.0, 1.0, 1.0, 0.0); pos += m; }
        let mut worst = 0.0f32;
        for i in B..n {
            let t = i - B;
            let (mut dl, mut dr) = (0.0f32, 0.0f32);
            for j in 0..irl.len().min(t + 1) { dl += irl[j] * xl[t - j]; }
            for j in 0..irr.len().min(t + 1) { dr += irr[j] * xr[t - j]; }
            worst = worst.max((buf[2 * i] - dl).abs()).max((buf[2 * i + 1] - dr).abs());
        }
        assert!(worst < 2e-3, "max error vs direct convolution = {worst}");
    }

    #[test]
    fn delta_ir_is_a_pure_delay_and_mix_zero_is_delayed_dry() {
        let k = IrKernel::build(&[1.0], &[1.0], 48000, 48000, 1000, false, false).unwrap();
        let mut c = Convolver::new(k);
        c.gain = 1.0;
        let mut s = 3u64;
        let x: Vec<f32> = (0..4096).flat_map(|_| { let v = lcg(&mut s) * 0.4; [v, -v] }).collect();
        let mut y = x.clone();
        c.process(&mut y, 4096, 1.0, 1.0, 1.0, 0.0);
        for i in B..4096 { assert!((y[2 * i] - x[2 * (i - B)]).abs() < 1e-4 && (y[2 * i + 1] - x[2 * (i - B) + 1]).abs() < 1e-4); }
        let mut y2 = x.clone();
        let mut c2 = Convolver::new(IrKernel::build(&[0.3, 0.2], &[0.3, 0.2], 48000, 48000, 1000, false, false).unwrap());
        c2.gain = 1.0;
        c2.process(&mut y2, 4096, 1.0, 0.0, 1.0, 0.0);
        for i in B..4096 { assert!((y2[2 * i] - x[2 * (i - B)]).abs() < 1e-6); }
    }

    #[test]
    fn target_zero_is_transparent_and_ramp_is_smooth() {
        let k = IrKernel::build(&[1.0], &[1.0], 48000, 48000, 1000, false, false).unwrap();
        let mut c = Convolver::new(k);
        let x: Vec<f32> = (0..2048).flat_map(|i| { let v = (i as f32 * 0.05).sin() * 0.5; [v, v] }).collect();
        let mut y = x.clone();
        c.process(&mut y, 2048, 0.0, 1.0, 1.0, 0.002);
        assert!(y.iter().zip(x.iter()).all(|(a, b)| a == b), "inactive convolver must be bit-transparent");
    }

    #[test]
    fn resampling_and_length_cap() {
        let ir: Vec<f32> = (0..44100 * 6).map(|i| if i == 0 { 1.0 } else { 0.0001 }).collect();
        let k = IrKernel::build(&ir, &ir, 44100, 48000, 10000, false, false).unwrap();
        assert!(k.length_samples <= (MAX_IR_SECONDS * 48000.0) as usize);
    }

    #[test]
    fn four_second_ir_is_cheap_enough() {
        let mut s = 11u64;
        let ir: Vec<f32> = (0..48000 * 4).map(|i| lcg(&mut s) * (-(i as f32) / 20000.0).exp() * 0.1).collect();
        let k = IrKernel::build(&ir, &ir, 48000, 48000, 4000, false, false).unwrap();
        let mut c = Convolver::new(k);
        c.gain = 1.0;
        let mut buf = vec![0.1f32; 2 * 4096];
        let t0 = std::time::Instant::now();
        for _ in 0..50 { c.process(&mut buf, 4096, 1.0, 1.0, 1.0, 0.0); }
        let per_ms = t0.elapsed().as_secs_f64() * 1000.0 / (50.0 * 4096.0 / 48.0);
        eprintln!("4 s IR: {:.3} ms of CPU per 1 ms of audio (host, release)", per_ms);
        assert!(per_ms < 0.5);
    }
}
