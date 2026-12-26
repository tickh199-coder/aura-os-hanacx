package com.hanacx.aura.ui

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

data class TrackMeta(val codec: String, val rateHz: Int, val bits: Int, val kbps: Int) {
    val hiRes: Boolean get() = bits >= 24 || rateHz > 48000
    fun line(): String = if (bits == 1) listOfNotNull(codec, "%.4f MHz".format(rateHz / 1_000_000f).trimEnd('0').trimEnd('.'), "1bit").joinToString("  |  ") else listOfNotNull(
        codec.ifEmpty { null }, if (rateHz > 0) "${trimNum(rateHz / 1000f)} kHz" else null,
        if (bits > 0) "${bits}bit" else null, if (kbps > 0) "$kbps kbps" else null
    ).joinToString("  |  ")
    private fun trimNum(v: Float) = if (v % 1f == 0f) v.toInt().toString() else "%.1f".format(v)
}

/**
 * Real file facts (format, sample rate, bit depth, bitrate) and a real waveform (peak per bin from a one-off decode),
 * computed off the main thread once per track and cached. WAVE_BINS bars are enough for a seek bar.
 */
object TrackMetaStore {
    const val WAVE_BINS = 96
    private val metas = mutableStateMapOf<String, TrackMeta>()
    private val waves = mutableStateMapOf<String, FloatArray>()
    private val tried = HashSet<String>()
    private val albums = mutableStateMapOf<String, String>()
    private val albumTried = HashSet<String>()

    fun album(uri: Uri): String? = albums[uri.toString()]

    /** Reads the ALBUM tag of every track once (sequential, background) so the Album tab can group them. */
    suspend fun ensureAlbums(ctx: Context, uris: List<Uri>) = withContext(Dispatchers.IO) {
        for (u in uris) {
            val k = u.toString()
            if (!synchronized(albumTried) { albumTried.add(k) }) continue
            val dsdAlbum = com.hanacx.aura.audio.DsdTags.read(ctx, u)?.album
            if (dsdAlbum != null) { albums[k] = dsdAlbum; continue }
            val r = MediaMetadataRetriever()
            try { r.setDataSource(ctx, u); albums[k] = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty() }
            catch (_: Throwable) { albums[k] = "" } finally { runCatching { r.release() } }
        }
    }

    fun meta(uri: Uri?): TrackMeta? = uri?.let { metas[it.toString()] }
    fun wave(uri: Uri?): FloatArray? = uri?.let { waves[it.toString()] }

    suspend fun ensure(ctx: Context, uri: Uri, fmt: String) {
        val key = uri.toString()
        synchronized(tried) { if (!tried.add(key)) return }
        withContext(Dispatchers.IO) {
            runCatching { metas[key] = readMeta(ctx, uri, fmt) }
            runCatching { readWave(ctx, uri)?.let { waves[key] = it } }
        }
    }

    private fun readMeta(ctx: Context, uri: Uri, fmt: String): TrackMeta {
        if (fmt.lowercase() in com.hanacx.aura.audio.DsdTags.extensions) com.hanacx.aura.audio.DsdTags.read(ctx, uri)?.let { d ->
            return TrackMeta(d.label, d.dsdRate, 1, (d.dsdRate.toLong() * d.channels / 1000).toInt())
        }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val kbps = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L) / 1000
            var rate = 0; var bits = 0
            if (Build.VERSION.SDK_INT >= 31) {
                rate = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                bits = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: 0
            }
            if (rate == 0 || bits == 0) {
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(ctx, uri, null)
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                            if (rate == 0 && f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            if (bits == 0 && Build.VERSION.SDK_INT >= 24 && f.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                bits = when (f.getInteger(MediaFormat.KEY_PCM_ENCODING)) { 2 -> 16; 21 -> 24; 22 -> 32; 4 -> 32; else -> 0 }
                            }
                            break
                        }
                    }
                } finally { ex.release() }
            }
            return TrackMeta(fmt.uppercase(), rate, bits, kbps.toInt())
        } finally { runCatching { r.release() } }
    }

    private fun readWave(ctx: Context, uri: Uri): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var idx = -1; var f: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val tf = ex.getTrackFormat(i)
                if (tf.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { idx = i; f = tf; break }
            }
            if (idx < 0 || f == null || !f.containsKey(MediaFormat.KEY_DURATION)) return null
            val durUs = f.getLong(MediaFormat.KEY_DURATION)
            if (durUs <= 0L) return null
            ex.selectTrack(idx)
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(f, null, null, 0); codec.start()
            val bins = FloatArray(WAVE_BINS); val sq = FloatArray(WAVE_BINS); val cnt = IntArray(WAVE_BINS)
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false
            val t0 = System.nanoTime()
            while (!outDone) {
                if (System.nanoTime() - t0 > 40_000_000_000L) return null
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    if (info.size > 0) {
                        val ob = codec.getOutputBuffer(oi)!!.order(java.nio.ByteOrder.nativeOrder())
                        val sb = ob.asShortBuffer()
                        val bin = ((info.presentationTimeUs.toDouble() / durUs) * WAVE_BINS).toInt().coerceIn(0, WAVE_BINS - 1)
                        var pk = 0f; var s2 = 0f; var k = 0
                        val step = 8
                        var i = sb.position()
                        while (i < sb.limit()) { val v = abs(sb.get(i).toInt()) / 32768f; if (v > pk) pk = v; s2 += v * v; k++; i += step }
                        if (pk > bins[bin]) bins[bin] = pk
                        sq[bin] += s2; cnt[bin] += k
                    }
                    outDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(oi, false)
                }
            }
            // blend peak and RMS so the shape reads like a typical waveform, then normalise
            val out = FloatArray(WAVE_BINS) { i ->
                val rms = if (cnt[i] > 0) sqrt(sq[i] / cnt[i]) else 0f
                (0.55f * rms + 0.45f * bins[i] * 0.6f)
            }
            val mx = out.maxOrNull() ?: 0f
            if (mx < 1e-4f) return null
            return FloatArray(WAVE_BINS) { (out[it] / mx).pow(0.8f).coerceIn(0.06f, 1f) }
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; runCatching { ex.release() }
        }
    }
}
