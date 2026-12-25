package com.hanacx.aura.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact magnitude response of the Rust engine's tone + PEQ chain, computed on the UI side.
 *
 * Mirrors `Biquad64::set` / `mag_db` and `HanacxEngine::update_params` in rust/hanacx_dsp/src/lib.rs
 * (RBJ cookbook biquads; shelf beta = 2*sqrt(A)*alpha, so Q = 0.7071 is the Web Audio / S = 1 shelf).
 * Rendering it here instead of reading 32 audio-thread samples gives a smooth log-spaced curve with
 * enough points for narrow Q, and it stays correct while the engine is idle or paused.
 */
object PeqMath {
    private const val SQRT_HALF = 0.7071067811865476

    /** Returns normalised [b0, b1, b2, a1, a2]. */
    fun coefficients(type: Int, fcIn: Double, gainDb: Double, qIn: Double, fs: Double): DoubleArray {
        val f = fcIn.coerceIn(15.0, fs * 0.48)
        val q = qIn.coerceIn(0.1, 18.0)
        val w0 = 2.0 * PI * f / fs
        val cw = cos(w0)
        val sw = sin(w0)
        val a = 10.0.pow(gainDb / 40.0)
        val alpha = sw / (2.0 * q)
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (type) {
            1 -> {
                val beta = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1) - (a - 1) * cw + beta)
                b1 = 2 * a * ((a - 1) - (a + 1) * cw)
                b2 = a * ((a + 1) - (a - 1) * cw - beta)
                a0 = (a + 1) + (a - 1) * cw + beta
                a1 = -2 * ((a - 1) + (a + 1) * cw)
                a2 = (a + 1) + (a - 1) * cw - beta
            }
            2 -> {
                val beta = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1) + (a - 1) * cw + beta)
                b1 = -2 * a * ((a - 1) + (a + 1) * cw)
                b2 = a * ((a + 1) + (a - 1) * cw - beta)
                a0 = (a + 1) - (a - 1) * cw + beta
                a1 = 2 * ((a - 1) - (a + 1) * cw)
                a2 = (a + 1) - (a - 1) * cw - beta
            }
            3 -> { b0 = (1 - cw) * 0.5; b1 = 1 - cw; b2 = (1 - cw) * 0.5; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            4 -> { b0 = (1 + cw) * 0.5; b1 = -(1 + cw); b2 = (1 + cw) * 0.5; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            5 -> { b0 = 1 - alpha; b1 = -2 * cw; b2 = 1 + alpha; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            6 -> { b0 = alpha; b1 = 0.0; b2 = -alpha; a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha }
            else -> {
                if (abs(gainDb) < 0.01) return doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0)
                b0 = 1 + alpha * a; b1 = -2 * cw; b2 = 1 - alpha * a
                a0 = 1 + alpha / a; a1 = -2 * cw; a2 = 1 - alpha / a
            }
        }
        return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    fun magDb(c: DoubleArray, freqHz: Double, fs: Double): Double {
        val w = 2.0 * PI * freqHz.coerceIn(10.0, fs * 0.49) / fs
        val cw = cos(w); val sw = sin(w)
        val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = c[0] + c[1] * cw + c[2] * c2
        val ni = -(c[1] * sw + c[2] * s2)
        val dr = 1.0 + c[3] * cw + c[4] * c2
        val di = -(c[3] * sw + c[4] * s2)
        return 10.0 * log10((nr * nr + ni * ni) / max(dr * dr + di * di, 1e-18))
    }

    /** The filters the engine runs for the tone controls and enabled PEQ bands, in engine order. */
    fun chain(dsp: DspConfig, fs: Double): List<DoubleArray> {
        val out = ArrayList<DoubleArray>(40)
        out += coefficients(0, 280.0, -abs(dsp.mudCutDb.toDouble()), 1.65, fs)
        out += coefficients(1, dsp.bassFreq.toDouble(), dsp.bassDb + dsp.bassEnhancePct / 100.0 * 3.5, SQRT_HALF, fs)
        out += coefficients(0, 1000.0, dsp.midDb.toDouble(), 1.1, fs)
        out += coefficients(2, 10000.0, dsp.trebleDb.toDouble(), SQRT_HALF, fs)
        out += coefficients(0, 2800.0, dsp.clarityDb.toDouble(), 1.25, fs)
        for (b in dsp.peqBands.take(32)) {
            if (b.enabled) out += coefficients(b.type, b.fc.toDouble(), b.gainDb.toDouble(), b.q.toDouble(), fs)
        }
        return out
    }

    /** Total response in dB at [points] log-spaced frequencies from 20 Hz to 20 kHz. */
    fun response(dsp: DspConfig, points: Int = 192, fs: Double = 48000.0): FloatArray {
        val filters = chain(dsp, fs)
        val n = max(2, points)
        val lmin = log10(20.0); val lmax = log10(20000.0)
        return FloatArray(n) { i ->
            val f = 10.0.pow(lmin + (i.toDouble() / (n - 1)) * (lmax - lmin))
            var g = 0.0
            for (c in filters) g += magDb(c, f, fs)
            g.toFloat()
        }
    }

    /** Response of a single band alone (used to draw the selected band's own curve). */
    fun bandResponse(b: PeqBand, points: Int = 192, fs: Double = 48000.0): FloatArray {
        val c = coefficients(b.type, b.fc.toDouble(), b.gainDb.toDouble(), b.q.toDouble(), fs)
        val n = max(2, points)
        val lmin = log10(20.0); val lmax = log10(20000.0)
        return FloatArray(n) { i -> magDb(c, 10.0.pow(lmin + (i.toDouble() / (n - 1)) * (lmax - lmin)), fs).toFloat() }
    }

    /** Phase of one biquad in degrees at [freqHz]. */
    fun phaseDeg(c: DoubleArray, freqHz: Double, fs: Double): Double {
        val w = 2.0 * PI * freqHz.coerceIn(10.0, fs * 0.49) / fs
        val cw = cos(w); val sw = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = c[0] + c[1] * cw + c[2] * c2
        val ni = -(c[1] * sw + c[2] * s2)
        val dr = 1.0 + c[3] * cw + c[4] * c2
        val di = -(c[3] * sw + c[4] * s2)
        return Math.toDegrees(kotlin.math.atan2(ni, nr) - kotlin.math.atan2(di, dr))
    }

    /** Total phase response (minimum-phase / "natural phase") of the chain, wrapped to ±180°. */
    fun phaseResponse(dsp: DspConfig, points: Int = 160, fs: Double = 48000.0): FloatArray {
        val filters = chain(dsp, fs)
        val n = max(2, points)
        val lmin = log10(20.0); val lmax = log10(20000.0)
        return FloatArray(n) { i ->
            val f = 10.0.pow(lmin + (i.toDouble() / (n - 1)) * (lmax - lmin))
            var p = 0.0
            for (c in filters) p += phaseDeg(c, f, fs)
            p = ((p + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            p.toFloat()
        }
    }

    /** Auto-preamp the engine would apply (same rule as the Rust core): "safe" = minus the highest boost (cap 18 dB); "balanced" = minus the boost
     *  weighted by typical music energy, never less than 6 dB under the worst peak. */
    fun autoPreampDb(dsp: DspConfig, fs: Double = 48000.0): Float {
        val r = response(dsp, 49, fs)
        val peak = r.maxOrNull() ?: 0f
        var cut = peak
        if (dsp.autoPreampBalanced) {
            var sw = 0.0; var sp = 0.0
            val lmin = Math.log10(20.0); val lmax = Math.log10(20000.0)
            for (i in r.indices) {
                val f = Math.pow(10.0, lmin + i.toDouble() / (r.size - 1) * (lmax - lmin))
                val w = if (f < 40.0) (f / 40.0) * (f / 40.0) else if (f > 4000.0) (4000.0 / f) * (4000.0 / f) else 1.0
                sw += w; sp += w * Math.pow(10.0, r[i] / 10.0)
            }
            val rms = (10.0 * Math.log10(sp / sw)).toFloat()
            cut = maxOf(rms, peak - 6f, 0f)
        }
        return if (cut > 0.05f) -min(cut, 18f) else 0f
    }
}

/** Latest pre-DSP spectrum (32 bands = analyser bands 1,3,5…63, same scale and tilt as the post spectrum). */
@Suppress("UNUSED_IMPORT")
object LiveSpectrum {
    var pre: FloatArray by androidx.compose.runtime.mutableStateOf(FloatArray(32))
}
