package com.hanacx.aura.audio

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * User impulse response (room / headphone / speaker correction) for the native convolver.
 * The file is copied into app storage so the IR survives restarts; settings live in SharedPreferences.
 * Decoding is WAV only (PCM 8/16/24/32 bit and float, mono or stereo) - the format all IR packs ship in.
 */
object ImpulseResponseStore {
    /** App-lifetime scope so a load/rebuild is not cancelled when the user leaves the Sound Lab page. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private const val PREFS = "hx_ir"
    private const val FILE = "ir_slot.wav"
    private const val MAX_BYTES = 48L * 1024 * 1024

    var name by mutableStateOf<String?>(null); private set
    var lengthMs by mutableIntStateOf(0); private set
    var sourceRate by mutableIntStateOf(0); private set
    var channels by mutableIntStateOf(0); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    var on by mutableStateOf(false); private set
    var mixPct by mutableFloatStateOf(100f); private set
    var trimDb by mutableFloatStateOf(0f); private set
    var maxMs by mutableIntStateOf(2000); private set
    var normalize by mutableStateOf(false); private set
    var trimLead by mutableStateOf(true); private set

    private var left: FloatArray? = null
    private var right: FloatArray? = null
    private var irRate = 0
    val loaded: Boolean get() = left != null

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Call once after the engine is started. */
    suspend fun init(ctx: Context) {
        val p = prefs(ctx)
        on = p.getBoolean("on", false); mixPct = p.getFloat("mix", 100f); trimDb = p.getFloat("trim", 0f)
        maxMs = p.getInt("maxMs", 2000); normalize = p.getBoolean("norm", false); trimLead = p.getBoolean("lead", true)
        val f = File(ctx.filesDir, FILE)
        if (f.exists()) {
            val nm = p.getString("name", null)
            withContext(Dispatchers.IO) { runCatching { decodeInto(f.readBytes(), nm ?: "IR") } }
            if (loaded) pushToEngine()
        }
        pushParams()
    }

    suspend fun load(ctx: Context, uri: Uri, displayName: String) {
        busy = true; error = null
        try {
            val bytes = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024); var total = 0L
                    while (true) {
                        val n = ins.read(buf); if (n < 0) break
                        total += n; if (total > MAX_BYTES) throw IllegalArgumentException("ไฟล์ใหญ่เกิน 48 MB")
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: throw IllegalArgumentException("เปิดไฟล์ไม่ได้")
            }
            withContext(Dispatchers.IO) {
                decodeInto(bytes, displayName)
                File(ctx.filesDir, FILE).writeBytes(bytes)
            }
            prefs(ctx).edit().putString("name", displayName).apply()
            if (!pushToEngine()) throw IllegalArgumentException("ไฟล์ IR ใช้ไม่ได้")
            on = true; prefs(ctx).edit().putBoolean("on", true).apply()
            pushParams()
        } catch (e: Exception) {
            error = e.message ?: "โหลด IR ไม่สำเร็จ"
        } finally { busy = false }
    }

    fun clear(ctx: Context) {
        left = null; right = null; name = null; lengthMs = 0; sourceRate = 0; channels = 0; error = null; on = false
        File(ctx.filesDir, FILE).delete()
        prefs(ctx).edit().remove("name").putBoolean("on", false).apply()
        NativeAudioBridge.clearImpulseResponse()
        pushParams()
    }

    fun setOn(ctx: Context, v: Boolean) { on = v && loaded; prefs(ctx).edit().putBoolean("on", on).apply(); pushParams() }
    fun setMix(ctx: Context, v: Float) { mixPct = v.coerceIn(0f, 100f); prefs(ctx).edit().putFloat("mix", mixPct).apply(); pushParams() }
    fun setTrim(ctx: Context, v: Float) { trimDb = v.coerceIn(-24f, 12f); prefs(ctx).edit().putFloat("trim", trimDb).apply(); pushParams() }
    suspend fun setMaxMs(ctx: Context, v: Int) { maxMs = v; prefs(ctx).edit().putInt("maxMs", v).apply(); rebuild() }
    suspend fun setNormalize(ctx: Context, v: Boolean) { normalize = v; prefs(ctx).edit().putBoolean("norm", v).apply(); rebuild() }
    suspend fun setTrimLead(ctx: Context, v: Boolean) { trimLead = v; prefs(ctx).edit().putBoolean("lead", v).apply(); rebuild() }

    private suspend fun rebuild() { if (loaded) withContext(Dispatchers.Default) { pushToEngine() } }
    private fun pushParams() = NativeAudioBridge.setIrParams(on && loaded, mixPct, trimDb)
    private fun pushToEngine(): Boolean {
        val l = left ?: return false; val r = right ?: l
        return NativeAudioBridge.setImpulseResponse(l, r, irRate, maxMs, normalize, trimLead)
    }

    // ---------------------------------------------------------------- WAV decoding
    private fun decodeInto(b: ByteArray, label: String) {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        require(b.size > 44 && String(b, 0, 4) == "RIFF" && String(b, 8, 4) == "WAVE") { "รองรับเฉพาะไฟล์ .wav" }
        var pos = 12
        var fmtTag = 0; var ch = 0; var rate = 0; var bits = 0
        var dataOff = -1; var dataLen = 0
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4); var len = bb.getInt(pos + 4)
            if (len < 0) len = b.size - pos - 8
            val body = pos + 8
            if (id == "fmt ") {
                fmtTag = bb.getShort(body).toInt() and 0xFFFF; ch = bb.getShort(body + 2).toInt(); rate = bb.getInt(body + 4); bits = bb.getShort(body + 14).toInt()
                if (fmtTag == 0xFFFE && len >= 26) fmtTag = bb.getShort(body + 24).toInt() and 0xFFFF
            } else if (id == "data") { dataOff = body; dataLen = minOf(len, b.size - body); break }
            pos = body + len + (len and 1)
        }
        require(dataOff >= 0 && ch in 1..8 && rate >= 8000) { "ไฟล์ WAV ไม่สมบูรณ์" }
        require((fmtTag == 1 && bits in intArrayOf(8, 16, 24, 32)) || (fmtTag == 3 && bits in intArrayOf(32, 64))) { "รูปแบบ WAV นี้ไม่รองรับ ($bits bit)" }
        val bytesPer = bits / 8
        val frames = dataLen / (bytesPer * ch)
        require(frames > 16) { "IR สั้นเกินไป" }
        val l = FloatArray(frames); val r = FloatArray(frames)
        fun sample(i: Int): Float {
            val o = dataOff + i * bytesPer
            return when {
                fmtTag == 3 && bits == 32 -> bb.getFloat(o)
                fmtTag == 3 -> bb.getDouble(o).toFloat()
                bits == 8 -> ((b[o].toInt() and 0xFF) - 128) / 128f
                bits == 16 -> bb.getShort(o) / 32768f
                bits == 24 -> (((b[o + 2].toInt() shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o].toInt() and 0xFF) shl 8)) shr 8) / 8388608f
                else -> bb.getInt(o) / 2147483648f
            }
        }
        for (f in 0 until frames) {
            l[f] = sample(f * ch)
            r[f] = if (ch >= 2) sample(f * ch + 1) else l[f]
        }
        left = l; right = r; irRate = rate
        name = label; lengthMs = (frames * 1000L / rate).toInt(); sourceRate = rate; channels = minOf(ch, 2)
    }
}
