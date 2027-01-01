package com.hanacx.aura.audio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Process
import androidx.compose.runtime.mutableStateOf
import com.hanacx.aura.ui.DiagLog

/**
 * Direct USB Audio: talks to a USB DAC with our own isochronous driver (native, usbfs) instead of going through Android's
 * audio mixer. Used by Hi-Res Direct when switched on; any failure falls back to the normal Oboe output.
 *
 * While the DAC is claimed here, Android's own audio route to it is gone (other apps cannot use it) — [stop] gives it back.
 */
object UsbDirect {
    /** No longer a user switch: Hi-Res Direct tries the own driver whenever a USB DAC is present and falls back to Android's bit-perfect path. */
    val enabled = mutableStateOf(true)
    /** Volume of the own-driver path: the phone's media volume (hardware keys) x this in-app level. */
    val appVolume = mutableStateOf(1f)
    val phoneVolume = mutableStateOf(1f)
    /** Highest PCM rate the connected DAC reports (0 = not probed yet). Decides how high DSD128/256 may be converted. */
    @Volatile var maxRate = 0
    val status = mutableStateOf("ปิดอยู่")
    val active = mutableStateOf(false)
    /** Descriptor dump / driver log for the diagnostics report. */
    @Volatile var detail: String = "(ยังไม่ได้ตรวจ)"

    private const val PREFS = "hx_direct"
    private const val ACTION = "com.hanacx.aura.USB_PERMISSION"
    private var appCtx: Context? = null
    private var conn: UsbDeviceConnection? = null
    private var dev: UsbDevice? = null
    private var thread: Thread? = null
    private var receiverOn = false
    @Volatile private var stopping = false
    private var pendingAfterPermission: (() -> Unit)? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        appVolume.value = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("usb_vol", 1f).coerceIn(0f, 1f)
        readPhoneVolume()
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == android.media.AudioManager.STREAM_MUSIC) { readPhoneVolume(); pushVolume() }
            }
        }
        val f = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(rx, f)
    }

    private fun readPhoneVolume() {
        val am = appCtx?.getSystemService(android.media.AudioManager::class.java) ?: return
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        phoneVolume.value = if (max > 0) am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max else 1f
    }

    /** Linear gain sent to the USB feeder. Exactly 1.0 when both are at maximum, so the stream stays bit-perfect. */
    fun gain(): Float {
        val f = phoneVolume.value.coerceIn(0f, 1f); val a = appVolume.value.coerceIn(0f, 1f)
        return if (f >= 0.999f && a >= 0.999f) 1f else f * f * a
    }

    fun pushVolume() { NativeAudioBridge.setUsbVolume(gain()) }

    fun setAppVolume(v: Float) {
        appVolume.value = v.coerceIn(0f, 1f)
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putFloat("usb_vol", appVolume.value)?.apply()
        pushVolume()
    }

    fun setEnabled(on: Boolean) {
        enabled.value = on
        appCtx?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean("usb_direct", on)?.apply()
        if (on) { status.value = "เปิดอยู่ · ใช้ร่วมกับ Hi-Res Direct เมื่อเพลงเริ่มเล่น"; probe() } else status.value = "ปิดอยู่"
        HiResDirect.onUsbLost()      // re-applies the output path now (starts or leaves the own-driver stream)
    }

    /** The first USB device exposing an audio-streaming interface. */
    fun findDevice(): UsbDevice? {
        val um = appCtx?.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        return um.deviceList.values.firstOrNull { d ->
            (0 until d.interfaceCount).any { val i = d.getInterface(it); i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 2 }
        }
    }

    private fun ensureReceiver(ctx: Context) {
        if (receiverOn) return
        val f = IntentFilter(ACTION)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                DiagLog.log("USB", "permission ${if (granted) "granted" else "denied"}")
                val cb = pendingAfterPermission; pendingAfterPermission = null
                if (granted) cb?.invoke() else status.value = "ผู้ใช้ไม่อนุญาตให้แอปเข้าถึง USB DAC"
            }
        }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(r, f)
        receiverOn = true
    }

    /** Runs [then] once the app may open [d] (asks the user the first time). */
    private fun withPermission(d: UsbDevice, then: () -> Unit) {
        val ctx = appCtx ?: return
        val um = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        if (um.hasPermission(d)) { then(); return }
        ensureReceiver(ctx)
        pendingAfterPermission = then
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        um.requestPermission(d, PendingIntent.getBroadcast(ctx, 0, Intent(ACTION).setPackage(ctx.packageName), flags))
        status.value = "รออนุญาตเข้าถึง USB DAC…"
    }

    /** Reads the DAC's descriptors (rates, bit depths, DSD alternates) into [detail] without streaming anything. */
    fun probe() {
        val ctx = appCtx ?: return
        val d = findDevice()
        if (d == null) { detail = "ไม่พบอุปกรณ์ USB Audio"; return }
        withPermission(d) {
            val um = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
            val c = um.openDevice(d)
            if (c == null) { detail = "เปิดอุปกรณ์ไม่ได้"; return@withPermission }
            try {
                val raw = c.rawDescriptors
                // control requests need the audio interfaces claimed
                for (k in 0 until d.interfaceCount) { val i = d.getInterface(k); if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO) c.claimInterface(i, true) }
                detail = "${d.productName} (${d.vendorId.toString(16)}:${d.productId.toString(16)})\n" + NativeAudioBridge.usbDescribe(c.fileDescriptor, raw)
                maxRate = NativeAudioBridge.usbMaxPcmRate(c.fileDescriptor, raw)
                detail += "\nmax PCM rate: $maxRate Hz"
                for (k in 0 until d.interfaceCount) { val i = d.getInterface(k); if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO) c.releaseInterface(i) }
            } catch (t: Throwable) {
                detail = "probe failed: ${t.javaClass.simpleName}: ${t.message}"
            } finally { c.close() }
            DiagLog.log("USB", "descriptors read, max PCM $maxRate Hz")
            HiResDirect.updateDsdLimit()
        }
    }

    /**
     * Starts direct output at [rate]. Returns the rate when the USB stream is running, or -1 (caller falls back to Oboe).
     * Must be called from a background thread.
     */
    fun start(rate: Int): Int {
        val ctx = appCtx ?: return -1
        if (!enabled.value) return -1
        val d = findDevice() ?: run { status.value = "ไม่พบ USB DAC"; return -1 }
        val um = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        if (!um.hasPermission(d)) { withPermission(d) { HiResDirect.onUsbLost() }; return -1 }
        stop()
        readPhoneVolume(); pushVolume()   // the DAC must never start at full scale: the Android mixer volume does not exist on this path
        NativeAudioBridge.stopEngine()    // close the Oboe stream first, or its disconnect handler would reopen the speaker route when we claim the DAC
        val c = um.openDevice(d) ?: run { status.value = "เปิด USB DAC ไม่ได้"; return -1 }
        val raw = c.rawDescriptors
        var claimed = true
        for (k in 0 until d.interfaceCount) {
            val i = d.getInterface(k)
            if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && !c.claimInterface(i, true)) claimed = false
        }
        if (!claimed) { release(c, d); status.value = "แย่งใช้ USB DAC จากระบบไม่สำเร็จ"; return -1 }
        val hw = NativeAudioBridge.startUsbEngine(c.fileDescriptor, raw, rate)
        detail = "${d.productName}\n" + NativeAudioBridge.usbStats()
        if (hw <= 0) { release(c, d); status.value = "USB Direct ใช้ไม่ได้ที่ $rate Hz (ดู usb dac detail)"; DiagLog.log("USB", "start failed @$rate"); return -1 }
        conn = c; dev = d
        val t = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            NativeAudioBridge.usbRun()
            DiagLog.log("USB", "stream ended: " + NativeAudioBridge.usbStats().lines().lastOrNull().orEmpty())
            if (!stopping) HiResDirect.onUsbLost()
        }, "USB-Audio")
        t.isDaemon = true; t.start(); thread = t
        active.value = true
        status.value = "USB DIRECT · $hw Hz"
        DiagLog.log("USB", "direct usb output @$hw Hz")
        return hw
    }

    fun refreshDetail() { if (active.value) detail = (dev?.productName ?: "") + "\n" + NativeAudioBridge.usbStats() }

    /** Stops streaming and hands the DAC back to Android. The caller restarts the normal engine afterwards. */
    fun stop() {
        if (!active.value && conn == null) return
        stopping = true
        NativeAudioBridge.stopEngine()
        runCatching { thread?.join(2000) }
        thread = null
        val c = conn; val d = dev
        if (c != null && d != null) release(c, d)
        conn = null; dev = null
        active.value = false
        stopping = false
    }

    private fun release(c: UsbDeviceConnection, d: UsbDevice) {
        for (k in 0 until d.interfaceCount) { val i = d.getInterface(k); if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO) runCatching { c.releaseInterface(i) } }
        runCatching { c.close() }
    }
}
