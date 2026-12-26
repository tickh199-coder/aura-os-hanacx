package com.hanacx.aura.audio

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Facts and ID3v2 tags of a DSF file. MediaMetadataRetriever knows nothing about DSD, so this reads them directly. */
data class DsdInfo(val title: String, val artist: String, val album: String, val dsdRate: Int, val channels: Int, val durationMs: Long) {
    /** "DSD64", "DSD128" ... from the 1-bit sampling rate (2.8224 MHz = DSD64; 3.072 MHz family counted the same way). */
    val label: String get() {
        val m = if (dsdRate % 44100 == 0) dsdRate / 44100 / 64 else dsdRate / 48000 / 64
        return "DSD${(64 * m).coerceAtLeast(64)}"
    }
}

object DsdTags {
    val extensions = setOf("dsf", "dff")

    fun isDsd(name: String) = name.substringAfterLast('.', "").lowercase() in extensions

    fun read(ctx: Context, uri: Uri): DsdInfo? = runCatching {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { fis -> parse(fis.channel) }
        }
    }.getOrNull()

    private fun rd(ch: FileChannel, pos: Long, n: Int): ByteBuffer? {
        if (n <= 0 || n > 8 * 1024 * 1024) return null
        val b = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
        var p = pos
        while (b.hasRemaining()) { val r = ch.read(b, p); if (r <= 0) return null; p += r }
        b.flip(); return b
    }

    private fun parse(ch: FileChannel): DsdInfo? {
        val h = rd(ch, 0, 28) ?: return null
        val magic = ByteArray(4); h.get(magic)
        if (String(magic, Charsets.ISO_8859_1) == "DSD ") {
            val metaPtr = h.getLong(20)
            val f = rd(ch, 28, 52) ?: return null
            val ch0 = f.getInt(24); val rate = f.getInt(28); val bits = f.getLong(36)
            if (rate <= 0 || ch0 <= 0) return null
            val dur = bits * 1000L / rate
            var t = ""; var a = ""; var al = ""
            if (metaPtr > 0 && metaPtr < ch.size()) {
                val n = (ch.size() - metaPtr).coerceAtMost(4L * 1024 * 1024).toInt()
                rd(ch, metaPtr, n)?.let { tags -> Id3.parse(tags)?.let { t = it.first; a = it.second; al = it.third } }
            }
            return DsdInfo(t, a, al, rate, ch0, dur)
        }
        return null
    }
}

/** Minimal ID3v2.3/2.4 reader (title, artist, album). */
internal object Id3 {
    fun parse(b: ByteBuffer): Triple<String, String, String>? {
        if (b.remaining() < 10) return null
        val id = ByteArray(3); b.get(id)
        if (String(id, Charsets.ISO_8859_1) != "ID3") return null
        val ver = b.get().toInt(); b.get(); val flags = b.get().toInt()
        val size = sync(b.get().toInt(), b.get().toInt(), b.get().toInt(), b.get().toInt())
        if (ver < 3) return null
        val end = (10 + size).coerceAtMost(b.limit())
        if (flags and 0x40 != 0 && b.position() + 4 <= end) { // extended header
            val ex = if (ver == 4) sync(b.get().toInt(), b.get().toInt(), b.get().toInt(), b.get().toInt()) else bigInt(b)
            b.position((b.position() + ex - (if (ver == 4) 4 else 4)).coerceIn(0, end))
        }
        var title = ""; var artist = ""; var album = ""
        while (b.position() + 10 <= end) {
            val fid = ByteArray(4); b.get(fid)
            if (fid[0].toInt() == 0) break
            val fsz = if (ver == 4) sync(b.get().toInt(), b.get().toInt(), b.get().toInt(), b.get().toInt()) else bigInt(b)
            b.get(); b.get()
            if (fsz <= 0 || b.position() + fsz > end) break
            val data = ByteArray(fsz); b.get(data)
            when (String(fid, Charsets.ISO_8859_1)) {
                "TIT2" -> title = text(data); "TPE1" -> artist = text(data); "TALB" -> album = text(data)
            }
        }
        return Triple(title, artist, album)
    }

    private fun sync(a: Int, b: Int, c: Int, d: Int) = ((a and 0x7f) shl 21) or ((b and 0x7f) shl 14) or ((c and 0x7f) shl 7) or (d and 0x7f)
    private fun bigInt(b: ByteBuffer) = ((b.get().toInt() and 255) shl 24) or ((b.get().toInt() and 255) shl 16) or ((b.get().toInt() and 255) shl 8) or (b.get().toInt() and 255)

    private fun text(d: ByteArray): String {
        if (d.isEmpty()) return ""
        val body = d.copyOfRange(1, d.size)
        val s = when (d[0].toInt()) {
            1 -> String(body, Charsets.UTF_16)
            2 -> String(body, Charsets.UTF_16BE)
            3 -> String(body, Charsets.UTF_8)
            else -> {   // "Latin-1" tags in Thai libraries are often really TIS-620 / UTF-8
                val u = String(body, Charsets.UTF_8)
                if ('\uFFFD' in u) runCatching { String(body, charset("TIS-620")) }.getOrDefault(String(body, Charsets.ISO_8859_1)) else u
            }
        }
        return s.trimEnd('\u0000').trim()
    }
}
