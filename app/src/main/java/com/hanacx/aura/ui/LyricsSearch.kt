package com.hanacx.aura.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.hanacx.aura.model.AuraThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/** One lyric result from an online source. [text] is null until fetched for sources that need a second request. */
data class LyricCandidate(
    val source: String, val title: String, val artist: String, val album: String, val durationSec: Int,
    val synced: Boolean, val text: String?, val neteaseId: Long = 0L, val score: Int = 0
)

/**
 * Online lyric search in the style of the FiiO music app: the title is cleaned of tags such as "(DSD64)" or "[FLAC]",
 * several sources are asked at once (LRCLIB for western/Thai catalogues, NetEase Cloud Music for Chinese/Japanese/Korean),
 * results are ranked by title / artist / duration match with synced lyrics first, and the user can pick another result
 * or search with different keywords.
 */
object LyricsSearch {
    private val junk = Regex("""\s*[(\[（【][^)\]）】]*(dsd\s?\d*|flac|wav|dsf|dff|opus|hi-?res|remaster(ed)?|\d+\s*-?bit|\d+(\.\d+)?\s*k?hz|mono|stereo|lossless)[^)\]）】]*[)\]）】]""", RegexOption.IGNORE_CASE)
    private val lead = Regex("""^\s*\d{1,3}\s*[-._)]\s*""")

    fun cleanTitle(t: String): String = t.replace(junk, "").replace(lead, "").trim()

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun http(url: String, headers: Map<String, String> = emptyMap()): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "AURA-OS-HANACX/1.0 (https://github.com/tickh199-coder/aura-os-hanacx)")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try { if (c.responseCode != 200) null else c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }.getOrNull()

    private fun clean(s: String?) = s?.takeIf { it.isNotBlank() && it != "null" }

    private fun score(c: LyricCandidate, title: String, artist: String, durMs: Long): Int {
        var s = 0
        val t = norm(cleanTitle(title)); val ct = norm(c.title)
        if (t.isNotEmpty()) s += when { ct == t -> 40; ct.contains(t) || t.contains(ct) -> 22; else -> -25 }
        val a = norm(artist); val ca = norm(c.artist)
        if (a.isNotEmpty()) s += when { ca == a -> 15; ca.contains(a) || a.contains(ca) -> 9; else -> -6 }
        if (durMs > 0 && c.durationSec > 0) {
            val d = abs(c.durationSec - durMs / 1000.0)
            s += when { d <= 2 -> 25; d <= 5 -> 10; d > 15 -> -30; else -> 0 }
        }
        if (c.synced) s += 40
        return s
    }

    suspend fun search(title: String, artist: String, durationMs: Long): List<LyricCandidate> = withContext(Dispatchers.IO) {
        val t = cleanTitle(title)
        coroutineScope {
            val a = async { lrclib(t, artist, durationMs) }
            val b = async { netease(t, artist) }
            (a.await() + b.await())
                .map { it.copy(score = score(it, title, artist, durationMs)) }
                .distinctBy { it.source + "|" + norm(it.title) + "|" + norm(it.artist) + "|" + it.synced }
                .sortedByDescending { it.score }
        }
    }

    private fun lrcObj(o: JSONObject): LyricCandidate? {
        if (o.optBoolean("instrumental", false)) return null
        val synced = clean(o.optString("syncedLyrics"))
        val plain = clean(o.optString("plainLyrics"))
        val text = synced ?: plain ?: return null
        return LyricCandidate("LRCLIB", o.optString("trackName"), o.optString("artistName"), o.optString("albumName"), o.optDouble("duration", 0.0).toInt(), synced != null, text)
    }

    private fun lrclib(title: String, artist: String, durMs: Long): List<LyricCandidate> {
        val out = ArrayList<LyricCandidate>()
        val tq = URLEncoder.encode(title, "UTF-8"); val aq = URLEncoder.encode(artist, "UTF-8")
        if (artist.isNotBlank() && durMs > 0) {
            http("https://lrclib.net/api/get?track_name=$tq&artist_name=$aq&duration=${durMs / 1000}")?.let { runCatching { lrcObj(JSONObject(it)) }.getOrNull() }?.let { out.add(it) }
        }
        val url = if (artist.isNotBlank()) "https://lrclib.net/api/search?track_name=$tq&artist_name=$aq" else "https://lrclib.net/api/search?q=$tq"
        http(url)?.let { body ->
            runCatching { val arr = JSONArray(body); for (i in 0 until minOf(arr.length(), 12)) lrcObj(arr.getJSONObject(i))?.let(out::add) }
        }
        if (out.isEmpty() && artist.isNotBlank()) {   // the artist tag may be spelled differently: try title + artist as free text
            http("https://lrclib.net/api/search?q=" + URLEncoder.encode("$artist $title", "UTF-8"))?.let { body ->
                runCatching { val arr = JSONArray(body); for (i in 0 until minOf(arr.length(), 12)) lrcObj(arr.getJSONObject(i))?.let(out::add) }
            }
        }
        return out
    }

    private val neteaseHeaders = mapOf("Referer" to "https://music.163.com", "Cookie" to "appver=2.0.2", "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")

    private fun netease(title: String, artist: String): List<LyricCandidate> {
        val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
        val body = http("https://music.163.com/api/search/get/web?csrf_token=&hlpretag=&hlposttag=&s=$q&type=1&offset=0&total=true&limit=8", neteaseHeaders) ?: return emptyList()
        return runCatching {
            val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
            (0 until songs.length()).map { i ->
                val o = songs.getJSONObject(i)
                val ar = o.optJSONArray("artists")
                val names = (0 until (ar?.length() ?: 0)).joinToString(", ") { ar!!.getJSONObject(it).optString("name") }
                LyricCandidate("NetEase", o.optString("name"), names, o.optJSONObject("album")?.optString("name").orEmpty(), (o.optLong("duration", 0L) / 1000).toInt(), true, null, o.optLong("id"))
            }
        }.getOrDefault(emptyList())
    }

    /** The lyric text of a candidate (fetches it for sources that return only an id). */
    suspend fun textOf(c: LyricCandidate): String? = withContext(Dispatchers.IO) {
        c.text ?: if (c.neteaseId != 0L) {
            http("https://music.163.com/api/song/lyric?id=${c.neteaseId}&lv=1&kv=1&tv=-1", neteaseHeaders)
                ?.let { runCatching { JSONObject(it).optJSONObject("lrc")?.optString("lyric") }.getOrNull() }
                ?.takeIf { it.isNotBlank() }
        } else null
    }
}

/** Search-with-keywords sheet: edit title / artist, search again, and pick any result. */
@Composable
fun LyricsSearchDialog(
    initialTitle: String, initialArtist: String, durationMs: Long, tokens: AuraThemeTokens,
    onPick: (String) -> Unit, onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf(LyricsSearch.cleanTitle(initialTitle)) }
    var artist by remember { mutableStateOf(initialArtist) }
    var results by remember { mutableStateOf<List<LyricCandidate>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun run() {
        busy = true; note = ""
        scope.launch {
            val r = LyricsSearch.search(title, artist, durationMs)
            results = r; busy = false
            if (r.isEmpty()) note = "ไม่พบผลลัพธ์ (หรือไม่มีอินเทอร์เน็ต) ลองแก้ชื่อเพลง/ศิลปินแล้วค้นหาอีกครั้ง"
        }
    }
    LaunchedEffect(Unit) { run() }

    @Composable
    fun field(label: String, value: String, onChange: (String) -> Unit) {
        Column(Modifier.fillMaxWidth()) {
            Text(label, color = tokens.textMuted, fontSize = 10.sp)
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = TextStyle(color = tokens.textPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(tokens.accent),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(BorderStroke(1.dp, tokens.hairline), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 9.dp)
            )
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(20.dp)).background(tokens.chassis)
                .border(BorderStroke(1.dp, tokens.hairline), RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("ค้นหาเนื้อเพลงออนไลน์", color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            field("ชื่อเพลง", title) { title = it }
            field("ศิลปิน", artist) { artist = it }
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tokens.accent.copy(alpha = 0.9f)).clickable(enabled = !busy) { run() }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) { Text(if (busy) "กำลังค้นหา…" else "ค้นหา", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            if (note.isNotEmpty()) Text(note, color = tokens.textMuted, fontSize = 12.sp)
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(results) { c ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.05f))
                            .border(BorderStroke(1.dp, tokens.hairline), RoundedCornerShape(12.dp))
                            .clickable {
                                scope.launch {
                                    busy = true
                                    val t = LyricsSearch.textOf(c)
                                    busy = false
                                    if (t != null) onPick(t) else note = "ดึงเนื้อเพลงจากผลนี้ไม่ได้"
                                }
                            }.padding(10.dp)
                    ) {
                        Text(c.title.ifBlank { "(ไม่มีชื่อ)" }, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(c.artist, c.album).filter { it.isNotBlank() }.joinToString(" · "),
                            color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            buildString {
                                append(c.source)
                                if (c.durationSec > 0) append(" · %d:%02d".format(c.durationSec / 60, c.durationSec % 60))
                                append(if (c.synced) " · ซิงก์เวลา" else " · ไม่ซิงก์")
                            },
                            color = if (c.synced) tokens.accent else tokens.textMuted, fontSize = 10.sp
                        )
                    }
                }
            }
            Text("ปิด", color = tokens.textSecondary, fontSize = 12.sp, modifier = Modifier.align(Alignment.End).clickable { onDismiss() }.padding(6.dp))
        }
    }
}
