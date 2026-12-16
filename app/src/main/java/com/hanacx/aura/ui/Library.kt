package com.hanacx.aura.ui

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.AuraThemeTokens
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

data class LocalTrack(val uri: Uri, val title: String, val format: String, val artist: String = "", val lrc: Uri? = null)

object LibraryStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aura_library", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<LocalTrack> = runCatching {
        val a = JSONArray(prefs(ctx).getString("tracks", "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            LocalTrack(Uri.parse(o.getString("u")), o.getString("t"), o.getString("f"), o.optString("a"),
                o.optString("l").ifEmpty { null }?.let(Uri::parse))
        }
    }.getOrDefault(emptyList())

    fun save(ctx: Context, tracks: List<LocalTrack>) = prefs(ctx).edit().putString("tracks", JSONArray(tracks.map {
        JSONObject().put("u", it.uri.toString()).put("t", it.title).put("f", it.format).put("a", it.artist).put("l", it.lrc?.toString() ?: "")
    }).toString()).apply()

    fun persist(ctx: Context, uri: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun read(ctx: Context, uri: Uri, name: String, lrc: Uri? = null): LocalTrack {
        val m = MediaMetadataRetriever()
        val tags = runCatching {
            m.setDataSource(ctx, uri)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) to m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
        }.getOrNull()
        runCatching { m.release() }
        return LocalTrack(uri, tags?.first?.ifBlank { null } ?: name.substringBeforeLast('.'),
            name.substringAfterLast('.', "PCM").uppercase(), tags?.second.orEmpty(), lrc)
    }

    /** Walks a picked folder; a "song.lrc" next to "song.flac" is attached to it. */
    fun scan(ctx: Context, tree: Uri): List<LocalTrack> {
        val audio = setOf("flac", "wav", "mp3", "m4a", "aac", "ogg", "opus")
        val out = mutableListOf<LocalTrack>()
        val queue = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        var folders = 0
        while (queue.isNotEmpty() && folders++ < 500 && out.size < 3000) {
            val songs = mutableListOf<Pair<String, Uri>>()
            val lyrics = mutableMapOf<String, Uri>()
            runCatching {
                ctx.contentResolver.query(
                    DocumentsContract.buildChildDocumentsUriUsingTree(tree, queue.removeFirst()),
                    arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0); val name = c.getString(1) ?: continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        val ext = name.substringAfterLast('.', "").lowercase()
                        when {
                            c.getString(2) == Document.MIME_TYPE_DIR -> queue.add(id)
                            ext in audio -> songs.add(name to uri)
                            ext == "lrc" -> lyrics[name.substringBeforeLast('.').lowercase()] = uri
                        }
                    }
                }
            }
            songs.sortedBy { it.first.lowercase() }.forEach { (n, u) -> out.add(read(ctx, u, n, lyrics[n.substringBeforeLast('.').lowercase()])) }
        }
        return out
    }
}

private val STAMP = Regex("""\[(\d{1,3}):(\d{2}(?:[.:]\d{1,3})?)]""")

/** Returns (milliseconds, line). Lines without a timestamp get -1. UTF-8 with a Thai TIS-620 fallback. */
internal fun readLyrics(ctx: Context, uri: Uri): List<Pair<Long, String>> = runCatching {
    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    val utf = String(bytes, Charsets.UTF_8)
    parseLyrics((if ('\uFFFD' in utf) String(bytes, charset("TIS-620")) else utf).removePrefix("\uFEFF"))
}.getOrDefault(emptyList())

internal fun parseLyrics(text: String): List<Pair<Long, String>> = runCatching {
    val timed = text.lines().flatMap { line ->
        val words = line.replace(STAMP, "").trim()
        STAMP.findAll(line).map { m ->
            val (min, sec) = m.destructured
            (min.toLong() * 60_000 + (sec.replace(':', '.').toDouble() * 1000).toLong()) to words
        }.toList()
    }.sortedBy { it.first }
    timed.ifEmpty { text.lines().filter { it.isNotBlank() && !it.startsWith("[") }.map { -1L to it } }
}.getOrDefault(emptyList())

@Composable
private fun Lyrics(track: LocalTrack, playing: Boolean, playToken: Int, tokens: AuraThemeTokens, onPickLrc: () -> Unit) {
    val ctx = LocalContext.current
    val lines by produceState(emptyList<Pair<Long, String>>(), track.lrc) {
        value = track.lrc?.let { withContext(Dispatchers.IO) { readLyrics(ctx, it) } } ?: emptyList()
    }
    val now = PlayClock.ms(playToken, playing)
    var offset by remember(track.uri) { mutableLongStateOf(0L) }
    val current = lines.indexOfLast { it.first >= 0 && it.first <= now + offset }
    val state = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 0) state.animateScrollToItem(maxOf(0, current - 2)) }

    if (lines.isEmpty()) {
        OutlinedButton(onClick = onPickLrc) { Text("เลือกไฟล์เนื้อเพลง .lrc") }
        return
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().height(180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(lines.size) { i ->
            Text(lines[i].second, fontSize = if (i == current) 17.sp else 13.sp, fontWeight = if (i == current) FontWeight.Bold else FontWeight.Normal,
                color = if (i == current) tokens.accent else tokens.textSecondary)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { offset -= 500 }) { Text("ช้าลง 0.5 วิ") }
        OutlinedButton(onClick = { offset += 500 }) { Text("เร็วขึ้น 0.5 วิ") }
    }
}

/** Elapsed play time estimated from the wall clock: the phase1 streamer exposes no position here. */
object PlayClock {
    private var token = -1
    private var played = 0L
    private var since = 0L

    fun restart(t: Int) { token = t; played = 0; since = 0 }

    fun nowMs(): Long = played + if (since != 0L) android.os.SystemClock.elapsedRealtime() - since else 0L

    /** Jump the displayed clock to [ms] (after a seek). */
    fun seekTo(ms: Long) { played = ms; if (since != 0L) since = android.os.SystemClock.elapsedRealtime() }

    fun update(playing: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (since != 0L) played += now - since
        since = if (playing) now else 0
    }

    @Composable
    fun ms(t: Int, playing: Boolean): Long {
        var value by remember { mutableLongStateOf(0L) }
        LaunchedEffect(t, playing) {
            while (true) {
                value = if (t != token) 0 else played + if (since != 0L) android.os.SystemClock.elapsedRealtime() - since else 0
                delay(200)
            }
        }
        return value
    }
}

@Composable
fun LibraryScreen(
    tracks: List<LocalTrack>, activeIdx: Int, playing: Boolean, playToken: Int, tokens: AuraThemeTokens, alpha: Float,
    onTracks: (List<LocalTrack>) -> Unit, onPick: () -> Unit, onPlay: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            LibraryStore.persist(ctx, tree)
            scanning = true
            val found = withContext(Dispatchers.IO) { LibraryStore.scan(ctx, tree) }
            // Appended so the index of the playing track stays valid.
            onTracks((tracks + found).distinctBy { it.uri })
            scanning = false
        }
    }
    val active = tracks.getOrNull(activeIdx)
    val lrc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && active != null) {
            LibraryStore.persist(ctx, uri)
            onTracks(tracks.map { if (it.uri == active.uri) it.copy(lrc = uri) else it })
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPick, modifier = Modifier.weight(1f)) { Text("เลือกไฟล์", color = tokens.accentFg) }
            OutlinedButton(onClick = { folder.launch(null) }, modifier = Modifier.weight(1f)) { Text("สแกนโฟลเดอร์") }
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (active != null) Fold("เนื้อเพลง · ${active.title}", tokens, alpha) {
            Lyrics(active, playing, playToken, tokens) { lrc.launch(arrayOf("*/*")) }
        }
        OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("ค้นหาชื่อเพลงหรือศิลปิน (${tracks.size} เพลง)", fontSize = 13.sp) })
        val shown = tracks.withIndex().filter { it.value.title.contains(query, true) || it.value.artist.contains(query, true) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(shown) { (i, t) ->
                val shape = RoundedCornerShape(12.dp)
                Row(Modifier.fillMaxWidth().clip(shape).background(tokens.surface.copy(alpha = alpha))
                    .border(1.dp, if (i == activeIdx) tokens.accent else tokens.hairline, shape).clickable { onPlay(i) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TrackThumb(t.uri, 44.dp, tokens)
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(t.artist, t.format).filter { it.isNotBlank() }.joinToString(" • ") + if (t.lrc != null) " • LRC" else "",
                            color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
