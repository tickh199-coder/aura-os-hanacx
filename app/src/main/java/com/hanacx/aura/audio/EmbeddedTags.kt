package com.hanacx.aura.audio

import android.content.Context
import android.net.Uri
import android.util.Base64
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Cover picture and lyrics found inside the audio file itself. */
class EmbeddedInfo(val cover: ByteArray?, val lyrics: String?, val title: String = "", val artist: String = "", val album: String = "")

/**
 * Reads embedded cover art and lyrics from the containers the platform's MediaMetadataRetriever does not handle well:
 *   DSF   – ID3v2 block at the end of the file (APIC picture, USLT / SYLT lyrics)
 *   Opus / Ogg Vorbis – Vorbis comments (METADATA_BLOCK_PICTURE, LYRICS / UNSYNCEDLYRICS)
 *   FLAC  – PICTURE and VORBIS_COMMENT blocks
 *   MP3   – ID3v2 at the start (lyrics only matter here; the platform already finds the cover)
 * Synchronised lyrics (SYLT) are converted to LRC text so the normal lyric parser can show them in time.
 */
object EmbeddedTags {
    private val cache = object : LinkedHashMap<String, EmbeddedInfo?>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, EmbeddedInfo?>?) = size > 6
    }

    fun read(ctx: Context, uri: Uri): EmbeddedInfo? {
        val key = uri.toString()
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val r = runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { parse(it.channel) }
            }
        }.getOrNull()
        synchronized(cache) { cache[key] = r }
        return r
    }

    private fun rd(ch: FileChannel, pos: Long, n: Int): ByteBuffer? {
        if (n < 0 || n > 24 * 1024 * 1024 || pos < 0) return null
        val b = ByteBuffer.allocate(n)
        var p = pos
        while (b.hasRemaining()) { val r = ch.read(b, p); if (r <= 0) return null; p += r }
        b.flip(); return b
    }

    private fun parse(ch: FileChannel): EmbeddedInfo? {
        val h = rd(ch, 0, ch.size().coerceAtMost(28L).toInt()) ?: return null
        if (h.limit() < 12) return null
        val m = String(h.array(), 0, 4, Charsets.ISO_8859_1)
        return when {
            m == "DSD " -> {
                val ptr = if (h.limit() >= 28) h.order(ByteOrder.LITTLE_ENDIAN).getLong(20) else 0L
                if (ptr <= 0 || ptr >= ch.size()) null else rd(ch, ptr, (ch.size() - ptr).coerceAtMost(24L * 1024 * 1024).toInt())?.let(::id3)
            }
            m.startsWith("ID3") -> {
                val sz = syncsafe(h.array(), 6) + 10
                rd(ch, 0, sz.coerceAtMost(24 * 1024 * 1024))?.let(::id3)
            }
            m == "fLaC" -> flac(ch)
            m == "OggS" -> ogg(ch)
            else -> null
        }
    }

    // ------------------------------------------------------------------ ID3v2
    private fun syncsafe(a: ByteArray, o: Int) = ((a[o].toInt() and 0x7f) shl 21) or ((a[o + 1].toInt() and 0x7f) shl 14) or ((a[o + 2].toInt() and 0x7f) shl 7) or (a[o + 3].toInt() and 0x7f)
    private fun be32(a: ByteArray, o: Int) = ((a[o].toInt() and 255) shl 24) or ((a[o + 1].toInt() and 255) shl 16) or ((a[o + 2].toInt() and 255) shl 8) or (a[o + 3].toInt() and 255)

    private fun decode(enc: Int, d: ByteArray, from: Int, to: Int): String {
        if (to <= from) return ""
        val cs = when (enc) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> null }
        if (cs != null) return String(d, from, to - from, cs).trimEnd('\u0000')
        val u = String(d, from, to - from, Charsets.UTF_8)
        return (if ('\uFFFD' in u) runCatching { String(d, from, to - from, charset("TIS-620")) }.getOrDefault(String(d, from, to - from, Charsets.ISO_8859_1)) else u).trimEnd('\u0000')
    }

    /** Index just after the terminator of the string starting at [from] (two zero bytes for UTF-16). */
    private fun skipTerm(enc: Int, d: ByteArray, from: Int): Int {
        var i = from
        if (enc == 1 || enc == 2) { while (i + 1 < d.size && !(d[i].toInt() == 0 && d[i + 1].toInt() == 0)) i += 2; return minOf(d.size, i + 2) }
        while (i < d.size && d[i].toInt() != 0) i++
        return minOf(d.size, i + 1)
    }

    private fun id3(b: ByteBuffer): EmbeddedInfo? {
        val a = b.array(); val n = b.limit()
        if (n < 10 || String(a, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
        val ver = a[3].toInt(); val flags = a[5].toInt()
        if (ver < 3) return null
        val end = minOf(n, 10 + syncsafe(a, 6))
        var p = 10
        if (flags and 0x40 != 0 && p + 4 <= end) p += (if (ver == 4) syncsafe(a, p) else be32(a, p) + 4)
        var cover: ByteArray? = null; var lyrics: String? = null; var synced: String? = null
        var title = ""; var artist = ""; var album = ""
        var coverRank = 99
        while (p + 10 <= end) {
            if (a[p].toInt() == 0) break
            val id = String(a, p, 4, Charsets.ISO_8859_1)
            val sz = if (ver == 4) syncsafe(a, p + 4) else be32(a, p + 4)
            val fs = p + 10; val fe = fs + sz
            if (sz <= 0 || fe > n) break
            when (id) {
                "TIT2" -> title = decode(a[fs].toInt(), a, fs + 1, fe)
                "TPE1" -> artist = decode(a[fs].toInt(), a, fs + 1, fe)
                "TALB" -> album = decode(a[fs].toInt(), a, fs + 1, fe)
                "APIC" -> {
                    val enc = a[fs].toInt()
                    var i = fs + 1
                    while (i < fe && a[i].toInt() != 0) i++      // mime (always Latin-1)
                    i++
                    if (i < fe) {
                        val type = a[i].toInt() and 255; i++
                        i = skipTerm(enc, a, i)
                        // front cover (3) wins, then "other" (0); anything else only if nothing better was found
                        val rank = when (type) { 3 -> 0; 0 -> 1; else -> 2 }
                        if (i < fe && rank < coverRank) { cover = a.copyOfRange(i, fe); coverRank = rank }
                    }
                }
                "USLT" -> {
                    val enc = a[fs].toInt()
                    val i = skipTerm(enc, a, fs + 4)
                    val t = decode(enc, a, i, fe)
                    if (t.isNotBlank() && lyrics == null) lyrics = t
                }
                "SYLT" -> if (synced == null) synced = syltToLrc(a, fs, fe)
            }
            p = fe
        }
        val text = synced ?: lyrics
        if (cover == null && text == null && title.isEmpty() && artist.isEmpty() && album.isEmpty()) return null
        return EmbeddedInfo(cover, text, title, artist, album)
    }

    private fun syltToLrc(a: ByteArray, fs: Int, fe: Int): String? {
        val enc = a[fs].toInt()
        val fmt = a[fs + 4].toInt()            // 2 = milliseconds, 1 = MPEG frames (not convertible)
        if (fmt != 2) return null
        var i = skipTerm(enc, a, fs + 6)
        val sb = StringBuilder()
        while (i < fe) {
            val s = i
            i = skipTerm(enc, a, i)
            if (i + 4 > fe) break
            val txt = decode(enc, a, s, i).trim('\n', '\r')
            val ms = be32(a, i).toLong() and 0xffffffffL
            i += 4
            if (txt.isBlank()) continue
            sb.append(String.format("[%02d:%02d.%02d]%s\n", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 10, txt))
        }
        return sb.toString().ifBlank { null }
    }

    // ------------------------------------------------------------------ Vorbis comments / FLAC picture
    private fun le32(a: ByteArray, o: Int) = (a[o].toInt() and 255) or ((a[o + 1].toInt() and 255) shl 8) or ((a[o + 2].toInt() and 255) shl 16) or ((a[o + 3].toInt() and 255) shl 24)

    private fun flacPicture(a: ByteArray, from: Int, to: Int): ByteArray? {
        var p = from
        if (p + 8 > to) return null
        p += 4                                       // picture type
        val ml = be32(a, p); p += 4 + ml
        if (ml < 0 || p + 4 > to) return null
        val dl = be32(a, p); p += 4 + dl
        if (dl < 0 || p + 20 > to) return null
        p += 16                                      // width, height, depth, colours
        val len = be32(a, p); p += 4
        return if (len > 0 && p + len <= to) a.copyOfRange(p, p + len) else null
    }

    private fun vorbisComments(a: ByteArray, from: Int, to: Int): EmbeddedInfo? {
        var p = from
        if (p + 4 > to) return null
        p += 4 + le32(a, p)                          // vendor
        if (p + 4 > to) return null
        val cnt = le32(a, p); p += 4
        var cover: ByteArray? = null; var lyrics: String? = null; var title = ""; var artist = ""; var album = ""
        var i = 0
        while (i++ < cnt && p + 4 <= to) {
            val l = le32(a, p); p += 4
            if (l < 0 || p + l > to) break
            val s = String(a, p, l, Charsets.UTF_8); p += l
            val eq = s.indexOf('=')
            if (eq <= 0) continue
            val v = s.substring(eq + 1)
            when (s.substring(0, eq).uppercase()) {
                "METADATA_BLOCK_PICTURE" -> if (cover == null) runCatching { val d = Base64.decode(v, Base64.DEFAULT); cover = flacPicture(d, 0, d.size) }
                "COVERART" -> if (cover == null) cover = runCatching { Base64.decode(v, Base64.DEFAULT) }.getOrNull()
                "LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "LYRICS_SYNCED" -> if (lyrics == null || v.contains("[0")) lyrics = v
                "TITLE" -> title = v; "ARTIST" -> artist = v; "ALBUM" -> album = v
            }
        }
        if (cover == null && lyrics == null && title.isEmpty() && artist.isEmpty() && album.isEmpty()) return null
        return EmbeddedInfo(cover, lyrics?.takeIf { it.isNotBlank() }, title, artist, album)
    }

    private fun flac(ch: FileChannel): EmbeddedInfo? {
        var pos = 4L
        var cover: ByteArray? = null; var vc: EmbeddedInfo? = null
        while (pos + 4 <= ch.size()) {
            val hd = rd(ch, pos, 4) ?: break
            val type = hd.get(0).toInt() and 0x7f; val last = hd.get(0).toInt() and 0x80 != 0
            val len = ((hd.get(1).toInt() and 255) shl 16) or ((hd.get(2).toInt() and 255) shl 8) or (hd.get(3).toInt() and 255)
            if (type == 4 || type == 6) {
                val body = rd(ch, pos + 4, len) ?: break
                if (type == 4) vc = vorbisComments(body.array(), 0, len)
                else if (cover == null) cover = flacPicture(body.array(), 0, len)
            }
            pos += 4 + len
            if (last) break
        }
        if (cover == null && vc == null) return null
        return EmbeddedInfo(cover ?: vc?.cover, vc?.lyrics, vc?.title.orEmpty(), vc?.artist.orEmpty(), vc?.album.orEmpty())
    }

    // ------------------------------------------------------------------ Ogg (Opus / Vorbis)
    /** Collects the second packet of the first logical stream (OpusTags / Vorbis comment header) across pages. */
    private fun ogg(ch: FileChannel): EmbeddedInfo? {
        var pos = 0L
        val pkt = java.io.ByteArrayOutputStream()
        var packetNo = 0
        var serial = Int.MIN_VALUE
        while (pos + 27 <= ch.size() && pkt.size() < 24 * 1024 * 1024) {
            val h = rd(ch, pos, 27) ?: return null
            if (String(h.array(), 0, 4, Charsets.ISO_8859_1) != "OggS") return null
            val ser = le32(h.array(), 14)
            val nseg = h.get(26).toInt() and 255
            val seg = rd(ch, pos + 27, nseg) ?: return null
            var bodyLen = 0; for (i in 0 until nseg) bodyLen += seg.get(i).toInt() and 255
            val body = rd(ch, pos + 27 + nseg, bodyLen) ?: return null
            pos += 27L + nseg + bodyLen
            if (serial == Int.MIN_VALUE) serial = ser
            if (ser != serial) continue
            var off = 0
            for (i in 0 until nseg) {
                val l = seg.get(i).toInt() and 255
                if (packetNo == 1) pkt.write(body.array(), off, l)
                off += l
                if (l < 255) {
                    if (packetNo == 1) {
                        val d = pkt.toByteArray()
                        val start = when {
                            d.size > 8 && String(d, 0, 8, Charsets.ISO_8859_1) == "OpusTags" -> 8
                            d.size > 7 && d[0].toInt() == 3 && String(d, 1, 6, Charsets.ISO_8859_1) == "vorbis" -> 7
                            else -> return null
                        }
                        return vorbisComments(d, start, d.size)
                    }
                    packetNo++
                }
            }
        }
        return null
    }
}
