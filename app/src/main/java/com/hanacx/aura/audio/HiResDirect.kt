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
    /** Short badge for the signal path (BIT-PERFECT / DIRECT / CONVERTED / BLUETOOTH / DSP) and the plain-language reason behind it. */
    /** Automatic mode (default): Direct switches itself on while a USB DAC is connected and off otherwise; flipping the manual switch turns this off. */
    val autoMode = mutableStateOf(true)
    val badge = mutableStateOf("DSP")
    val badgeReason = mutableStateOf("")
    /** With a USB DAC plugged in and Direct off: open the engine at the file's own rate (up to 96 kHz) instead of the phone's 48 kHz. */
    val matchUsbRate = mutableStateOf(true)
    private var matchedRate = 0

    private const val PREFS = "hx_direct"
    private var appCtx: Context? = null
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var curRate = 0
    private var lastSrc = 0
    private var bpDevice: AudioDeviceInfo? = null
    private var deviceCb: AudioDeviceCallback? = null
    /** Everything known about the USB DAC and why a bit-perfect request was or was not accepted (goes into the diagnostics report). */
    @Volatile var detail: String = "(ยังไม่ได้ตรวจ)"

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        enabled.value = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", false)
        matchUsbRate.value = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("match_usb", true)
        autoMode.value = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto", true)
        if (autoMode.value) {
            val amA = ctx.getSystemService(AudioManager::class.java)
            enabled.value = amA != null && usbOutput(amA) != null
        }
        if (enabled.value) status.value = "เปิดอยู่ · รอเพลงเริ่มเล่นเพื่อตั้งเรทตามไฟล์"
        if (enabled.value) scope.launch { UsbDirect.probe() }     // learn the DAC's top rate so the first DSD file can already use it
        updateDsdLimit()
        refreshIdleBadge()
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val cb = object : AudioDeviceCallback() {
            // A DAC being plugged in or out changes which device the bit-perfect request must target.
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { reapply() }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { reapply() }
        }
        deviceCb = cb
        am.registerAudioDeviceCallback(cb, null)
    }

    private fun btOutput(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }

    /** Badge for the cases where Direct is not (or cannot be) in charge. */
    private fun refreshIdleBadge() {
        val am = appCtx?.getSystemService(AudioManager::class.java) ?: return
        val bt = btOutput(am) != null
        val usb = usbOutput(am) != null
        if (bt && !usb) { badge.value = "BLUETOOTH"; badgeReason.value = "บลูทูธต้องบีบอัดด้วยโคเดกก่อนส่ง จึงไม่ใช่ Bit-Perfect (ใช้เรท 48 kHz ปกติ)"; return }
        if (enabled.value) return
        badge.value = "DSP"
        badgeReason.value = if (usb) "Direct ปิดอยู่ — เสียงผ่าน EQ/เอฟเฟกต์ของแอปแล้วถึง DAC" else "Direct ปิดอยู่ — เสียงผ่าน EQ/เอฟเฟกต์ของแอป"
    }

    /** DSD128/256 are converted as high as the USB DAC accepts (only while Direct is on); otherwise the classic 176.4/192 kHz ceiling. */
    fun updateDsdLimit() {
        val lim = if (enabled.value && UsbDirect.findDevice() != null && UsbDirect.maxRate > 0) UsbDirect.maxRate.coerceIn(176400, 768000) else 192000
        NativeDecoder.setDsdMaxRate(lim)
        DiagLog.log("DSD", "PCM conversion ceiling $lim Hz")
    }

    fun setMatchUsbRate(on: Boolean) {
        matchUsbRate.value = on
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("match_usb", on)?.apply()
        scope.launch { if (!enabled.value) { if (on && lastSrc > 0) matchUsb(lastSrc) else restoreDefaultRate() } }
    }

    /** 176.4 -> 88.2, 192 -> 96 ...: the DSP chain is too heavy to run at 4x rates, and it still keeps the file's rate family. */
    private fun capRate(sr: Int): Int {
        var r = sr
        while (r > 96000) r /= 2
        return if (r < 44100) 48000 else r
    }

    private fun matchUsb(sr: Int): Unit = synchronized(lock) {
        val ctx = appCtx ?: return@synchronized
        val am = ctx.getSystemService(AudioManager::class.java) ?: return@synchronized
        if (usbOutput(am) == null) { restoreDefaultRate(); return@synchronized }
        val target = capRate(sr)
        if (target == matchedRate) return@synchronized
        UsbDirect.stop()
        val hw = NativeAudioBridge.startEngineEx(target, 0)
        matchedRate = if (hw > 0) hw else target
        curRate = matchedRate
        DiagLog.log("USBRATE", "USB DAC: engine ${matchedRate} Hz (file $sr Hz)")
    }

    private fun restoreDefaultRate(): Unit = synchronized(lock) {
        if (matchedRate == 0) return@synchronized
        val am = appCtx?.getSystemService(AudioManager::class.java)
        val def = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        UsbDirect.stop()
        NativeAudioBridge.startEngineEx(def, 0)
        curRate = def; matchedRate = 0
        DiagLog.log("USBRATE", "engine back to $def Hz")
    }

    fun setAutoMode(on: Boolean) {
        autoMode.value = on
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("auto", on)?.apply()
        if (on) applyAuto() else refreshIdleBadge()
    }

    /** Auto mode: Direct follows the USB DAC. */
    private fun applyAuto() {
        if (!autoMode.value) return
        val am = appCtx?.getSystemService(AudioManager::class.java) ?: return
        val want = usbOutput(am) != null
        if (want != enabled.value) {
            DiagLog.log("DIRECT", "auto: USB DAC ${if (want) "connected" else "gone"} → Direct ${if (want) "on" else "off"}")
            applyEnabled(want, persist = false)
        }
    }

    /** Manual switch: takes the app out of automatic mode. */
    fun setEnabled(on: Boolean) {
        autoMode.value = false
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("auto", false)?.apply()
        applyEnabled(on, persist = true)
    }

    private fun applyEnabled(on: Boolean, persist: Boolean) {
        enabled.value = on
        if (persist) appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("on", on)?.apply()
        updateDsdLimit()
        scope.launch {
            if (on) {
                UsbDirect.probe()     // reads the DAC's descriptors and asks for USB permission up front (no-op without a USB DAC)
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
        if (!enabled.value) { if (matchUsbRate.value) matchUsb(sr); return }
        matchedRate = 0
        if (sr == curRate) return
        applyRate(sr)
    }

    /** The own-driver USB stream ended by itself (DAC unplugged): reopen on the normal path. */
    fun onUsbLost() { scope.launch { UsbDirect.stop(); if (enabled.value && lastSrc > 0) applyRate(lastSrc) } }

    private fun reapply() {
        applyAuto()
        refreshIdleBadge()
        if (enabled.value) UsbDirect.probe() else UsbDirect.maxRate = 0
        updateDsdLimit()
        if (!enabled.value) {
            if (lastSrc > 0 && matchUsbRate.value) scope.launch { matchedRate = 0; matchUsb(lastSrc) }
            return
        }
        if (lastSrc <= 0) return
        scope.launch { applyRate(lastSrc) }
    }

    private fun applyRate(sr: Int): Unit = synchronized(lock) {
        val ctx = appCtx ?: return@synchronized
        val am = ctx.getSystemService(AudioManager::class.java) ?: return@synchronized
        // Own USB driver first (bit-perfect by construction); anything that goes wrong falls through to the Android path below.
        if (UsbDirect.enabled.value) {
            val uh = UsbDirect.start(sr)
            if (uh > 0) {
                curRate = uh
                bitPerfect.value = true
                status.value = "USB DIRECT (ไดรเวอร์ในแอป) · $uh Hz\nข้ามระบบเสียงของ Android ทั้งหมด"
                val unity = UsbDirect.gain() >= 0.999f
                badge.value = if (uh == sr && unity) "BIT-PERFECT" else if (uh != sr) "CONVERTED" else "DIRECT"
                badgeReason.value = when {
                    uh != sr -> "DAC รับเรท $sr Hz ไม่ได้ (สูงสุด ${UsbDirect.maxRate} Hz) — แปลงเป็น $uh Hz"
                    !unity -> "ปรับระดับเสียงอยู่ — ตั้งเสียงสูงสุดทั้งมือถือและแอปเพื่อ Bit-Perfect"
                    else -> "ส่งตรงเข้า DAC ที่เรท $uh Hz ไม่ผ่านมิกเซอร์ Android"
                }
                detail = "usb: own driver, no Android mixer\nconverterOutputRate=$sr Hz  sinkAcceptedRate=$uh Hz  dacMaxRate=${UsbDirect.maxRate} Hz\n" + UsbDirect.detail
                DiagLog.log("DIRECT", status.value.replace('\n', ' '))
                return@synchronized
            } else if (UsbDirect.findDevice() != null) {
                DiagLog.log("DIRECT", "own USB driver rejected $sr Hz (DAC max ${UsbDirect.maxRate} Hz, reason: ${UsbDirect.status.value}) → Android path")
            }
        }
        val dev = usbOutput(am)
        var rate = sr
        var fmt = 0
        var bp = false
        var why = ""
        val dbg = StringBuilder()
        if (dev != null) describeDevice(am, dev, sr, dbg)
        if (dev == null) {
            why = "ไม่ได้ต่อ USB DAC — ข้าม DSP และเปิดสตรีมที่เรทของไฟล์ แต่ Android อาจรีแซมเปิลเองหลังแอป"
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            why = "ขอ Bit-Perfect ได้เฉพาะ Android 14 ขึ้นไป"
        } else {
            val res = runCatching { requestBitPerfect(am, dev, sr, dbg) }
            res.exceptionOrNull()?.let { dbg.append("request threw: ${it.javaClass.simpleName}: ${it.message}\n") }
            val pick = res.getOrNull()
            if (pick == null) {
                why = "DAC นี้ไม่รองรับโหมด Bit-Perfect ของระบบ หรือระบบปฏิเสธคำขอ"
            } else {
                rate = pick.first; fmt = pick.second; bp = true; bpDevice = dev
            }
        }
        UsbDirect.stop()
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
        val bt = btOutput(am) != null
        badge.value = when {
            matched -> "BIT-PERFECT"
            hw > 0 && hw != sr -> "CONVERTED"
            bt && dev == null -> "BLUETOOTH"
            else -> "DIRECT"
        }
        badgeReason.value = when {
            matched -> "ระบบ Android ยอมรับ Bit-Perfect ที่ $hw Hz"
            hw > 0 && hw != sr -> "ปลายทางรับ $sr Hz ไม่ได้ — แปลงเป็น $hw Hz"
            bt && dev == null -> "บลูทูธส่งผ่านโคเดก ไม่ใช่ Bit-Perfect"
            why.isNotEmpty() -> why
            else -> "ข้าม DSP แล้ว แต่ระบบอาจรีแซมเปิลต่อ"
        }
        dbg.append("engine: requested=$rate Hz fmt=$fmt → opened=${if (hw > 0) hw else -1} Hz fmt=$actFmt exclusive=$excl\n")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && dev != null) {
            val cur = runCatching { am.getPreferredMixerAttributes(attrs, dev) }.getOrNull()
            dbg.append("system preferred mixer now: ${cur?.let { "${it.format.sampleRate} Hz enc=${it.format.encoding} behavior=${it.mixerBehavior}" } ?: "none"}\n")
        }
        detail = dbg.toString().trimEnd()
        DiagLog.log("DIRECT", status.value.replace('\n', ' '))
    }

    private fun describeDevice(am: AudioManager, dev: AudioDeviceInfo, sr: Int, out: StringBuilder) {
        out.append("device: ${dev.productName} id=${dev.id} type=${dev.type} address=${dev.address}\n")
        out.append("  rates=${dev.sampleRates.joinToString("/").ifEmpty { "any" }} channels=${dev.channelCounts.joinToString("/").ifEmpty { "?" }} encodings=${dev.encodings.joinToString("/") { encName(it) }.ifEmpty { "?" }}\n")
        out.append("  source rate=$sr Hz, android=${Build.VERSION.SDK_INT}, rom=${Build.MANUFACTURER} ${Build.MODEL}\n")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val all = runCatching { am.getSupportedMixerAttributes(dev) }.getOrDefault(emptyList())
            out.append("  mixer attributes supported: ${all.size}\n")
            all.take(24).forEach {
                out.append("    ${it.format.sampleRate} Hz ${encName(it.format.encoding)} ch=${Integer.bitCount(it.format.channelMask)} ${if (it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) "BIT_PERFECT" else "DEFAULT"}\n")
            }
        }
    }

    private fun encName(e: Int) = when (e) {
        AudioFormat.ENCODING_PCM_16BIT -> "pcm16"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "pcm24"
        AudioFormat.ENCODING_PCM_32BIT -> "pcm32"
        AudioFormat.ENCODING_PCM_FLOAT -> "float"
        AudioFormat.ENCODING_PCM_8BIT -> "pcm8"
        else -> "enc$e"
    }

    /** Returns (mixer rate, native format code) when the system accepted a bit-perfect mixer for [dev]. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun requestBitPerfect(am: AudioManager, dev: AudioDeviceInfo, sr: Int, dbg: StringBuilder): Pair<Int, Int>? {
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
        if (cands.isEmpty()) { dbg.append("no BIT_PERFECT mixer attributes offered by this device\n"); return null }
        val best = cands.minWithOrNull(
            compareBy<AudioMixerAttributes>(
                { val r = it.format.sampleRate; if (r == sr) 0 else if (r % sr == 0) 1 else 2 },
                { val r = it.format.sampleRate; if (r == sr) 0 else if (r % sr == 0) r else -r },
                { pref(code(it.format.encoding)) }
            )
        ) ?: return null
        val okSet = am.setPreferredMixerAttributes(attrs, dev, best)
        dbg.append("setPreferredMixerAttributes(${best.format.sampleRate} Hz ${encName(best.format.encoding)}) → ${if (okSet) "accepted" else "REJECTED"}\n")
        if (!okSet) return null
        return best.format.sampleRate to code(best.format.encoding)
    }

    private fun release(): Unit = synchronized(lock) {
        val ctx = appCtx ?: return@synchronized
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            bpDevice?.let { runCatching { am.clearPreferredMixerAttributes(attrs, it) } }
        }
        bpDevice = null
        matchedRate = 0
        bitPerfect.value = false
        val def = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        UsbDirect.stop()
        NativeAudioBridge.startEngineEx(def, 0)
        curRate = def
        status.value = "ปิดอยู่"
        refreshIdleBadge()
        DiagLog.log("DIRECT", "off — engine back to $def Hz float")
    }

    private fun usbOutput(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
}
