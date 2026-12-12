package com.hanacx.aura.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

object NativeAudioBridge {
    init { System.loadLibrary("aura_audio") }

    external fun startEngine(sampleRate: Int): Int
    external fun stopEngine()
    external fun pushPcmDeck(deck: Int, samples: FloatArray, frameCount: Int, sourceSampleRate: Int): Int
    external fun setActiveDeck(deck: Int, crossfadeMs: Int)
    external fun clearDeck(deck: Int)
    external fun setCaptureMode(enabled: Boolean)
    external fun updateDspVector(vec: FloatArray)
    external fun readTelemetry(outData: FloatArray): Boolean
    external fun readEngineInfo(outData: FloatArray): Boolean
    external fun rearmDsp()
}

data class AudioRouteSnapshot(
    val routeName: String = "System Speaker",
    val routeKind: String = "SPEAKER",
    val sampleRateHz: Int = 48000,
    val burstFrames: Int = 192,
    val bufferFrames: Int = 384,
    val exclusive: Boolean = false,
    val aaudio: Boolean = true,
    val xRuns: Int = 0,
    val dspCpuUs: Int = 0,
    val captureActive: Boolean = false
) {
    val latencyMs: Float
        get() = if (sampleRateHz > 0) (bufferFrames.toFloat() / sampleRateHz.toFloat()) * 1000f else 0f
}

fun readAudioRouteSnapshot(context: Context, outBuf: FloatArray): AudioRouteSnapshot {
    NativeAudioBridge.readEngineInfo(outBuf)
    val am = context.getSystemService(AudioManager::class.java)
    val outputs = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: emptyArray()
    val preferred = outputs.firstOrNull {
        it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
    } ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: outputs.firstOrNull()

    val (kind, fallbackName) = when (preferred?.type) {
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB DAC" to "USB Audio DAC"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm / WIRED" to "Wired Headphones"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "BT A2DP" to "Bluetooth Audio"
        AudioDeviceInfo.TYPE_HDMI -> "HDMI" to "HDMI Output"
        else -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && preferred?.type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                "LE AUDIO" to "Bluetooth LE Audio"
            } else {
                "SPEAKER" to "Internal Speaker"
            }
        }
    }
    val deviceLabel = preferred?.productName?.toString()?.takeIf { it.isNotBlank() } ?: fallbackName
    return AudioRouteSnapshot(
        routeName = deviceLabel,
        routeKind = kind,
        sampleRateHz = outBuf[0].toInt().coerceAtLeast(8000),
        burstFrames = outBuf[1].toInt().coerceAtLeast(1),
        bufferFrames = outBuf[2].toInt().coerceAtLeast(1),
        exclusive = outBuf[3] > 0.5f,
        aaudio = outBuf[4] > 0.5f,
        xRuns = outBuf[5].toInt().coerceAtLeast(0),
        dspCpuUs = outBuf[6].toInt().coerceAtLeast(0),
        captureActive = outBuf[7] > 0.5f
    )
}

data class RadioStation(
    val name: String,
    val url: String,
    val country: String,
    val codec: String,
    val bitrate: Int
)

object RadioBrowserClient {
    private val hosts = listOf("de1.api.radio-browser.info", "nl1.api.radio-browser.info", "at1.api.radio-browser.info")

    suspend fun search(countryCode: String, query: String): List<RadioStation> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val cc = if (countryCode == "GLOBAL") "" else "&countrycode=$countryCode"
        val path = "/json/stations/search?limit=35&hidebroken=true&order=clickcount&reverse=true$cc" +
            (if (q.isNotEmpty()) "&name=$q" else "")

        for (host in hosts) {
            try {
                val conn = (URL("https://$host$path").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 4500
                    setRequestProperty("User-Agent", "AURA-OS-HANACX/3.1")
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().readText()
                    val arr = JSONArray(body)
                    val out = ArrayList<RadioStation>(arr.length())
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val streamUrl = obj.optString("url_resolved").ifBlank { obj.optString("url") }
                        if (streamUrl.startsWith("http")) {
                            out += RadioStation(
                                name = obj.optString("name", "Radio").trim(),
                                url = streamUrl.trim(),
                                country = obj.optString("countrycode", countryCode),
                                codec = obj.optString("codec", "MP3").uppercase(),
                                bitrate = obj.optInt("bitrate", 128)
                            )
                        }
                    }
                    if (out.isNotEmpty()) return@withContext out
                }
            } catch (_: Exception) {}
        }
        emptyList()
    }
}

class AuraTrackStreamer(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var decodeJob: Job? = null
    @Volatile var isPaused = false
    @Volatile var currentPositionMs = 0L
    @Volatile var durationMs = 0L

    fun playUri(uri: Uri, deck: Int = 0, crossfadeMs: Int = 0, onEnded: () -> Unit = {}) {
        NativeAudioBridge.setCaptureMode(false)
        playSource(deck, crossfadeMs, onEnded) { extractor ->
            extractor.setDataSource(context, uri, null)
        }
    }

    fun playUrl(url: String, deck: Int = 0) {
        NativeAudioBridge.setCaptureMode(false)
        playSource(deck, 0, {}) { extractor ->
            extractor.setDataSource(url)
        }
    }

    private fun playSource(
        deck: Int,
        crossfadeMs: Int,
        onEnded: () -> Unit,
        configureSource: (MediaExtractor) -> Unit
    ) {
        decodeJob?.cancel()
        NativeAudioBridge.clearDeck(deck)
        isPaused = false
        decodeJob = scope.launch {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                configureSource(extractor)
                val trackIndex = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: return@launch
                extractor.selectTrack(trackIndex)
                val fmt = extractor.getTrackFormat(trackIndex)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return@launch
                val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                durationMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L

                runCatching { fmt.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT) }
                codec = MediaCodec.createDecoderByType(mime)
                codec.configure(fmt, null, null, 0)
                codec.start()

                NativeAudioBridge.setActiveDeck(deck, crossfadeMs)
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var isFloatOut = false

                while (isActive && !outputDone) {
                    if (isPaused) { delay(20); continue }

                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(5_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 5_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val of = codec.outputFormat
                            isFloatOut = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)!!
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            currentPositionMs = info.presentationTimeUs / 1000L

                            if (info.size > 0) {
                                val stereoFloats = toStereoFloat(outBuf, ch, isFloatOut)
                                val frames = stereoFloats.size / 2
                                var offset = 0
                                while (offset < frames && isActive) {
                                    val chunkFrames = min(4096, frames - offset)
                                    val slice = stereoFloats.copyOfRange(offset * 2, (offset + chunkFrames) * 2)
                                    val pushed = NativeAudioBridge.pushPcmDeck(deck, slice, chunkFrames, sr)
                                    offset += pushed
                                    if (pushed < chunkFrames) delay(6)
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                        }
                    }
                }
                if (outputDone && isActive) withContext(Dispatchers.Main) { onEnded() }
            } catch (_: Exception) {
            } finally {
                runCatching { codec?.stop(); codec?.release() }
                runCatching { extractor.release() }
            }
        }
    }

    private fun toStereoFloat(buf: ByteBuffer, ch: Int, isFloat: Boolean): FloatArray {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        return if (isFloat) {
            val fb = buf.asFloatBuffer()
            val raw = FloatArray(fb.remaining())
            fb.get(raw)
            if (ch == 2) raw
            else FloatArray((raw.size / ch) * 2).also { out ->
                for (i in 0 until raw.size / ch) {
                    out[i * 2] = raw[i * ch]
                    out[i * 2 + 1] = if (ch > 1) raw[i * ch + 1] else raw[i * ch]
                }
            }
        } else {
            val sb = buf.asShortBuffer()
            val raw = ShortArray(sb.remaining())
            sb.get(raw)
            val frames = raw.size / ch
            FloatArray(frames * 2).also { out ->
                for (i in 0 until frames) {
                    val l = raw[i * ch] / 32768f
                    val r = if (ch > 1) raw[i * ch + 1] / 32768f else l
                    out[i * 2] = l
                    out[i * 2 + 1] = r
                }
            }
        }
    }

    fun stop() { decodeJob?.cancel() }
}

class AuraAppCaptureSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var record: AudioRecord? = null
    private var projection: MediaProjection? = null
    private var projCallback: MediaProjection.Callback? = null
    private var job: Job? = null

    @Volatile var inputLevelDb: Float = -60f
        private set
    @Volatile var activeSampleRate: Int = 48000
        private set

    @SuppressLint("MissingPermission")
    fun startAppCapture(
        proj: MediaProjection,
        sampleRate: Int = 48000,
        onStoppedExternally: () -> Unit = {},
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onError("ต้องใช้ Android 10 ขึ้นไปเพื่อจับเสียงจากแอปอื่น")
            return
        }
        stop()
        try {
            val cb = object : MediaProjection.Callback() {
                override fun onStop() {
                    stop()
                    Handler(Looper.getMainLooper()).post { onStoppedExternally() }
                }
            }
            proj.registerCallback(cb, Handler(Looper.getMainLooper()))
            projection = proj
            projCallback = cb

            val cfg = AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .addMatchingUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .excludeUid(Process.myUid()) // Feedback-loop guard: never capture AURA OS output
                .build()

            val sr = if (sampleRate >= 44100) sampleRate else 48000
            activeSampleRate = sr

            val (rec, useFloat) = createStereoRecord(sr, cfg, audioSource = null)
            startStreamingRecord(rec, sr, useFloat, onError)
        } catch (se: SecurityException) {
            onError("กรุณาอนุญาตสิทธิ์ RECORD_AUDIO และ MediaProjection ก่อนเริ่มจับเสียง")
        } catch (e: Exception) {
            onError(e.message ?: "ไม่สามารถเริ่มจับเสียงแอปอื่นได้")
        }
    }

    @SuppressLint("MissingPermission")
    fun startMicOrLineCapture(sampleRate: Int = 48000, onError: (String) -> Unit) {
        stop()
        try {
            val sr = if (sampleRate >= 44100) sampleRate else 48000
            activeSampleRate = sr
            val sources = intArrayOf(
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
            var created: Pair<AudioRecord, Boolean>? = null
            for (src in sources) {
                created = runCatching { createStereoRecord(sr, null, audioSource = src) }.getOrNull()
                if (created != null && created.first.state == AudioRecord.STATE_INITIALIZED) break
                created?.first?.release()
                created = null
            }
            if (created == null) {
                onError("ไม่สามารถเปิดอินพุตไมโครโฟนหรือ Line-In ได้")
                return
            }
            startStreamingRecord(created.first, sr, created.second, onError)
        } catch (se: SecurityException) {
            onError("กรุณาอนุญาตสิทธิ์ RECORD_AUDIO ก่อนเริ่มจับเสียง")
        } catch (e: Exception) {
            onError(e.message ?: "ไม่สามารถเริ่มจับเสียงไมโครโฟนได้")
        }
    }

    @SuppressLint("MissingPermission")
    private fun createStereoRecord(
        sr: Int,
        captureCfg: AudioPlaybackCaptureConfiguration?,
        audioSource: Int?
    ): Pair<AudioRecord, Boolean> {
        val tryFormats = listOf(AudioFormat.ENCODING_PCM_FLOAT to true, AudioFormat.ENCODING_PCM_16BIT to false)
        var lastErr: Exception? = null

        for ((enc, isFloat) in tryFormats) {
            try {
                val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_STEREO, enc)
                if (minBuf <= 0) continue
                val fmt = AudioFormat.Builder()
                    .setEncoding(enc)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build()

                val builder = AudioRecord.Builder()
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(max(minBuf * 2, 4096))

                if (captureCfg != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.setAudioPlaybackCaptureConfig(captureCfg)
                } else if (audioSource != null) {
                    builder.setAudioSource(audioSource)
                }

                val rec = builder.build()
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec to isFloat
                }
                rec.release()
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: IllegalStateException("AudioRecord initialization failed")
    }

    private fun startStreamingRecord(
        rec: AudioRecord,
        sr: Int,
        useFloat: Boolean,
        onError: (String) -> Unit
    ) {
        record = rec
        NativeAudioBridge.clearDeck(0)
        NativeAudioBridge.setCaptureMode(true)
        NativeAudioBridge.setActiveDeck(0, 0)
        rec.startRecording()

        job = scope.launch {
            val floatBuf = FloatArray(1024)
            val shortBuf = ShortArray(1024)
            while (isActive && rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                if (useFloat) {
                    val read = rec.read(floatBuf, 0, floatBuf.size, AudioRecord.READ_BLOCKING)
                    if (read > 0) {
                        updateInputMeter(floatBuf, read)
                        NativeAudioBridge.pushPcmDeck(0, floatBuf, read / 2, sr)
                    } else if (read < 0) {
                        withContext(Dispatchers.Main) { onError("Capture read error ($read)") }
                        break
                    }
                } else {
                    val read = rec.read(shortBuf, 0, shortBuf.size, AudioRecord.READ_BLOCKING)
                    if (read > 0) {
                        for (i in 0 until read) {
                            floatBuf[i] = shortBuf[i] / 32768f
                        }
                        updateInputMeter(floatBuf, read)
                        NativeAudioBridge.pushPcmDeck(0, floatBuf, read / 2, sr)
                    } else if (read < 0) {
                        withContext(Dispatchers.Main) { onError("Capture read error ($read)") }
                        break
                    }
                }
            }
        }
    }

    private fun updateInputMeter(buf: FloatArray, count: Int) {
        var peak = 0f
        for (i in 0 until count) {
            val a = abs(buf[i])
            if (a > peak) peak = a
        }
        val db = if (peak > 1e-4f) (20f * log10(peak)).coerceIn(-60f, 0f) else -60f
        inputLevelDb = inputLevelDb * 0.7f + db * 0.3f
    }

    fun stop() {
        job?.cancel()
        job = null
        NativeAudioBridge.setCaptureMode(false)
        runCatching { record?.stop(); record?.release() }
        record = null
        projCallback?.let { cb -> runCatching { projection?.unregisterCallback(cb) } }
        runCatching { projection?.stop() }
        projection = null
        projCallback = null
        inputLevelDb = -60f
    }
}
