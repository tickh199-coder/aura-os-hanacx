package com.hanacx.aura.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.hanacx.aura.model.DspConfig
import com.hanacx.aura.model.PeqMath
import com.hanacx.aura.ui.DiagLog
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * "System effect mode": instead of capturing another app's audio and replaying it (which always gives an echo,
 * because the source keeps playing too), attach an Android DynamicsProcessing effect to that app's own audio
 * session. The app's sound is then tuned in place: no copy, no delay.
 *
 * Players that follow the Android equaliser convention broadcast ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION with their
 * session id (Spotify, YouTube Music, Poweramp, VLC and most music players do; browsers and some video apps do not).
 *
 * Limits, on purpose: only tone/PEQ (as a 32-band graphic EQ approximation of our exact response), a pre-gain and a
 * limiter. Reverb, stereo width, exciter etc. need our own engine, i.e. capture mode.
 */
object SystemEffectHost {
    const val BANDS = 32

    val enabled = mutableStateOf(false)
    val status = mutableStateOf("ปิดอยู่")
    val sessions = mutableStateListOf<String>()

    private val live = HashMap<Int, DynamicsProcessing>()
    private val owner = HashMap<Int, String>()
    private var receiver: BroadcastReceiver? = null
    private var lastDsp = DspConfig()
    private val lock = Any()

    fun start(ctx: Context) {
        if (receiver != null) { enabled.value = true; return }
        val app = ctx.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { handle(app, i) }
        }
        val f = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        try {
            ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_EXPORTED)
            receiver = r
            enabled.value = true
            status.value = "รอแอปอื่นเริ่มเล่นเสียง… (เปิดเพลงในแอปอื่นได้เลย)"
            DiagLog.log("SYSFX", "started, waiting for audio sessions")
        } catch (t: Throwable) {
            enabled.value = false
            status.value = "เปิดไม่สำเร็จ: ${t.message}"
            DiagLog.log("SYSFX", "start failed: ${t.message}")
        }
    }

    fun stop() {
        val app = appCtx
        synchronized(lock) {
            live.values.forEach { runCatching { it.enabled = false; it.release() } }
            live.clear(); owner.clear()
        }
        sessions.clear()
        receiver?.let { r -> runCatching { app?.unregisterReceiver(r) } }
        receiver = null
        enabled.value = false
        status.value = "ปิดอยู่"
        DiagLog.log("SYSFX", "stopped")
    }

    @Volatile private var appCtx: Context? = null

    private fun handle(ctx: Context, i: Intent) {
        appCtx = ctx
        val sid = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
        val pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: "?"
        if (sid <= 0 || pkg == ctx.packageName) return
        if (i.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION) attach(sid, pkg) else detach(sid)
    }

    private fun refreshList() {
        sessions.clear()
        synchronized(lock) { owner.forEach { (sid, pkg) -> sessions.add("$pkg  (session $sid)") } }
        status.value = if (sessions.isEmpty()) "รอแอปอื่นเริ่มเล่นเสียง… (เปิดเพลงในแอปอื่นได้เลย)" else "กำลังปรับเสียงให้ ${sessions.size} แอป"
    }

    private fun attach(sid: Int, pkg: String) {
        synchronized(lock) { if (live.containsKey(sid)) return }
        try {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                true, BANDS, false, 0, false, 0, true
            ).build()
            val dp = DynamicsProcessing(0, sid, cfg)
            apply(dp, lastDsp)
            dp.enabled = true
            synchronized(lock) { live[sid] = dp; owner[sid] = pkg }
            DiagLog.log("SYSFX", "attached to $pkg session $sid")
        } catch (t: Throwable) {
            status.value = "ผูกกับ $pkg ไม่ได้: ${t.javaClass.simpleName} ${t.message ?: ""}"
            DiagLog.log("SYSFX", "attach $pkg failed: ${t.javaClass.simpleName} ${t.message}")
            return
        }
        refreshList()
    }

    private fun detach(sid: Int) {
        synchronized(lock) {
            live.remove(sid)?.let { runCatching { it.enabled = false; it.release() } }
            owner.remove(sid)
        }
        DiagLog.log("SYSFX", "session $sid closed")
        refreshList()
    }

    /** Push the current tuning into every attached session (cheap: ~35 binder calls each). */
    fun update(d: DspConfig) {
        lastDsp = d
        if (!enabled.value) return
        val snapshot = synchronized(lock) { live.entries.toList() }
        for ((sid, dp) in snapshot) {
            try { apply(dp, d) } catch (t: Throwable) {
                DiagLog.log("SYSFX", "update session $sid failed: ${t.message}")
                detach(sid)
            }
        }
    }

    private fun apply(dp: DynamicsProcessing, d: DspConfig) {
        val fs = 48000.0
        val chain = if (d.bypass) emptyList() else PeqMath.chain(d, fs)
        var lo = 20.0
        for (i in 0 until BANDS) {
            val hi = 20.0 * 1000.0.pow((i + 1) / BANDS.toDouble())
            val mid = sqrt(lo * hi)
            var g = 0.0
            for (c in chain) g += PeqMath.magDb(c, mid, fs)
            dp.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, hi.toFloat(), g.coerceIn(-15.0, 15.0).toFloat()))
            lo = hi
        }
        val pre = when {
            d.bypass -> 0f
            d.autoPreampOn -> PeqMath.autoPreampDb(d, fs)
            else -> d.manualTrimDb
        }
        dp.setInputGainAllChannelsTo(pre)
        dp.setLimiterAllChannelsTo(
            DynamicsProcessing.Limiter(true, d.limiterOn && !d.bypass, 0, 1f, 80f, 10f, d.limiterCeilDb.coerceAtMost(-0.5f), 0f)
        )
    }
}
