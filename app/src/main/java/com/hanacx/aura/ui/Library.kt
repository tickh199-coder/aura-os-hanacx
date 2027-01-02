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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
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

data class LocalTrack(val uri: Uri, val title: String, val format: String, val artist: String = "", val lrc: Uri? = null, val sig: String = "") {
    /** Same file picked twice (or found in two folders): identical file name and byte size. Falls back to the URI when unknown. */
    val dupKey: String get() = if (sig.isNotBlank()) sig else uri.toString()
}

/** Removes repeated files, keeping the first occurrence of each. */
fun List<LocalTrack>.dedupe(): List<LocalTrack> = distinctBy { it.dupKey }

object LibraryStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aura_library", Context.MODE_PRIVATE)

    fun load(ctx: Context): List<LocalTrack> = runCatching {
        val a = JSONArray(prefs(ctx).getString("tracks", "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            LocalTrack(Uri.parse(o.getString("u")), o.getString("t"), o.getString("f"), o.optString("a"),
                o.optString("l").ifEmpty { null }?.let(Uri::parse), o.optString("g"))
        }.dedupe()
    }.getOrDefault(emptyList())

    fun save(ctx: Context, tracks: List<LocalTrack>) = prefs(ctx).edit().putString("tracks", JSONArray(tracks.map {
        JSONObject().put("u", it.uri.toString()).put("t", it.title).put("f", it.format).put("a", it.artist).put("l", it.lrc?.toString() ?: "").put("g", it.sig)
    }).toString()).apply()

    fun persist(ctx: Context, uri: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun read(ctx: Context, uri: Uri, name: String, lrc: Uri? = null): LocalTrack {
        val m = MediaMetadataRetriever()
        val dsd = if (com.hanacx.aura.audio.DsdTags.isDsd(name)) com.hanacx.aura.audio.DsdTags.read(ctx, uri) else null
        val tags = if (dsd != null) dsd.title to dsd.artist else runCatching {
            m.setDataSource(ctx, uri)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) to m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
        }.getOrNull()
        runCatching { m.release() }
        // Opus / Ogg: the platform reader often returns nothing, so read the Vorbis comments ourselves
        val emb = if (dsd == null && tags?.first.isNullOrBlank() && name.substringAfterLast('.', "").lowercase() in setOf("opus", "ogg", "oga"))
            com.hanacx.aura.audio.EmbeddedTags.read(ctx, uri) else null
        val size = runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }
        }.getOrNull() ?: 0L
        return LocalTrack(uri, tags?.first?.ifBlank { null } ?: emb?.title?.ifBlank { null } ?: name.substringBeforeLast('.'),
            name.substringAfterLast('.', "PCM").uppercase(), tags?.second?.ifBlank { null } ?: emb?.artist.orEmpty(), lrc,
            if (size > 0) "${name.lowercase()}|$size" else "")
    }

    /** Walks a picked folder; a "song.lrc" next to "song.flac" is attached to it. */
    fun scan(ctx: Context, tree: Uri): List<LocalTrack> {
        val audio = setOf("flac", "wav", "mp3", "m4a", "aac", "ogg", "opus", "dsf", "dff", "wma", "mka", "amr", "3gp", "aif", "aiff", "aifc", "wv")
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

private enum class LibTab(val label: String) { SONGS("Songs"), ARTIST("Artist"), ALBUM("Album"), FOLDER("Folder") }

private fun folderOf(u: Uri): String = runCatching {
    val id = DocumentsContract.getDocumentId(u)           // e.g. primary:Music/Album/file.flac
    val path = id.substringAfter(':', id)
    path.substringBeforeLast('/', "").ifEmpty { "/" }
}.getOrDefault("ไฟล์ที่เลือก")

@Composable
private fun TrackRowCard(t: LocalTrack, active: Boolean, playing: Boolean, tokens: AuraThemeTokens, alpha: Float, onPlay: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val bar = tokens.accent
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(tokens.surface.copy(alpha = alpha))
            .border(if (active) 1.5.dp else 1.dp, if (active) tokens.strong else tokens.hairline, shape)
            .drawBehind { if (active) drawRoundRect(bar, androidx.compose.ui.geometry.Offset(0f, 14.dp.toPx()), androidx.compose.ui.geometry.Size(4.5.dp.toPx(), size.height - 28.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())) }
            .clickable { onPlay() }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackThumb(t.uri, 58.dp, tokens)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (active) EqBars(tokens.accent, playing, Modifier.size(width = 14.dp, height = 12.dp))
                Text(t.title, color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
            Text(
                listOf(t.artist, t.format).filter { it.isNotBlank() }.joinToString(" • ") + if (t.lrc != null) " • LRC" else "",
                color = tokens.textSecondary, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (active) tokens.accent else Color.Transparent)
                .border(1.dp, if (active) tokens.accent else tokens.strong, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Icon(
                if (active && playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                null, tint = if (active) tokens.accentFg else tokens.textPrimary, modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun LibButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tokens: AuraThemeTokens, alpha: Float, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.height(54.dp).clip(shape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.strong, shape)
            .bounceClick(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        androidx.compose.material3.Icon(icon, null, tint = tokens.textPrimary, modifier = Modifier.size(22.dp))
        Text(label, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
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
    var tab by remember { mutableStateOf(LibTab.SONGS) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            LibraryStore.persist(ctx, tree)
            scanning = true
            val found = withContext(Dispatchers.IO) { LibraryStore.scan(ctx, tree) }
            // Appended so the index of the playing track stays valid.
            onTracks((tracks + found).dedupe())
            scanning = false
        }
    }
    LaunchedEffect(tab, tracks.size) { if (tab == LibTab.ALBUM) TrackMetaStore.ensureAlbums(ctx, tracks.map { it.uri }) }

    val shown = tracks.withIndex().filter { query.isBlank() || it.value.title.contains(query, true) || it.value.artist.contains(query, true) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val sShape = RoundedCornerShape(18.dp)
            Row(
                Modifier.weight(1f).height(54.dp).clip(sShape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, sShape).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.Icon(Icons.Rounded.Search, null, tint = tokens.textSecondary, modifier = Modifier.size(22.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.weight(1f),
                    textStyle = androidx.compose.ui.text.TextStyle(color = tokens.textPrimary, fontSize = 15.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(tokens.accent),
                    decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (query.isEmpty()) Text("ค้นหาเพลง ศิลปิน...", color = tokens.textMuted, fontSize = 15.sp, maxLines = 1); inner() } }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibButton(Icons.Rounded.FolderOpen, "สแกนโฟลเดอร์", tokens, alpha) { folder.launch(null) }
            LibButton(Icons.Rounded.LibraryMusic, "เลือกไฟล์", tokens, alpha, onPick)
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(20.dp)).padding(5.dp)) {
            SlidingPillRow(LibTab.entries.size, tab.ordinal, tokens, Modifier.fillMaxWidth().height(46.dp), 4.dp, 15.dp) { i, sel ->
                val fg by androidx.compose.animation.animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, androidx.compose.animation.core.tween(200), label = "libTab")
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(15.dp)).bounceClick { tab = LibTab.entries[i] }, contentAlignment = Alignment.Center) {
                    Text(LibTab.entries[i].label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
            if (tab == LibTab.SONGS) {
                items(shown, key = { it.value.uri.toString() }) { (i, t) -> TrackRowCard(t, i == activeIdx, playing && i == activeIdx, tokens, alpha) { onPlay(i) } }
            } else {
                val groups = shown.groupBy { (_, t) ->
                    when (tab) {
                        LibTab.ARTIST -> t.artist.ifBlank { "ไม่ทราบศิลปิน" }
                        LibTab.ALBUM -> TrackMetaStore.album(t.uri)?.ifBlank { null } ?: "ไม่ทราบอัลบั้ม"
                        else -> folderOf(t.uri)
                    }
                }.toList().sortedBy { it.first.lowercase() }
                groups.forEach { (name, list) ->
                    val key = "${tab.name}:$name"
                    val open = expanded[key] ?: (query.isNotBlank())
                    item(key = "h$key") {
                        val shape = RoundedCornerShape(20.dp)
                        Row(
                            Modifier.fillMaxWidth().clip(shape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, shape)
                                .clickable { expanded[key] = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            androidx.compose.material3.Icon(
                                when (tab) { LibTab.ARTIST -> Icons.Rounded.Person; LibTab.ALBUM -> Icons.Rounded.Album; else -> Icons.Rounded.Folder },
                                null, tint = tokens.textSecondary, modifier = Modifier.size(24.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(name, color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${list.size} เพลง", color = tokens.textSecondary, fontSize = 12.sp)
                            }
                            androidx.compose.material3.Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = tokens.textSecondary)
                        }
                    }
                    if (open) items(list, key = { "$key|${it.value.uri}" }) { (i, t) -> TrackRowCard(t, i == activeIdx, playing && i == activeIdx, tokens, alpha) { onPlay(i) } }
                }
            }
        }
    }
}
