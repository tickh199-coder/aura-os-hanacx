package com.hanacx.aura.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateOf
import com.hanacx.aura.ui.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Hi-Res Direct: every DSP stage is bypassed, the hardware stream is opened at the track's own sample rate, and on a
 * USB DAC (Android 14+) the system is asked for a bit-perfect mixer so it neither mixes nor resamples our stream.
 *
 * Without a USB DAC (or below Android 14) it still skips the DSP and opens the stream at the file's rate, but the
 * platform may resample after us — the status line says which of the two is actually happening.
 */
object HiResDirect {
    val enabled = mutableStateOf(false)
    val status = mutableStateOf("ปิดอยู่")
    val bitPerfect = mutableStateOf(false)

    private const val PREFS = "hx_direct"
    private var appCtx: Context? = null
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var curRate = 0
    private var lastSrc = 0
    private var bpDevice: AudioDeviceInfo? = null
    private var deviceCb: AudioDeviceCallback? = null

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        enabled.value = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", false)
        if (enabled.value) status.value = "เปิดอยู่ · รอเพลงเริ่มเล่นเพื่อตั้งเรทตามไฟล์"
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val cb = object : AudioDeviceCallback() {
            // A DAC being plugged in or out changes which device the bit-perfect request must target.
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { reapply() }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { reapply() }
        }
        deviceCb = cb
        am.registerAudioDeviceCallback(cb, null)
    }

    fun setEnabled(on: Boolean) {
        enabled.value = on
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("on", on)?.apply()
        scope.launch {
            if (on) {
                if (lastSrc > 0) applyRate(lastSrc) else status.value = "เปิดอยู่ · รอเพลงเริ่มเล่นเพื่อตั้งเรทตามไฟล์"
            } else {
                release()
            }
        }
    }

    /** Called by the decoder whenever a source starts or reports its real output rate. */
    fun onSourceRate(sr: Int) {
        if (sr < 8000) return
        lastSrc = sr
        if (!enabled.value || sr == curRate) return
        applyRate(sr)
    }

    private fun reapply() {
        if (!enabled.value || lastSrc <= 0) return
        scope.launch { applyRate(lastSrc) }
    }

    private fun applyRate(sr: Int): Unit = synchronized(lock) {
        val ctx = appCtx ?: return@synchronized
        val am = ctx.getSystemService(AudioManager::class.java) ?: return@synchronized
        val dev = usbOutput(am)
        var rate = sr
        var fmt = 0
        var bp = false
        var why = ""
        if (dev == null) {
            why = "ไม่ได้ต่อ USB DAC — ข้าม DSP และเปิดสตรีมที่เรทของไฟล์ แต่ Android อาจรีแซมเปิลเองหลังแอป"
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            why = "ขอ Bit-Perfect ได้เฉพาะ Android 14 ขึ้นไป"
        } else {
            val pick = runCatching { requestBitPerfect(am, dev, sr) }.getOrNull()
            if (pick == null) {
                why = "DAC นี้ไม่รองรับโหมด Bit-Perfect ของระบบ หรือระบบปฏิเสธคำขอ"
            } else {
                rate = pick.first; fmt = pick.second; bp = true; bpDevice = dev
            }
        }
        val hw = NativeAudioBridge.startEngineEx(rate, fmt)
        curRate = if (hw > 0) hw else rate
        val actFmt = NativeAudioBridge.outputFormat()
        val info = FloatArray(12)
        val ok = NativeAudioBridge.readEngineInfo(info)
        val excl = ok && info[3] > 0.5f
        val fmtName = when (actFmt) { 1 -> "16-bit"; 2 -> "24-bit"; 3 -> "32-bit"; else -> "float32" }
        val matched = bp && hw == rate && actFmt == fmt
        bitPerfect.value = matched
        status.value = buildString {
            append(if (matched) "BIT-PERFECT" else "DIRECT")
            append(" · ${if (hw > 0) hw else rate} Hz · $fmtName")
            if (excl) append(" · Exclusive")
            if (hw > 0 && hw != sr) append(" · รีแซมเปิล $sr→$hw Hz")
            if (bp && !matched) append(" · ระบบอาจไม่ยอมใช้ฟอร์แมตนี้")
            if (why.isNotEmpty()) append("\n$why")
            dev?.productName?.toString()?.takeIf { it.isNotBlank() }?.let { append("\nอุปกรณ์: $it") }
        }
        DiagLog.log("DIRECT", status.value.replace('\n', ' '))
    }

    /** Returns (mixer rate, native format code) when the system accepted a bit-perfect mixer for [dev]. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun requestBitPerfect(am: AudioManager, dev: AudioDeviceInfo, sr: Int): Pair<Int, Int>? {
        fun code(enc: Int) = when (enc) {
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 2
            AudioFormat.ENCODING_PCM_32BIT -> 3
            AudioFormat.ENCODING_PCM_16BIT -> 1
            AudioFormat.ENCODING_PCM_FLOAT -> 0
            else -> -1
        }
        // 24-bit is lossless for every source we decode and every DAC takes it; then 32, 16, float.
        fun pref(c: Int) = when (c) { 2 -> 0; 3 -> 1; 1 -> 2; else -> 3 }
        val cands = am.getSupportedMixerAttributes(dev)
            .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT && code(it.format.encoding) >= 0 }
        if (cands.isEmpty()) return null
        val best = cands.minWithOrNull(
            compareBy<AudioMixerAttributes>(
                { val r = it.format.sampleRate; if (r == sr) 0 else if (r % sr == 0) 1 else 2 },
                { val r = it.format.sampleRate; if (r == sr) 0 else if (r % sr == 0) r else -r },
                { pref(code(it.format.encoding)) }
            )
        ) ?: return null
        if (!am.setPreferredMixerAttributes(attrs, dev, best)) return null
        return best.format.sampleRate to code(best.format.encoding)
    }

    private fun release(): Unit = synchronized(lock) {
        val ctx = appCtx ?: return@synchronized
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            bpDevice?.let { runCatching { am.clearPreferredMixerAttributes(attrs, it) } }
        }
        bpDevice = null
        bitPerfect.value = false
        val def = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        NativeAudioBridge.startEngineEx(def, 0)
        curRate = def
        status.value = "ปิดอยู่"
        DiagLog.log("DIRECT", "off — engine back to $def Hz float")
    }

    private fun usbOutput(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
}
