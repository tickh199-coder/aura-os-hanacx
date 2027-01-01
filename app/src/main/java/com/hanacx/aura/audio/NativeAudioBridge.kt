package com.hanacx.aura.audio

import android.annotation.SuppressLint
import android.content.Context
import com.hanacx.aura.ui.DiagLog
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
    /** [format]: 0 float, 1 int16, 2 int24 (packed), 3 int32. Falls back to float if the device refuses it. */
    external fun startEngineEx(sampleRate: Int, format: Int): Int
    /** The format the hardware stream really opened with (same codes as [startEngineEx]). */
    external fun outputFormat(): Int
    /** Direct USB audio (usbfs). [fd] is the open UsbDeviceConnection descriptor, [desc] its raw descriptors. Returns the rate, or -1. */
    external fun startUsbEngine(fd: Int, desc: ByteArray, sampleRate: Int): Int
    /** Blocks on the calling thread while the USB stream runs; returns after stopEngine() or unplug. */
    external fun usbRun()
    /** Master gain 0..1 for the own-driver USB path (1.0 = untouched, bit-perfect). */
    external fun setUsbVolume(gain: Float)
    /** Highest PCM rate the DAC's playback alternates accept, read from its descriptors (0 = unknown). */
    external fun usbMaxPcmRate(fd: Int, desc: ByteArray): Int
    external fun usbStats(): String
    external fun usbDescribe(fd: Int, desc: ByteArray): String
    external fun stopEngine()
    /** Pushes frames [frameOffset, frameOffset + frameCount) of interleaved stereo [samples]; returns frames accepted (<= 4096 per call). */
    external fun pushPcmDeck(deck: Int, samples: FloatArray, frameOffset: Int, frameCount: Int, sourceSampleRate: Int): Int
    /** Pads the tail so the last samples of a track play out through the resampler kernel. */
    external fun endOfStream(deck: Int)
    external fun setActiveDeck(deck: Int, crossfadeMs: Int)
    external fun clearDeck(deck: Int)
    external fun setCaptureMode(enabled: Boolean)
    /** Click-free pause/resume inside the engine (output goes silent within ~12 ms). */
    external fun setPaused(paused: Boolean)
    external fun updateDspVector(vec: FloatArray)
    external fun readTelemetry(outData: FloatArray): Boolean
    external fun readEngineInfo(outData: FloatArray): Boolean
    external fun rearmDsp()
    external fun setImpulseResponse(left: FloatArray, right: FloatArray, irSampleRate: Int, maxMs: Int, normalize: Boolean, trimLead: Boolean): Boolean
    external fun clearImpulseResponse()
    external fun setIrParams(on: Boolean, mixPct: Float, trimDb: Float)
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
    val captureActive: Boolean = false,
    val underrunFrames: Long = 0,
    val sourceRateHz: Int = 0,
    val bufferedMs: Int = 0,
    val dspCpuPeakUs: Int = 0
) {
    val latencyMs: Float
        get() = if (sampleRateHz > 0) (bufferFrames.toFloat() / sampleRateHz.toFloat()) * 1000f else 0f
}

/** [outBuf] must hold at least 12 floats. */
fun readAudioRouteSnapshot(context: Context, outBuf: FloatArray): AudioRouteSnapshot {
    if (outBuf.size < 12 || !NativeAudioBridge.readEngineInfo(outBuf)) return AudioRouteSnapshot()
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
        captureActive = outBuf[7] > 0.5f,
        underrunFrames = outBuf[8].toLong().coerceAtLeast(0),
        sourceRateHz = outBuf[9].toInt().coerceAtLeast(0),
        bufferedMs = outBuf[10].toInt().coerceAtLeast(0),
        dspCpuPeakUs = outBuf[11].toInt().coerceAtLeast(0)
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
    companion object {
        /** Last decoder description, for the diagnostic report ("FLAC · 96000 Hz · 2ch · 24-bit · in-app decoder"). */
        @Volatile var lastSourceInfo: String = ""
        /** Decode speed of the in-app decoder: time per block against the real-time budget, ring-full waits. */
        @Volatile var decodeStats: String = ""
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var decodeJob: Job? = null
    @Volatile private var generation = 0

    /** Pausing is done inside the native engine, so it is silent immediately instead of after the decoded look-ahead drains. */
    @Volatile var isPaused = false
        set(value) {
            field = value
            NativeAudioBridge.setPaused(value)
        }
    /** Last time the live-stream decoder made progress; the stall guard drops a connection that is open but silent. */
    @Volatile private var progressMs = 0L
    @Volatile var currentPositionMs = 0L
    @Volatile var durationMs = 0L
    @Volatile private var pendingSeekMs = -1L
    /** Asks the running decoder to jump to [ms]; applied between two decode blocks. */
    fun seekTo(ms: Long) { pendingSeekMs = ms.coerceAtLeast(0L) }
    /** Human-readable description of what the decoder really produced, e.g. "audio/flac · 96000 Hz · 2ch · FLOAT". */
    @Volatile var sourceInfo: String = ""
        private set

    fun playUri(uri: Uri, deck: Int = 0, crossfadeMs: Int = 0, onEnded: () -> Unit = {}) {
        NativeAudioBridge.setCaptureMode(false)
        playSource(deck, crossfadeMs, 0, onEnded, {}, uri) { extractor ->
            extractor.setDataSource(context, uri, null)
        }
    }

    fun playUrl(url: String, deck: Int = 0, onFailed: () -> Unit = {}) {
        NativeAudioBridge.setCaptureMode(false)
        playSource(deck, 0, 6, {}, onFailed) { extractor ->
            extractor.setDataSource(url)
        }
    }

    private fun playSource(
        deck: Int,
        crossfadeMs: Int,
        retries: Int,
        onEnded: () -> Unit,
        onFailed: () -> Unit = {},
        nativeUri: Uri? = null,
        configureSource: (MediaExtractor) -> Unit
    ) {
        // The previous decoder must be completely finished before the new one touches the deck; otherwise both
        // push into the same ring buffer (overlapping audio / nothing playable after a track or station change).
        val prev = decodeJob
        prev?.cancel()
        val myGen = ++generation
        pendingSeekMs = -1L
        isPaused = false
        decodeJob = scope.launch {
            prev?.join()
            if (myGen != generation) return@launch
            NativeAudioBridge.clearDeck(deck)
            var attempt = 0
            var everPlayed = false
            while (isActive) {
                val runStart = System.currentTimeMillis()
                // FLAC / WAV / DSD files go through the in-app decoder first (full bit depth, any rate, DSD support);
                // null means "not one of those" and the platform decoder takes over exactly as before.
                val finished = (if (nativeUri != null) decodeNative(deck, crossfadeMs, nativeUri) else null)
                    ?: decodeGuarded(deck, crossfadeMs, configureSource, live = retries > 0)
                if (!isActive) return@launch
                if (finished) {
                    // Let the last decoded audio actually play before announcing the end (auto-next must not cut the tail).
                    NativeAudioBridge.endOfStream(deck)
                    val info = FloatArray(12)
                    var guard = 0
                    while (isActive && guard++ < 400) {
                        if (!NativeAudioBridge.readEngineInfo(info) || info[10] < 15f) break
                        delay(40)
                    }
                    if (retries == 0) { withContext(Dispatchers.Main) { if (myGen == generation) onEnded() }; return@launch }
                }
                // Live streams: reconnect after a drop instead of going silent. Exponential back-off with jitter, waits for the
                // network to come back, resets once a connection has held for a while, and gives up only after ~30 quick failures.
                if (retries == 0) return@launch
                val ranFor = System.currentTimeMillis() - runStart
                if (ranFor > 5_000L) everPlayed = true
                if (ranFor > 20_000L) attempt = 0
                attempt++
                // A station that has never produced audio is most likely dead/unsupported: stop after 4 tries and say so.
                if (attempt > (if (everPlayed) 30 else 4)) {
                    DiagLog.log("NET", "stream gave up after $attempt quick failures (everPlayed=$everPlayed)")
                    withContext(Dispatchers.Main) { if (myGen == generation) onFailed() }
                    return@launch
                }
                if (!NetWatch.online) {
                    DiagLog.log("NET", "offline (${NetWatch.kind}) — waiting for the network")
                    val waited = NetWatch.awaitOnline()
                    if (!isActive) return@launch
                    DiagLog.log("NET", "network back (${NetWatch.kind}) after ${waited / 1000}s — reconnecting")
                    attempt = 1
                }
                val back = minOf(15_000L, 1000L shl minOf(attempt - 1, 4)) + (Math.random() * 600).toLong()
                DiagLog.log("NET", "stream dropped — reconnect #$attempt in ${back} ms (${NetWatch.kind})")
                val epochBefore = NetWatch.epoch
                var waitedMs = 0L
                while (isActive && waitedMs < back && NetWatch.epoch == epochBefore) { delay(200); waitedMs += 200 }   // a network switch retries at once
            }
        }
    }

    /**
     * Live streams only: MediaExtractor's network reads cannot be interrupted, so a server that accepts the connection and then goes
     * silent would freeze playback forever. The decode runs as its own job; when it makes no progress for 15 s it is abandoned
     * (the stuck read dies with its socket later) and the caller reconnects through the normal back-off path.
     */
    private suspend fun decodeGuarded(deck: Int, crossfadeMs: Int, configureSource: (MediaExtractor) -> Unit, live: Boolean): Boolean {
        if (!live) return decodeOnce(deck, crossfadeMs, configureSource)
        progressMs = System.currentTimeMillis()
        val run = scope.async(Dispatchers.IO) { decodeOnce(deck, crossfadeMs, configureSource) }
        try {
            while (run.isActive) {
                delay(1500)
                val idle = System.currentTimeMillis() - progressMs
                if (!isPaused && idle > 15_000L) {
                    DiagLog.log("NET", "stream stalled for ${idle / 1000}s (connected but no data) — dropping it and reconnecting")
                    run.cancel()
                    return false
                }
            }
            return run.await()
        } finally {
            if (run.isActive) run.cancel()
        }
    }

    /** In-app decode of FLAC/WAV/DSD. Returns null when the file is not one of those (or cannot be opened), true at normal end. */
    private suspend fun decodeNative(deck: Int, crossfadeMs: Int, uri: Uri): Boolean? {
        val fd = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.detachFd() }.getOrNull() ?: return null
        val h = NativeDecoder.open(fd)
        if (h == 0L) {
            // Say why a DSD file did not open instead of letting the platform decoder produce noise or silence.
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { ins ->
                    val head = ByteArray(8192); val n = ins.read(head).coerceAtLeast(0)
                    val magic = String(head, 0, minOf(4, n), Charsets.ISO_8859_1)
                    if (magic == "DSD " || magic == "FRM8") {
                        val dst = String(head, 0, n, Charsets.ISO_8859_1).contains("DST ")
                        lastSourceInfo = if (dst) "DSD (DFF) ถูกบีบอัดแบบ DST — ตัวถอดรหัสในแอปยังไม่รองรับ" else "DSD เปิดไม่ได้ (ไฟล์เสียหายหรืออัตราไม่รองรับ)"
                        sourceInfo = lastSourceInfo
                    }
                }
            }
            return null
        }
        try {
            val info = IntArray(4)
            if (!NativeDecoder.info(h, info)) return null
            val rate = info[0]
            val total = NativeDecoder.totalFrames(h)
            durationMs = if (total > 0 && rate > 0) total * 1000L / rate else 0L
            sourceInfo = "${NativeDecoder.kindName(info[3])} · $rate Hz · ${info[1]}ch · " +
                (if (info[3] == 3) "DSD→PCM" else "${info[2]}-bit") + " · in-app decoder"
            lastSourceInfo = sourceInfo
            HiResDirect.onSourceRate(rate)
            NativeAudioBridge.setActiveDeck(deck, crossfadeMs)
            val pcm = FloatArray(4096 * 2)
            var statN = 0; var statSumNs = 0L; var statMaxNs = 0L; var statWaits = 0; var statLastLog = System.currentTimeMillis()
            while (currentCoroutineContext().isActive) {
                progressMs = System.currentTimeMillis()
                val seek = pendingSeekMs
                if (seek >= 0L) {
                    pendingSeekMs = -1L
                    NativeDecoder.seek(h, seek * rate / 1000L)
                    NativeAudioBridge.clearDeck(deck)
                    NativeAudioBridge.setActiveDeck(deck, 0)
                }
                val t0 = System.nanoTime()
                val n = NativeDecoder.read(h, pcm, 4096)
                val dt = System.nanoTime() - t0
                statN++; statSumNs += dt; if (dt > statMaxNs) statMaxNs = dt
                if (n <= 0) return true
                currentPositionMs = NativeDecoder.position(h) * 1000L / rate
                var offset = 0
                while (offset < n && currentCoroutineContext().isActive) {
                    val want = min(4096, n - offset)
                    val pushed = NativeAudioBridge.pushPcmDeck(deck, pcm, offset, want, rate)
                    offset += pushed
                    if (pushed < want) { statWaits++; delay(6) }   // ring is full: the engine is playing it out
                }
                val nowMs = System.currentTimeMillis()
                if (nowMs - statLastLog >= 5000 && statN > 0) {
                    val budgetMs = 4096_000.0 / rate
                    val avg = statSumNs / statN / 1e6; val mx = statMaxNs / 1e6
                    decodeStats = "avg %.2f ms, max %.2f ms per 4096-frame block (real-time budget %.1f ms → %.0fx faster than playback), ring-full waits %d".format(avg, mx, budgetMs, budgetMs / avg.coerceAtLeast(0.001), statWaits)
                    if (mx > budgetMs * 0.8) DiagLog.log("DEC", "slow decode block: max %.1f ms vs budget %.1f ms".format(mx, budgetMs))
                    statN = 0; statSumNs = 0; statMaxNs = 0; statWaits = 0; statLastLog = nowMs
                }
            }
            return false
        } finally {
            NativeDecoder.close(h)
        }
    }

    /** Decodes one source start to end. Returns true when it reached end-of-stream normally. */
    private suspend fun decodeOnce(deck: Int, crossfadeMs: Int, configureSource: (MediaExtractor) -> Unit): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            configureSource(extractor)
            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            extractor.selectTrack(trackIndex)
            val fmt = extractor.getTrackFormat(trackIndex)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return false
            var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            durationMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L

            // "audio/raw" (WAV/AIFF) is passed through untouched: KEY_PCM_ENCODING there describes the INPUT bytes.
            // Forcing FLOAT on it made 16/24-bit WAV decode as pure noise. Every other codec may be asked for float output.
            val isRaw = mime == MediaFormat.MIMETYPE_AUDIO_RAW
            var enc = AudioFormat.ENCODING_PCM_16BIT
            if (isRaw) {
                if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                runCatching { fmt.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT) }
            }
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()

            HiResDirect.onSourceRate(sr)
            NativeAudioBridge.setActiveDeck(deck, crossfadeMs)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var pcm = FloatArray(8192 * 2)

            while (currentCoroutineContext().isActive && !outputDone) {
                progressMs = System.currentTimeMillis()
                val seek = pendingSeekMs
                if (seek >= 0L) {
                    pendingSeekMs = -1L
                    val target = if (durationMs > 0) seek.coerceAtMost(durationMs - 200L).coerceAtLeast(0L) else seek
                    runCatching {
                        extractor.seekTo(target * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        inputDone = false
                        NativeAudioBridge.clearDeck(deck)
                        NativeAudioBridge.setActiveDeck(deck, 0)
                    }
                }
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
                        // The decoder is the only reliable source for rate / channels / sample format
                        // (HE-AAC doubles the rate, some decoders downmix or ignore the float request).
                        val of = codec.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        enc = if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                              else AudioFormat.ENCODING_PCM_16BIT
                        sourceInfo = "$mime · $sr Hz · ${ch}ch · ${encName(enc)} · MediaCodec"
                        lastSourceInfo = sourceInfo
                        HiResDirect.onSourceRate(sr)
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        currentPositionMs = info.presentationTimeUs / 1000L

                        if (info.size > 0) {
                            val bytesPerFrame = bytesPerSample(enc) * ch
                            val frames = info.size / bytesPerFrame
                            if (pcm.size < frames * 2) pcm = FloatArray(frames * 2)
                            toStereoFloat(outBuf, frames, ch, enc, pcm)
                            var offset = 0
                            while (offset < frames && currentCoroutineContext().isActive) {
                                val want = min(4096, frames - offset)
                                val pushed = NativeAudioBridge.pushPcmDeck(deck, pcm, offset, want, sr)
                                offset += pushed
                                if (pushed < want) delay(6)   // ring is full: the engine is playing it out
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            return outputDone
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun bytesPerSample(enc: Int): Int = when (enc) {
        AudioFormat.ENCODING_PCM_8BIT -> 1
        AudioFormat.ENCODING_PCM_FLOAT -> 4
        21 -> 3          // ENCODING_PCM_24BIT_PACKED (API 31)
        22 -> 4          // ENCODING_PCM_32BIT (API 31)
        else -> 2        // 16-bit
    }

    private fun encName(enc: Int) = when (enc) {
        AudioFormat.ENCODING_PCM_8BIT -> "PCM8"
        AudioFormat.ENCODING_PCM_FLOAT -> "FLOAT"
        21 -> "PCM24"
        22 -> "PCM32"
        else -> "PCM16"
    }

    /** Converts interleaved PCM of any supported width / channel count to interleaved stereo float in [out]. */
    private fun toStereoFloat(buf: ByteBuffer, frames: Int, ch: Int, enc: Int, out: FloatArray) {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        val base = buf.position()
        val bps = bytesPerSample(enc)

        fun sample(frame: Int, c: Int): Float {
            val i = base + (frame * ch + c) * bps
            return when (enc) {
                AudioFormat.ENCODING_PCM_FLOAT -> buf.getFloat(i)
                AudioFormat.ENCODING_PCM_8BIT -> ((buf.get(i).toInt() and 0xFF) - 128) / 128f
                21 -> {
                    val v = (buf.get(i).toInt() and 0xFF) or ((buf.get(i + 1).toInt() and 0xFF) shl 8) or (buf.get(i + 2).toInt() shl 16)
                    v / 8388608f
                }
                22 -> buf.getInt(i) / 2147483648f
                else -> buf.getShort(i) / 32768f
            }
        }

        for (f in 0 until frames) {
            val l: Float
            val r: Float
            when {
                ch == 1 -> { l = sample(f, 0); r = l }
                ch == 2 -> { l = sample(f, 0); r = sample(f, 1) }
                else -> {
                    // Android channel order: FL FR FC LFE BL BR (SL SR) ... Fold centre and surrounds into the front pair.
                    val fl = sample(f, 0); val fr = sample(f, 1)
                    val fc = if (ch > 2) sample(f, 2) else 0f
                    val bl = if (ch > 4) sample(f, 4) else 0f
                    val br = if (ch > 5) sample(f, 5) else 0f
                    val norm = 1f / 2.4142f
                    l = (fl + 0.7071f * fc + 0.7071f * bl) * norm
                    r = (fr + 0.7071f * fc + 0.7071f * br) * norm
                }
            }
            out[f * 2] = l
            out[f * 2 + 1] = r
        }
    }

    fun stop() {
        val stopGen = ++generation
        val j = decodeJob
        j?.cancel()
        NativeAudioBridge.clearDeck(0)
        isPaused = false
        // A cancelled decoder may still push one last block before it notices; wipe it once the job has really finished
        // so no tail of the old track leaks into radio / app capture started right after.
        if (j != null && j.isActive) scope.launch { j.join(); if (stopGen == generation) NativeAudioBridge.clearDeck(0) }
    }

    /** Built-in measurement sources (like the web build's Pink Noise / Sine Sweep): 1 = pink noise, 2 = log sine sweep, 3 = 1 kHz tone. */
    fun playTestSignal(kind: Int, sampleRate: Int, deck: Int = 0) {
        NativeAudioBridge.setCaptureMode(false)
        val prev = decodeJob
        prev?.cancel()
        val myGen = ++generation
        isPaused = false
        val sr = sampleRate.coerceIn(8000, 192000)
        sourceInfo = when (kind) { 1 -> "test · pink noise · $sr Hz"; 2 -> "test · log sweep 20 Hz–20 kHz · $sr Hz"; else -> "test · 1 kHz sine · $sr Hz" }
        decodeJob = scope.launch {
            prev?.join()
            if (myGen != generation) return@launch
            NativeAudioBridge.clearDeck(deck)
            NativeAudioBridge.setActiveDeck(deck, 0)
            val block = 2048
            val buf = FloatArray(block * 2)
            var b0L = 0f; var b1L = 0f; var b2L = 0f; var b3L = 0f; var b4L = 0f; var b5L = 0f; var b6L = 0f
            var b0R = 0f; var b1R = 0f; var b2R = 0f; var b3R = 0f; var b4R = 0f; var b5R = 0f; var b6R = 0f
            val rnd = java.util.Random(0x51D3)
            var n = 0L
            val sweepSec = 12.0; val gapSec = 1.5
            val loopLen = ((sweepSec + gapSec) * sr).toLong()
            var phase = 0.0
            while (isActive) {
                for (i in 0 until block) {
                    var l = 0f; var r = 0f
                    when (kind) {
                        1 -> { // Paul Kellet pink filter, independent channels, about -18 dBFS RMS
                            val wl = rnd.nextFloat() * 2f - 1f; val wr = rnd.nextFloat() * 2f - 1f
                            b0L = 0.99886f * b0L + wl * 0.0555179f; b1L = 0.99332f * b1L + wl * 0.0750759f; b2L = 0.96900f * b2L + wl * 0.1538520f
                            b3L = 0.86650f * b3L + wl * 0.3104856f; b4L = 0.55000f * b4L + wl * 0.5329522f; b5L = -0.7616f * b5L - wl * 0.0168980f
                            l = (b0L + b1L + b2L + b3L + b4L + b5L + b6L + wl * 0.5362f) * 0.05f; b6L = wl * 0.115926f
                            b0R = 0.99886f * b0R + wr * 0.0555179f; b1R = 0.99332f * b1R + wr * 0.0750759f; b2R = 0.96900f * b2R + wr * 0.1538520f
                            b3R = 0.86650f * b3R + wr * 0.3104856f; b4R = 0.55000f * b4R + wr * 0.5329522f; b5R = -0.7616f * b5R - wr * 0.0168980f
                            r = (b0R + b1R + b2R + b3R + b4R + b5R + b6R + wr * 0.5362f) * 0.05f; b6R = wr * 0.115926f
                        }
                        2 -> {
                            val t = (n % loopLen).toDouble() / sr
                            if (t < sweepSec) {
                                val f0 = 20.0; val f1 = 20000.0; val k = Math.log(f1 / f0)
                                // phase of an exponential sweep: 2*pi*f0*T/k * (e^(t k / T) - 1)
                                phase = 2.0 * Math.PI * f0 * sweepSec / k * (Math.exp(t * k / sweepSec) - 1.0)
                                val fade = minOf(1.0, minOf(t / 0.05, (sweepSec - t) / 0.05)).toFloat()
                                l = (Math.sin(phase) * 0.25 * fade).toFloat(); r = l
                            }
                        }
                        else -> {
                            phase += 2.0 * Math.PI * 1000.0 / sr
                            if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI
                            l = (Math.sin(phase) * 0.1).toFloat(); r = l   // -20 dBFS
                        }
                    }
                    buf[i * 2] = l; buf[i * 2 + 1] = r
                    n++
                }
                var off = 0
                while (off < block && isActive) {
                    val want = block - off
                    val pushed = NativeAudioBridge.pushPcmDeck(deck, buf, off, want, sr)
                    if (pushed > 0) off += pushed
                    if (pushed < want) delay(6)   // ring is full: the engine is playing it out
                }
            }
        }
    }
}

class AuraAppCaptureSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var record: AudioRecord? = null
    private var projection: MediaProjection? = null
    private var projCallback: MediaProjection.Callback? = null
    private var job: Job? = null

    @Volatile var inputLevelDb: Float = -60f
        private set
    @Volatile private var capReads = 0L
    @Volatile private var capPeakEver = 0f
    @Volatile private var capT0 = 0L
    @Volatile private var capFirstAudioMs = -1L
    /** One-line capture health summary for the diagnostic log (reads delivered, loudest sample ever seen, time to first sound). */
    fun captureEverHadAudio(): Boolean = capFirstAudioMs >= 0
    fun captureStats(): String {
        val pk = if (capPeakEver > 1e-5f) "%.1f".format(20f * log10(capPeakEver)) else "-inf"
        return "reads=$capReads peakEver=${pk}dBFS firstAudio=${if (capFirstAudioMs < 0) "never" else "${capFirstAudioMs}ms"}"
    }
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
            stop()
            onError("กรุณาอนุญาตสิทธิ์ RECORD_AUDIO และ MediaProjection ก่อนเริ่มจับเสียง")
        } catch (e: Exception) {
            stop()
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
            stop()
            onError("กรุณาอนุญาตสิทธิ์ RECORD_AUDIO ก่อนเริ่มจับเสียง")
        } catch (e: Exception) {
            stop()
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
        capReads = 0; capPeakEver = 0f; capFirstAudioMs = -1L; capT0 = System.currentTimeMillis()
        NativeAudioBridge.clearDeck(0)
        NativeAudioBridge.setCaptureMode(true)   // engine switches to drift-compensated reading for live input
        NativeAudioBridge.setActiveDeck(0, 0)
        rec.startRecording()
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            throw IllegalStateException("AudioRecord did not start (another app may block playback capture)")
        }

        running = true
        job = scope.launch {
          try {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }   // keep the feeder ahead of the output callback
            val floatBuf = FloatArray(512)   // 256 stereo frames ≈ 5 ms: small reads keep capture latency low
            val shortBuf = ShortArray(512)
            while (isActive && running && rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                if (useFloat) {
                    val read = rec.read(floatBuf, 0, floatBuf.size, AudioRecord.READ_BLOCKING)
                    if (read > 0) {
                        updateInputMeter(floatBuf, read)
                        pushAll(floatBuf, read / 2, sr)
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
                        pushAll(floatBuf, read / 2, sr)
                    } else if (read < 0) {
                        withContext(Dispatchers.Main) { onError("Capture read error ($read)") }
                        break
                    }
                }
            }
          } finally {
            // The AudioRecord is released HERE, on the capture thread, after its last read has returned. Releasing it
            // from stop() while a blocking read was still in flight is what could leave the audio path broken.
            runCatching { rec.stop() }
            runCatching { rec.release() }
          }
        }
    }

    @Volatile private var running = false

    private fun pushAll(buf: FloatArray, frames: Int, sr: Int) {
        var off = 0
        var stalls = 0
        while (off < frames && stalls < 3 && running) {
            val n = NativeAudioBridge.pushPcmDeck(0, buf, off, frames - off, sr)
            if (n <= 0) { stalls++; Thread.sleep(2) } else off += n
        }
    }

    private fun updateInputMeter(buf: FloatArray, count: Int) {
        var peak = 0f
        for (i in 0 until count) {
            val a = abs(buf[i])
            if (a > peak) peak = a
        }
        capReads++
        if (peak > capPeakEver) capPeakEver = peak
        if (peak > 1e-4f && capFirstAudioMs < 0) capFirstAudioMs = System.currentTimeMillis() - capT0
        val db = if (peak > 1e-4f) (20f * log10(peak)).coerceIn(-60f, 0f) else -60f
        inputLevelDb = inputLevelDb * 0.7f + db * 0.3f
    }

    fun stop() {
        val wasRunning = running || job != null
        running = false                       // pushAll() stops feeding the deck immediately
        job?.cancel()
        job = null
        runCatching { record?.stop() }        // unblocks a pending read; the capture thread releases the record itself
        record = null
        NativeAudioBridge.setCaptureMode(false)
        if (wasRunning) {
            // Leave the engine exactly as a fresh start: no stale live audio, no limiter/loudness state from the capture.
            NativeAudioBridge.clearDeck(0)
            NativeAudioBridge.clearDeck(1)
            NativeAudioBridge.setPaused(false)
            NativeAudioBridge.rearmDsp()
        }
        projCallback?.let { cb -> runCatching { projection?.unregisterCallback(cb) } }
        runCatching { projection?.stop() }
        projection = null
        projCallback = null
        inputLevelDb = -60f
    }
}
