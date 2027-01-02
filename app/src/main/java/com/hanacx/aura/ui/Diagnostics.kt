package com.hanacx.aura.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Choreographer
import android.view.Display
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.audio.AudioRouteSnapshot
import com.hanacx.aura.model.AuraThemeTokens
import com.hanacx.aura.model.DspConfig
import com.hanacx.aura.model.EngineTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ------------------------------------------------------------------------------------------------
// Diagnostics & Notes: one page that gathers everything a bug report needs (audio route, engine
// counters, playback/capture state, DSP deviations, UI frame timing, memory, logs, crash, user notes)
// and copies it as plain text so it can be pasted straight into a chat.
// ------------------------------------------------------------------------------------------------

/** In-memory event ring (what the app did and when) + last-crash persistence. */
object DiagLog {
    class Entry(val t: Long, val tag: String, val msg: String)

    private val lock = Any()
    private val ring = ArrayList<Entry>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    val tick = mutableStateOf(0)
    @Volatile private var installed = false

    fun log(tag: String, msg: String) {
        synchronized(lock) {
            ring.add(Entry(System.currentTimeMillis(), tag, msg))
            if (ring.size > 400) ring.removeAt(0)
        }
        tick.value = tick.value + 1
    }

    fun entries(): List<Entry> = synchronized(lock) { ring.toList() }
    fun clear() { synchronized(lock) { ring.clear() }; tick.value = tick.value + 1 }
    fun time(t: Long): String = synchronized(fmt) { fmt.format(Date(t)) }

    /** Remember the last uncaught exception so the next launch (and the report) can show why the app closed. */
    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching {
                app.getSharedPreferences("hx_diag", 0).edit()
                    .putString("crash", "${Date()} thread=${th.name}\n" + Log.getStackTraceString(e).take(6000))
                    .commit()
            }
            prev?.uncaughtException(th, e)
        }
    }

    fun lastCrash(ctx: Context): String? = ctx.getSharedPreferences("hx_diag", 0).getString("crash", null)
    fun clearCrash(ctx: Context) { ctx.getSharedPreferences("hx_diag", 0).edit().remove("crash").apply() }
}

/** Persistent user notes (timestamped), stored as JSON in SharedPreferences. */
object DiagNotes {
    class Note(val t: Long, val text: String)
    val items = mutableStateListOf<Note>()
    private var loaded = false

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val arr = JSONArray(ctx.getSharedPreferences("hx_diag", 0).getString("notes", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i); items.add(Note(o.getLong("t"), o.getString("x")))
            }
        }
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("t", it.t).put("x", it.text)) }
        ctx.getSharedPreferences("hx_diag", 0).edit().putString("notes", arr.toString()).apply()
    }

    fun add(ctx: Context, text: String) {
        if (text.isBlank()) return
        items.add(Note(System.currentTimeMillis(), text.trim()))
        while (items.size > 100) items.removeAt(0)
        save(ctx)
    }

    fun remove(ctx: Context, n: Note) { items.remove(n); save(ctx) }
    fun clear(ctx: Context) { items.clear(); save(ctx) }
}

/**
 * Frame-time recorder. Choreographer callbacks keep the display awake, so it only runs while a
 * measurement is in progress (never in the background of normal use).
 */
object FrameMonitor : Choreographer.FrameCallback {
    class Stats(
        val frames: Int, val fps: Float, val avgMs: Float, val p95: Float, val p99: Float, val worst: Float,
        val jank: Int, val severe: Int, val gaps: Int, val periodMs: Float, val seconds: Float
    ) {
        val jankPct: Float get() = if (frames > 0) jank * 100f / frames else 0f
    }

    private val buf = FloatArray(6000)
    private var n = 0
    private var last = 0L
    private var gaps = 0
    private var startedAt = 0L
    private var appCtx: Context? = null
    @Volatile var running = false
        private set
    val live = mutableStateOf(false)
    val smooth = mutableStateOf<Stats?>(null)
    val real = mutableStateOf<Stats?>(null)
    val remainingS = mutableStateOf(0)
    val synthetic = mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())

    fun refreshHz(ctx: Context): Float = runCatching {
        ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).refreshRate
    }.getOrDefault(60f).coerceIn(30f, 240f)

    private fun begin(ctx: Context) {
        appCtx = ctx.applicationContext
        n = 0; gaps = 0; last = 0L
        startedAt = android.os.SystemClock.elapsedRealtime()
        if (!running) { running = true; Choreographer.getInstance().postFrameCallback(this) }
        live.value = true
    }

    private fun end(): Stats? {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        live.value = false
        val ctx = appCtx ?: return null
        return stats(refreshHz(ctx), (android.os.SystemClock.elapsedRealtime() - startedAt) / 1000f)
    }

    /** Record [seconds] of frames, then store the result in [smooth] (synthetic test) or [real] (normal use). */
    fun record(ctx: Context, seconds: Int, isSynthetic: Boolean) {
        if (running) return
        begin(ctx)
        synthetic.value = isSynthetic
        remainingS.value = seconds
        fun step(left: Int) {
            remainingS.value = left
            if (left <= 0) {
                val s = end()
                if (isSynthetic) smooth.value = s else real.value = s
                DiagLog.log("UI", (if (isSynthetic) "smooth test" else "real-use recording") + ": " +
                    (s?.let { "${"%.0f".format(it.fps)} fps, jank ${"%.1f".format(it.jankPct)}%, worst ${"%.0f".format(it.worst)} ms" } ?: "n/a"))
            } else handler.postDelayed({ step(left - 1) }, 1000L)
        }
        handler.postDelayed({ step(seconds - 1) }, 1000L)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (last != 0L) {
            val ms = (frameTimeNanos - last) / 1_000_000f
            if (ms >= 250f) gaps++ else if (n < buf.size) buf[n++] = ms
        }
        last = frameTimeNanos
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stats(hz: Float, seconds: Float): Stats {
        val period = 1000f / hz
        if (n == 0) return Stats(0, 0f, 0f, 0f, 0f, 0f, 0, 0, gaps, period, seconds)
        val a = buf.copyOf(n); a.sort()
        val sum = a.sum()
        var jank = 0; var severe = 0
        for (v in a) { if (v > period * 1.5f) jank++; if (v > period * 4f) severe++ }
        return Stats(
            frames = n, fps = n / sum * 1000f, avgMs = sum / n,
            p95 = a[((n - 1) * 0.95f).toInt()], p99 = a[((n - 1) * 0.99f).toInt()], worst = a[n - 1],
            jank = jank, severe = severe, gaps = gaps, periodMs = period, seconds = seconds
        )
    }
}

/** Everything the report needs from the running app (cheap to build on every recomposition). */
class DiagInput(
    val routeInfo: AudioRouteSnapshot,
    val telemetry: EngineTelemetry,
    val dsp: DspConfig,
    val isPlaying: Boolean,
    val source: String,
    val captureActive: Boolean,
    val captureMode: String,
    val captureLevelDb: Float,
    val testSignal: Int
)

class DiagCheck(val level: Int, val title: String, val detail: String)   // 0 ok, 1 warn, 2 bad

private fun f1(v: Float) = "%.1f".format(v)

/** Automatic health checks: audio path, engine, DSP settings, capture, UI smoothness, memory. */
private fun runChecks(ctx: Context, d: DiagInput): List<DiagCheck> {
    val out = ArrayList<DiagCheck>()
    val r = d.routeInfo
    val t = d.telemetry
    fun add(level: Int, title: String, detail: String) { out.add(DiagCheck(level, title, detail)) }

    // --- audio output path ---
    add(0, "Output route", "${r.routeName} (${r.routeKind}) • ${r.sampleRateHz} Hz • burst ${r.burstFrames} • buffer ${r.bufferFrames}")
    if (!r.aaudio) add(1, "API เสียง", "ใช้ OpenSL ES ไม่ใช่ AAudio — หน่วงสูงกว่าและเสี่ยงสะดุดมากกว่า")
    else add(0, "API เสียง", "AAudio${if (r.exclusive) " • Exclusive" else " • Shared"}")
    when {
        r.latencyMs > 60f -> add(1, "ความหน่วงเอาต์พุต", "${f1(r.latencyMs)} ms (สูง) — ภาพกับเสียงอาจไม่ตรงกันในโหมดจับเสียง")
        else -> add(0, "ความหน่วงเอาต์พุต", "${f1(r.latencyMs)} ms")
    }
    if (r.xRuns > 0) add(1, "XRun (บัฟเฟอร์ขาด)", "${r.xRuns} ครั้ง — เสียงอาจสะดุด/ซ่า ถ้าเพิ่มต่อเนื่องแปลว่า DSP หนักเกิน")
    else add(0, "XRun", "0")
    if (r.underrunFrames > 0 && !d.isPlaying) add(0, "Underrun แหล่งเสียง", "${r.underrunFrames} เฟรม (ตัวนับสะสมตอนไม่มีแหล่งเสียง ไม่ใช่ปัญหา)")
    else if (r.underrunFrames > 0) add(1, "Underrun ฝั่งแหล่งเสียง", "${r.underrunFrames} เฟรม — ตัวถอดรหัส/เครือข่าย/การจับเสียงป้อนไม่ทัน")
    else add(0, "Underrun แหล่งเสียง", "0")
    val budgetUs = if (r.sampleRateHz > 0) r.burstFrames * 1_000_000f / r.sampleRateHz else 0f
    if (budgetUs > 0f) {
        val load = r.dspCpuUs / budgetUs * 100f
        val peak = r.dspCpuPeakUs / budgetUs * 100f
        when {
            peak > 100f && r.xRuns == 0 && load < 40f -> add(1, "โหลด DSP", "ค่าเฉลี่ย ${load.roundToInt()}% • พีคครั้งเดียว ${peak.roundToInt()}% แต่ XRun = 0 ไม่มีเสียงสะดุด — มักเป็นระบบสลับงาน/หน้าจอวาดหนักชั่วขณะ ไม่ใช่ DSP หนักเกิน")
            peak > 100f -> add(2, "โหลด DSP", "ค่าเฉลี่ย ${load.roundToInt()}% • พีค ${peak.roundToInt()}% ของงบเวลา — เกินงบ เสียงจะขาด")
            load > 60f -> add(1, "โหลด DSP", "ค่าเฉลี่ย ${load.roundToInt()}% • พีค ${peak.roundToInt()}% — ใกล้เต็ม")
            else -> add(0, "โหลด DSP", "ค่าเฉลี่ย ${load.roundToInt()}% • พีค ${peak.roundToInt()}% ของงบเวลา")
        }
    }
    if (r.sourceRateHz > 0 && r.sourceRateHz != r.sampleRateHz) add(0, "รีแซมเปิล", "แหล่งเสียง ${r.sourceRateHz} Hz → ${r.sampleRateHz} Hz")

    // --- signal ---
    if (t.faultBypass) add(2, "DSP Fault Bypass", "เอนจินตัดวงจรประมวลผลเองเพราะพบค่าผิดปกติ (NaN/ค่าระเบิด)")
    if (d.isPlaying && t.postRmsDb < -70f && t.preRmsDb < -70f) add(1, "ไม่มีสัญญาณ", "สถานะกำลังเล่นแต่ระดับเสียงเงียบสนิท — เช็กแหล่งเสียง/ระดับเสียงระบบ")
    if (t.truePeakDb > -0.1f) add(1, "พีคชนเพดาน", "True Peak ${f1(t.truePeakDb)} dBTP — เสี่ยงแตก ลองลด Preamp/Bass")
    if (t.limGrDb > 6f) add(1, "ลิมิตเตอร์ทำงานหนัก", "ลดระดับ ${f1(t.limGrDb)} dB — เสียงอาจแบน/ปั๊ม")
    if (t.corr < -0.2f && d.isPlaying) add(1, "เฟสสเตอริโอ", "คอร์เรเลชัน ${"%.2f".format(t.corr)} — ซ้ายขวาสวนเฟส เสียงจะกลวงเมื่อรวมเป็นโมโน")
    if (d.isPlaying && abs(t.lDb - t.rDb) > 3f && t.lDb > -60f) add(1, "ซ้าย/ขวาไม่สมดุล", "ต่างกัน ${f1(abs(t.lDb - t.rDb))} dB")

    // --- DSP settings that commonly cause "weird sound" ---
    val c = d.dsp
    if (com.hanacx.aura.audio.HiResDirect.enabled.value) add(0, "Hi-Res Direct", com.hanacx.aura.audio.HiResDirect.status.value.replace("\n", " · "))
    if (c.bypass) add(1, "DSP Bypass", "ปิดการประมวลผลอยู่ — ปรับแต่งใดๆ จะไม่มีผล")
    if (!c.limiterOn) add(1, "Limiter ปิด", "เสี่ยงแตกเมื่อยกเสียงเยอะ")
    if (c.bassDb > 9f || c.trebleDb > 9f || c.clarityDb > 7f) add(1, "ยกเสียงแรงมาก", "Bass ${f1(c.bassDb)} / Treble ${f1(c.trebleDb)} / Clarity ${f1(c.clarityDb)} dB")
    if (c.roomMixPct > 85f) add(1, "Room Mix สูง", "${c.roomMixPct.roundToInt()}% — เสียงจะก้อง/คล้ายดีเลย์")
    else if (c.roomMixPct > 35f && (c.earlyRefPct > 50f || c.lateRefPct > 50f || c.roomSizePct > 115f))
        add(1, "รีเวิร์บแรง (สาเหตุเสียงก้อง)", "Room Mix ${c.roomMixPct.roundToInt()}% • Early ${c.earlyRefPct.roundToInt()}% • Late ${c.lateRefPct.roundToInt()}% • Size ${c.roomSizePct.roundToInt()}% — ลด Room Mix ให้ต่ำกว่า 25% จะหายก้องทันที")
    if (c.crossfeedOn && c.crossfeedLevelDb > 9f) add(1, "Crossfeed แรง", "${f1(c.crossfeedLevelDb)} dB — ภาพเสียงจะแคบ/ทึบ ปกติใช้ 3–6 dB")
    if (c.widthPct > 160f) add(1, "Stereo Width กว้างมาก", "${c.widthPct.roundToInt()}% — เสียงกลางอาจหายเมื่อฟังลำโพงเดียว")

    // --- capture ---
    if (d.captureActive) {
        if (d.captureLevelDb < -55f) add(1, "จับเสียงแอป: ระดับเงียบ", "อินพุต ${f1(d.captureLevelDb)} dBFS — แอปต้นทางอาจบล็อกการจับเสียง หรือยังไม่ได้เล่น")
        else add(0, "จับเสียงแอป", "${d.captureMode} • อินพุต ${f1(d.captureLevelDb)} dBFS")
        if (r.bufferedMs > 60) add(1, "บัฟเฟอร์จับเสียงโต", "${r.bufferedMs} ms — มีแนวโน้มได้ยินเป็นเอคโค่")
        if (r.routeKind.contains("BT", ignoreCase = true) || r.routeKind.contains("A2DP", ignoreCase = true) || r.routeName.contains("BT", ignoreCase = true))
            add(1, "จับเสียงผ่านบลูทูธ", "แอปต้นทางกับสำเนาที่ผ่าน DSP ออกลำโพงบลูทูธตัวเดียวกัน จะเหลื่อมกันตามบัฟเฟอร์ (ได้ยินเป็นเอคโค่) — ใช้ System Effect Mode หรือหูฟังสาย/DAC จะไม่เหลื่อม")
    }

    // --- UI smoothness (from the last measurement) ---
    FrameMonitor.smooth.value?.let { s ->
        if (s.frames > 0) when {
            s.jankPct > 8f || s.severe > 3 -> add(2, "ความลื่นไหล (ทดสอบ)", "${s.fps.roundToInt()} fps • กระตุก ${f1(s.jankPct)}% • แย่สุด ${s.worst.roundToInt()} ms")
            s.jankPct > 3f -> add(1, "ความลื่นไหล (ทดสอบ)", "${s.fps.roundToInt()} fps • กระตุก ${f1(s.jankPct)}% • แย่สุด ${s.worst.roundToInt()} ms")
            else -> add(0, "ความลื่นไหล (ทดสอบ)", "${s.fps.roundToInt()} fps • กระตุก ${f1(s.jankPct)}%")
        }
    }
    FrameMonitor.real.value?.let { s ->
        if (s.frames > 0) when {
            s.jankPct > 10f || s.severe > 5 -> add(2, "ความลื่นไหล (ใช้งานจริง)", "กระตุก ${f1(s.jankPct)}% • แย่สุด ${s.worst.roundToInt()} ms • เฟรมหนัก ${s.severe}")
            s.jankPct > 4f -> add(1, "ความลื่นไหล (ใช้งานจริง)", "กระตุก ${f1(s.jankPct)}% • แย่สุด ${s.worst.roundToInt()} ms")
            else -> add(0, "ความลื่นไหล (ใช้งานจริง)", "กระตุก ${f1(s.jankPct)}% • แย่สุด ${s.worst.roundToInt()} ms")
        }
    }

    // --- system ---
    val rt = Runtime.getRuntime()
    val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1048576
    val maxMb = rt.maxMemory() / 1048576
    if (usedMb * 100 / maxMb > 85) add(1, "หน่วยความจำแอป", "ใช้ $usedMb / $maxMb MB — ใกล้เต็ม อาจถูกระบบปิด")
    else add(0, "หน่วยความจำแอป", "ใช้ $usedMb / $maxMb MB")
    val pm = ctx.getSystemService(PowerManager::class.java)
    if (pm?.isPowerSaveMode == true) add(1, "โหมดประหยัดพลังงาน", "เปิดอยู่ — ระบบอาจลดความถี่ CPU/รีเฟรชเรต ทำให้กระตุกหรือเสียงสะดุด")
    if (Build.VERSION.SDK_INT >= 29 && pm != null && pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE)
        add(1, "เครื่องร้อน", "thermal status ${pm.currentThermalStatus} — CPU อาจถูกลดความเร็ว")
    if (DiagLog.lastCrash(ctx) != null) add(1, "พบบันทึกแอปเด้งครั้งก่อน", "ดูรายละเอียดในรายงาน")
    return out
}

private fun deviceTypeName(t: Int): String = when (t) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "SPEAKER"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "EARPIECE"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "WIRED_HP"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "WIRED_HEADSET"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB_DEVICE"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB_HEADSET"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT_A2DP"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "BT_SCO"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    else -> "type#$t"
}

private fun dspDeviations(c: DspConfig): String {
    val d = DspConfig()
    val sb = StringBuilder()
    for (f in DspConfig::class.java.declaredFields) {
        if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
        runCatching {
            f.isAccessible = true
            val a = f.get(c); val b = f.get(d)
            if (a != b) sb.append("  ${f.name} = ${a.toString().take(90)}   (default ${b.toString().take(40)})\n")
        }
    }
    return if (sb.isEmpty()) "  (ทุกค่าเป็นค่าเริ่มต้น)\n" else sb.toString()
}

private fun readLogcat(): String = runCatching {
    val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "300", "--pid=${android.os.Process.myPid()}", "*:W"))
    val s = p.inputStream.bufferedReader().readText().takeLast(9000)
    p.destroy(); s.ifBlank { "(ว่าง)" }
}.getOrElse { "ไม่สามารถอ่าน logcat: ${it.message}" }

private fun statsLine(s: FrameMonitor.Stats?): String =
    if (s == null || s.frames == 0) "ยังไม่ได้วัด"
    else "${s.fps.roundToInt()} fps (จอ ${(1000f / s.periodMs).roundToInt()} Hz) • avg ${f1(s.avgMs)} ms • p95 ${f1(s.p95)} • p99 ${f1(s.p99)} • worst ${f1(s.worst)} ms • " +
        "jank ${s.jank}/${s.frames} (${f1(s.jankPct)}%) • severe ${s.severe} • idle-gaps ${s.gaps} • ${f1(s.seconds)} s"

fun buildDiagReport(ctx: Context, d: DiagInput, withLogcat: Boolean): String {
    val sb = StringBuilder()
    val checks = runChecks(ctx, d)
    val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)
    val pkg = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
    sb.append("=== HANAC-X DIAGNOSTIC REPORT ===\n")
    sb.append("time: ${dateFmt.format(Date())}\n")
    sb.append("app: ${ctx.packageName} v${pkg?.versionName}\n")
    sb.append("device: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) • ${Build.SUPPORTED_ABIS.joinToString("/")}\n")
    val dm = ctx.resources.displayMetrics
    sb.append("display: ${dm.widthPixels}x${dm.heightPixels} @${dm.densityDpi}dpi • ${FrameMonitor.refreshHz(ctx).roundToInt()} Hz • fontScale ${ctx.resources.configuration.fontScale} • orientation ${if (ctx.resources.configuration.orientation == 2) "landscape" else "portrait"}\n\n")

    sb.append("--- AUTO CHECKS (✓ ok / ! warn / ✗ bad) ---\n")
    checks.forEach { sb.append(when (it.level) { 0 -> "✓ "; 1 -> "! "; else -> "✗ " }).append(it.title).append(": ").append(it.detail).append('\n') }

    sb.append("\n--- PLAYBACK ---\n")
    sb.append("decoder: ${com.hanacx.aura.audio.AuraTrackStreamer.lastSourceInfo.ifBlank { "(none yet)" }}\n")
    sb.append("hi-res direct: ${if (com.hanacx.aura.audio.HiResDirect.enabled.value) com.hanacx.aura.audio.HiResDirect.status.value.replace("\n", " | ") else "off"}\n")
    sb.append("signal path: ${com.hanacx.aura.audio.HiResDirect.badge.value} — ${com.hanacx.aura.audio.HiResDirect.badgeReason.value}\n")
    if (com.hanacx.aura.audio.HiResDirect.enabled.value) sb.append("usb dac detail:\n").append(com.hanacx.aura.audio.HiResDirect.detail.prependIndent("  ")).append('\n')
    run {
        val ud = com.hanacx.aura.audio.UsbDirect
        if (ud.enabled.value) { ud.refreshDetail(); sb.append("usb direct (own driver): ${ud.status.value} active=${ud.active.value}\n").append(ud.detail.prependIndent("  ")).append('\n') }
    }
    sb.append("decode speed: ${com.hanacx.aura.audio.AuraTrackStreamer.decodeStats.ifBlank { "(n/a)" }}\n")
    sb.append("source: ${d.source} • playing=${d.isPlaying} • position=${PlayClock.nowMs() / 1000}s • testSignal=${d.testSignal}\n")
    sb.append("capture: active=${d.captureActive} mode=${d.captureMode} inputLevel=${f1(d.captureLevelDb)} dBFS\n")

    val r = d.routeInfo
    sb.append("\n--- AUDIO ROUTE / ENGINE ---\n")
    sb.append("route=${r.routeName} (${r.routeKind}) hwRate=${r.sampleRateHz} srcRate=${r.sourceRateHz} burst=${r.burstFrames} buffer=${r.bufferFrames} latency=${f1(r.latencyMs)}ms\n")
    sb.append("aaudio=${r.aaudio} exclusive=${r.exclusive} xruns=${r.xRuns} underrunFrames=${r.underrunFrames} bufferedMs=${r.bufferedMs} dspCpu=${r.dspCpuUs}us peak=${r.dspCpuPeakUs}us\n")
    val am = ctx.getSystemService(AudioManager::class.java)
    if (am != null) {
        sb.append("system: nativeRate=${am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)} nativeFramesPerBuffer=${am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)} " +
            "musicVol=${am.getStreamVolume(AudioManager.STREAM_MUSIC)}/${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)} musicActive=${am.isMusicActive} mode=${am.mode}\n")
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).forEach {
            sb.append("  out: ${deviceTypeName(it.type)} '${it.productName}' rates=${it.sampleRates.joinToString("/").ifEmpty { "any" }}\n")
        }
    }
    val pmgr = ctx.packageManager
    sb.append("features: lowLatency=${pmgr.hasSystemFeature(PackageManager.FEATURE_AUDIO_LOW_LATENCY)} pro=${pmgr.hasSystemFeature(PackageManager.FEATURE_AUDIO_PRO)}\n")

    val t = d.telemetry
    sb.append("\n--- TELEMETRY ---\n")
    sb.append("rms pre=${f1(t.preRmsDb)} post=${f1(t.postRmsDb)} dB • L=${f1(t.lDb)} R=${f1(t.rDb)} • corr=${"%.2f".format(t.corr)}\n")
    sb.append("LUFS M=${f1(t.lufsM)} S=${f1(t.lufsS)} I=${f1(t.lufsI)} • truePeak=${f1(t.truePeakDb)} • crest=${f1(t.crestFactorDb)}\n")
    sb.append("GR limiter=${f1(t.limGrDb)} deess=${f1(t.deessGrDb)} glue=${f1(t.glueGrDb)} mb=${f1(t.mbGrLow)}/${f1(t.mbGrMid)}/${f1(t.mbGrHigh)} • preamp=${f1(t.preAmpDb)} • faultBypass=${t.faultBypass}\n")

    sb.append("\n--- DSP SETTINGS THAT DIFFER FROM DEFAULT ---\n")
    sb.append(dspDeviations(d.dsp))

    sb.append("\n--- UI FRAME TIMING ---\n")
    sb.append("synthetic test: ${statsLine(FrameMonitor.smooth.value)}\n")
    sb.append("real use:       ${statsLine(FrameMonitor.real.value)}\n")

    val rt = Runtime.getRuntime()
    val ai = ctx.getSystemService(ActivityManager::class.java)
    val mi = ActivityManager.MemoryInfo().also { ai?.getMemoryInfo(it) }
    sb.append("\n--- MEMORY ---\n")
    sb.append("heap used ${(rt.totalMemory() - rt.freeMemory()) / 1048576} / ${rt.maxMemory() / 1048576} MB • system avail ${mi.availMem / 1048576} MB lowMemory=${mi.lowMemory}\n")

    DiagLog.lastCrash(ctx)?.let { sb.append("\n--- LAST CRASH ---\n").append(it).append('\n') }

    sb.append("\n--- USER NOTES ---\n")
    if (DiagNotes.items.isEmpty()) sb.append("(ไม่มี)\n")
    DiagNotes.items.forEach { sb.append("[${DiagLog.time(it.t)}] ${it.text}\n") }

    sb.append("\n--- APP EVENT LOG (latest last) ---\n")
    val ev = DiagLog.entries().takeLast(120)
    if (ev.isEmpty()) sb.append("(ว่าง)\n")
    ev.forEach { sb.append("${DiagLog.time(it.t)} [${it.tag}] ${it.msg}\n") }

    if (withLogcat) sb.append("\n--- LOGCAT (warn+error, this app) ---\n").append(readLogcat()).append('\n')
    sb.append("=== END ===\n")
    return sb.toString()
}

// ------------------------------------------------------------------------------------------------
// UI
// ------------------------------------------------------------------------------------------------

private val okC = Color(0xFF3DD68C)
private val warnC = Color(0xFFF5A524)
private val badC = Color(0xFFE5484D)

@Composable
private fun DiagBtn(label: String, tokens: AuraThemeTokens, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.bounceClick { onClick() }.clip(shape)
            .background(if (primary) tokens.accent else tokens.elevated)
            .border(1.dp, if (primary) tokens.accent else tokens.hairline, shape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (primary) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun CheckRow(c: DiagCheck, tokens: AuraThemeTokens) {
    val col = when (c.level) { 0 -> okC; 1 -> warnC; else -> badC }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(col.copy(alpha = 0.08f))
            .border(1.dp, col.copy(alpha = 0.25f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.padding(top = 4.dp).size(9.dp).clip(RoundedCornerShape(5.dp)).background(col))
        Column(Modifier.weight(1f)) {
            Text(c.title, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(c.detail, color = tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
fun DiagnosticsPage(input: DiagInput, tokens: AuraThemeTokens, alpha: Float) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { DiagNotes.load(ctx) }
    @Suppress("UNUSED_VARIABLE") val logTick = DiagLog.tick.value
    val checks = runChecks(ctx, input)
    val worst = checks.maxOfOrNull { it.level } ?: 0
    var noteText by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf("") }
    val rec by FrameMonitor.live
    val remain by FrameMonitor.remainingS

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ProCard("Diagnostics · ตรวจระบบ", "เก็บค่าทุกอย่างของแอปเป็นข้อความเดียว กดคัดลอกแล้วส่งให้ Claude อ่านได้เลย", tokens, alpha) {
            val sum = checks.count { it.level == 2 } to checks.count { it.level == 1 }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Brush.horizontalGradient(listOf((if (worst == 0) okC else if (worst == 1) warnC else badC).copy(alpha = 0.22f), Color.Transparent)))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(if (worst == 0) "✓" else if (worst == 1) "!" else "✗", color = if (worst == 0) okC else if (worst == 1) warnC else badC, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Column {
                    Text(
                        when (worst) { 0 -> "ทุกอย่างปกติ"; 1 -> "พบข้อควรระวัง ${sum.second} รายการ"; else -> "พบปัญหา ${sum.first} • ควรระวัง ${sum.second}" },
                        color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold
                    )
                    Text("${checks.size} การตรวจ • อัปเดตสดตามเสียงที่เล่นอยู่", color = tokens.textSecondary, fontSize = 11.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagBtn(if (copied == "report") "✓ คัดลอกแล้ว" else "คัดลอกรายงาน", tokens, Modifier.weight(1f), primary = true) {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { buildDiagReport(ctx, input, true) }
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("HANAC-X report", text))
                        copied = "report"
                        DiagLog.log("DIAG", "report copied (${text.length} chars)")
                    }
                }
                DiagBtn("แชร์", tokens, Modifier.weight(0.5f)) {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { buildDiagReport(ctx, input, true) }
                        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        ctx.startActivity(Intent.createChooser(i, "HANAC-X report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }

        ProCard("ผลตรวจอัตโนมัติ", "เส้นทางเสียง • เอนจิน • ค่า DSP • การจับเสียง • ความลื่นไหล • ระบบ", tokens, alpha) {
            checks.sortedByDescending { it.level }.forEach { CheckRow(it, tokens) }
        }

        ProCard("ทดสอบความลื่นไหลของ UI", "วัดเวลาต่อเฟรมจริง แยกเฟรมกระตุก (jank) และเฟรมหนักมาก", tokens, alpha) {
            Text("• ทดสอบสังเคราะห์ 5 วินาที: วาดภาพเคลื่อนไหวต่อเนื่องเพื่อวัดความแรงของเครื่อง/แอป\n• บันทึกใช้งานจริง 20 วินาที: กดแล้วไปหมุนปุ่ม เลื่อนหน้า สลับแท็บ เปิดหน้าเพลงตามปกติ แล้วกลับมาดูผล",
                color = tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
            if (rec) {
                Text("กำลังวัด… เหลือ ${remain} วินาที", color = tokens.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiagBtn("ทดสอบ 5 วิ", tokens, Modifier.weight(1f)) { FrameMonitor.record(ctx, 5, true) }
                    DiagBtn("บันทึกใช้งานจริง 20 วิ", tokens, Modifier.weight(1f)) { FrameMonitor.record(ctx, 20, false) }
                }
            }
            // synthetic animation load, only composed while the test runs
            if (rec && FrameMonitor.synthetic.value) SmoothProbe(tokens)
            Text("สังเคราะห์: ${statsLine(FrameMonitor.smooth.value)}", color = tokens.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
            Text("ใช้งานจริง: ${statsLine(FrameMonitor.real.value)}", color = tokens.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
        }

        ProCard("บันทึกของฉัน · Notes", "จดอาการที่เจอ ระบบจะแนบเวลาและแนบไปกับรายงานให้เอง", tokens, alpha) {
            Text("แตะเพื่อปักธงอาการตอนนี้ (บันทึกค่าเครื่องวัดแนบไปด้วย)", color = tokens.textSecondary, fontSize = 11.sp)
            val flags = listOf("เสียงซ่า/แตก", "เสียงก้อง/ดีเลย์", "เสียงเงียบ/หาย", "ภาพกระตุก", "เพลงหยุดเอง", "ค่ารีเซ็ต", "แอปเด้ง", "ปุ่มไม่ตอบ")
            flags.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { fl ->
                        DiagBtn("🚩 $fl", tokens, Modifier.weight(1f)) {
                            val r = input.routeInfo; val tm = input.telemetry
                            DiagNotes.add(ctx, "🚩 $fl | src=${input.source} play=${input.isPlaying} xrun=${r.xRuns} under=${r.underrunFrames} " +
                                "cpu=${r.dspCpuUs}/${r.dspCpuPeakUs}us post=${f1(tm.postRmsDb)}dB tp=${f1(tm.truePeakDb)} cap=${input.captureActive}")
                            DiagLog.log("NOTE", fl)
                        }
                    }
                }
            }
            val shape = RoundedCornerShape(12.dp)
            Box(Modifier.fillMaxWidth().clip(shape).background(tokens.elevated).border(1.dp, tokens.hairline, shape).padding(12.dp)) {
                if (noteText.isEmpty()) Text("พิมพ์บันทึก เช่น 'เปิดเพลง X แล้วเสียงซ่าตอนหมุน Bass'", color = tokens.textMuted, fontSize = 12.sp)
                BasicTextField(
                    value = noteText, onValueChange = { noteText = it },
                    textStyle = TextStyle(color = tokens.textPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(tokens.accent), modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagBtn("บันทึก", tokens, Modifier.weight(1f), primary = true) { DiagNotes.add(ctx, noteText); noteText = "" }
                DiagBtn("ล้างบันทึก", tokens, Modifier.weight(1f)) { DiagNotes.clear(ctx) }
            }
            DiagNotes.items.reversed().forEach { n ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tokens.elevated.copy(alpha = 0.6f)).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(DiagLog.time(n.t), color = tokens.textMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        Text(n.text, color = tokens.textPrimary, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    Text("✕", color = tokens.textMuted, fontSize = 14.sp, modifier = Modifier.clickable { DiagNotes.remove(ctx, n) }.padding(4.dp))
                }
            }
        }

        ProCard("บันทึกเหตุการณ์ล่าสุด", "เพลง/วิทยุ/จับเสียงที่ทำงาน เริ่ม หยุด ผิดพลาด", tokens, alpha) {
            val ev = DiagLog.entries().takeLast(25).reversed()
            if (ev.isEmpty()) Text("ยังไม่มีเหตุการณ์", color = tokens.textMuted, fontSize = 12.sp)
            ev.forEach {
                Text("${DiagLog.time(it.t)}  [${it.tag}] ${it.msg}", color = tokens.textSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagBtn("ล้างเหตุการณ์", tokens, Modifier.weight(1f)) { DiagLog.clear() }
                if (DiagLog.lastCrash(ctx) != null) DiagBtn("ล้างบันทึกแอปเด้ง", tokens, Modifier.weight(1f)) { DiagLog.clearCrash(ctx); DiagLog.log("DIAG", "crash record cleared") }
            }
        }
    }
}

/** Moving shapes that force a steady stream of frames while the synthetic test is being measured. */
@Composable
private fun SmoothProbe(tokens: AuraThemeTokens) {
    var phase by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        val t0 = withFrameNanosCompat()
        while (true) { phase = ((withFrameNanosCompat() - t0) / 1_000_000_000f); }
    }
    Canvas(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(12.dp)).background(tokens.canvasBg)) {
        val w = size.width; val h = size.height
        for (i in 0 until 90) {
            val a = phase * (0.6f + i * 0.02f) + i * 0.35f
            val x = (0.5f + 0.46f * kotlin.math.sin(a)) * w
            val y = (0.5f + 0.40f * kotlin.math.cos(a * 1.3f)) * h
            drawCircle(tokens.accent.copy(alpha = 0.10f + (i % 5) * 0.06f), 4f + (i % 7) * 2.2f, Offset(x, y))
        }
    }
}

private suspend fun withFrameNanosCompat(): Long = androidx.compose.runtime.withFrameNanos { it }
