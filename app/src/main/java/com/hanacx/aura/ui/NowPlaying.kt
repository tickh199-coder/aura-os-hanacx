package com.hanacx.aura.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.EngineTelemetry
import com.hanacx.aura.ui.theme.DualNeedleVuMeter
import com.hanacx.aura.model.AuraThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

val STAGE_BGS = listOf(
    Color(0xFFF2EEE3), Color(0xFFD9C4A0), Color(0xFFE8CFCF), Color(0xFFC9D5EA),   // light
    Color(0xFF1B1D24), Color(0xFF0F1A33), Color(0xFF0E2A1E), Color(0xFF2A1018)    // dark
)

/** Now-Playing "transparency / background" settings (same names, ranges and defaults as the web drawer). */
object NowPlayingLook {
    private const val P = "hx_np"
    var lyricsGlass by mutableIntStateOf(22)      // 6..70
    var npOpacity by mutableIntStateOf(100)       // 30..100
    var clearBehind by mutableStateOf(false)
    var ambientOn by mutableStateOf(true)
    var ambient by mutableIntStateOf(45)          // 0..80
    var coverBg by mutableStateOf(false)
    var coverInt by mutableIntStateOf(85)         // 20..100
    var coverBlur by mutableIntStateOf(14)        // 0..50
    var lyricsOn by mutableStateOf(true)
    var autoLyrics by mutableStateOf(true)        // look for missing lyrics online by itself
    var vuOn by mutableStateOf(false)
    var lufsOn by mutableStateOf(false)
    var coverStyle by mutableStateOf("picdisc")
    var coverMotion by mutableStateOf(true)
    var stageBg by mutableIntStateOf(0)           // 0 none · 1 auto (from cover) · 2.. preset colours

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)
        lyricsGlass = p.getInt("lg", 22).coerceIn(6, 70)
        npOpacity = p.getInt("op", 100).coerceIn(30, 100)
        clearBehind = p.getBoolean("cb", false)
        ambientOn = p.getBoolean("ao", true)
        ambient = p.getInt("am", 45).coerceIn(0, 80)
        coverBg = p.getBoolean("cv", false)
        coverInt = p.getInt("ci", 85).coerceIn(20, 100)
        coverBlur = p.getInt("cl", 14).coerceIn(0, 50)
        lyricsOn = p.getBoolean("ly", true)
        autoLyrics = p.getBoolean("al", true)
        vuOn = p.getBoolean("vu2", false)
        lufsOn = p.getBoolean("lu2", false)
        coverStyle = p.getString("cs", "picdisc") ?: "picdisc"
        coverMotion = p.getBoolean("cm", true)
        stageBg = p.getInt("sb", 0).coerceIn(0, STAGE_BGS.size + 2)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit()
            .putInt("lg", lyricsGlass).putInt("op", npOpacity).putBoolean("cb", clearBehind)
            .putBoolean("ao", ambientOn).putInt("am", ambient).putBoolean("cv", coverBg)
            .putInt("ci", coverInt).putInt("cl", coverBlur).putBoolean("ly", lyricsOn).putBoolean("al", autoLyrics).putBoolean("vu2", vuOn).putBoolean("lu2", lufsOn)
            .putString("cs", coverStyle).putBoolean("cm", coverMotion).putInt("sb", stageBg).apply()
    }

    fun reset(ctx: Context) {
        lyricsGlass = 22; npOpacity = 100; clearBehind = false; ambientOn = true; ambient = 45
        coverBg = false; coverInt = 85; coverBlur = 14; vuOn = false; lufsOn = false
        coverStyle = "picdisc"; coverMotion = true; stageBg = 0
        save(ctx)
    }
}

/** Online lyrics (LRCLIB) with an on-disk cache. */
object OnlineLyrics {
    private val mem = mutableStateMapOf<String, String>()
    private fun file(ctx: Context, key: String) = File(File(ctx.filesDir, "lyrics").also { it.mkdirs() }, "${key.hashCode().toUInt()}.lrc")

    fun cached(ctx: Context, key: String): String? =
        mem[key] ?: runCatching { file(ctx, key).takeIf { it.exists() }?.readText()?.also { mem[key] = it } }.getOrNull()

    fun store(ctx: Context, key: String, text: String) { runCatching { file(ctx, key).writeText(text) }; mem[key] = text }

    private fun miss(ctx: Context, key: String) = File(file(ctx, key).path + ".miss")
    /** True when an automatic search for this song found nothing in the last 3 days (avoids asking again at every play). */
    fun missedRecently(ctx: Context, key: String): Boolean =
        runCatching { miss(ctx, key).let { it.exists() && System.currentTimeMillis() - it.lastModified() < 3L * 86400_000 } }.getOrDefault(false)
    fun clearMiss(ctx: Context, key: String) { runCatching { miss(ctx, key).delete() } }

    /** Best match automatically (a confident one only), saved to the cache. Returns the lyric text or null. */
    suspend fun fetch(ctx: Context, key: String, title: String, artist: String, durationMs: Long = 0L): String? {
        val best = runCatching { LyricsSearch.search(title, artist, durationMs).firstOrNull { it.score >= 45 } }.getOrNull()
        val text = best?.let { LyricsSearch.textOf(it) }
        if (text == null) { runCatching { miss(ctx, key).writeText("0") }; return null }
        store(ctx, key, text); clearMiss(ctx, key)
        return text
    }
}

private fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NowPlayingScreen(
    title: String,
    subtitle: String,
    track: LocalTrack?,
    isRadio: Boolean,
    radioIcon: String?,
    radioStreamUrl: String = "",
    isPlaying: Boolean,
    playToken: Int,
    durationMs: Long,
    shuffleOn: Boolean,
    sleepMin: Int,
    abHolding: Boolean,
    telemetry: EngineTelemetry,
    tokens: AuraThemeTokens,
    onClose: () -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShuffle: () -> Unit,
    onSeek: (Long) -> Unit,
    onSleep: () -> Unit,
    onOpenLab: () -> Unit,
    onOpenVisuals: () -> Unit,
    onAddSongs: () -> Unit,
    onScanFolder: () -> Unit,
    onLyricsFile: (Uri) -> Unit,
    onCover: (Uri) -> Unit,
    onAbHoldChange: (Boolean) -> Unit,
    route: com.hanacx.aura.audio.AudioRouteSnapshot? = null
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val look = NowPlayingLook
    LaunchedEffect(Unit) { look.load(ctx) }
    var menu by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    // ---- art ----
    val artUri = TrackArt.current
    LaunchedEffect(artUri) { if (artUri != null) TrackArt.ensure(ctx, artUri) }
    LaunchedEffect(track?.uri) { if (track != null) TrackMetaStore.ensure(ctx, track.uri, track.format) }
    val radioLogo = rememberRadioLogo(if (isRadio) radioIcon else null, if (isRadio) radioStreamUrl else "")
    val art = if (isRadio) null else (TrackArt.get(artUri) ?: AuraImages.get(AuraImageKind.COVER))

    // ---- lyrics ----
    val key = track?.uri?.toString().orEmpty()
    val fromFile by produceState(emptyList<Pair<Long, String>>(), track?.lrc) {
        value = track?.lrc?.let { withContext(Dispatchers.IO) { readLyrics(ctx, it) } } ?: emptyList()
    }
    // lyrics stored inside the file itself (ID3 USLT/SYLT, Vorbis LYRICS) – used when no .lrc file is attached
    val inFile by produceState(emptyList<Pair<Long, String>>(), track?.uri) {
        value = track?.uri?.let { u -> withContext(Dispatchers.IO) { com.hanacx.aura.audio.EmbeddedTags.read(ctx, u)?.lyrics?.let { parseLyrics(it) } } } ?: emptyList()
    }
    val online = if (key.isNotEmpty()) OnlineLyrics.cached(ctx, key) else null
    val lines = remember(fromFile, inFile, online) {
        if (fromFile.isNotEmpty()) fromFile else if (inFile.isNotEmpty()) inFile else online?.let { parseLyrics(it) } ?: emptyList()
    }

    var showLyricsSearch by remember { mutableStateOf(false) }
    val linesNow by rememberUpdatedState(lines)
    // Like the FiiO app: a song without lyrics is looked up online by itself (once, then remembered for 3 days).
    LaunchedEffect(track?.uri, look.autoLyrics) {
        val t = track ?: return@LaunchedEffect
        if (!look.autoLyrics || isRadio || !com.hanacx.aura.audio.NetWatch.online) return@LaunchedEffect
        kotlinx.coroutines.delay(1800)                      // let the file / embedded lyrics load first
        if (linesNow.isNotEmpty() || OnlineLyrics.missedRecently(ctx, key)) return@LaunchedEffect
        status = "กำลังค้นหาเนื้อเพลงออนไลน์…"
        OnlineLyrics.fetch(ctx, key, t.title, t.artist, durationMs)
        status = ""
    }
    LaunchedEffect(status) { if (status.isNotEmpty() && !status.startsWith("กำลัง")) { kotlinx.coroutines.delay(3500); status = "" } }

    val lrcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { runCatching { ctx.contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }; onLyricsFile(u) }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) onCover(u) }

    if (showLyricsSearch && track != null) {
        LyricsSearchDialog(track.title, track.artist, durationMs, tokens,
            onPick = { text -> OnlineLyrics.store(ctx, key, text); OnlineLyrics.clearMiss(ctx, key); showLyricsSearch = false; status = "" },
            onDismiss = { showLyricsSearch = false })
    }

    val pos = (PlayClock.ms(playToken, isPlaying)).coerceIn(0L, if (durationMs > 0) durationMs else Long.MAX_VALUE)

    // ---- animation ----
    val inf = rememberInfiniteTransition(label = "vinyl")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "deg")
    val bass by animateFloatAsState(if (isPlaying) telemetry.bassE else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "bass")

    val bgAlpha = if (look.clearBehind) 1f else look.npOpacity / 100f

    Box(Modifier.fillMaxSize().background(tokens.chassis.copy(alpha = bgAlpha))) {
        // Cover as page background
        if (look.coverBg && art != null) {
            androidx.compose.foundation.Image(
                art, null,
                Modifier.fillMaxSize().alpha(look.coverInt / 100f).blur(look.coverBlur.dp),
                contentScale = ContentScale.Crop
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(0.15f), tokens.chassis.copy(0.85f)))))
        }
        // Ambient light from cover (or accent)
        if (look.ambientOn && look.ambient > 0) {
            val a = look.ambient / 100f
            if (art != null && !look.coverBg) {
                // Slow "breathing" drift of the blurred cover light while music plays (GPU transform only).
                val drift = rememberInfiniteTransition(label = "ambientDrift")
                val driftK by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(26000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "driftK")
                androidx.compose.foundation.Image(
                    art, null,
                    Modifier.fillMaxSize().graphicsLayer {
                        val k = if (isPlaying) driftK else 0f
                        val sc = 1.14f + 0.12f * k
                        scaleX = sc; scaleY = sc
                        translationX = -size.width * 0.025f * k
                        translationY = size.height * 0.02f * k
                        rotationZ = 1.2f * k
                    }.alpha(a * 0.55f * (0.8f + bass * 0.4f)).blur(60.dp),
                    contentScale = ContentScale.Crop
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(listOf(tokens.accent.copy(alpha = (0.22f * a * 2f + bass * 0.16f).coerceAtMost(0.6f)), Color.Transparent), radius = 900f)
                )
            )
        }

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // top bar
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = tokens.textPrimary) }
                if (look.lufsOn) Text(
                    "S: ${if (telemetry.lufsS > -100f) "%.1f".format(telemetry.lufsS) else "−∞"} LUFS • TP ${"%.1f".format(telemetry.truePeakDb)} dB",
                    color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1
                )
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, null, tint = tokens.textPrimary) }
            }

            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(6.dp))
                // cover stage (16 designs)
                val pal = rememberCoverPalette(art, tokens.accent)
                val stagePanel = when (look.stageBg) {
                    0 -> null
                    1 -> pal[0].copy(alpha = 0.28f)
                    2 -> STAGE_BGS[(title.hashCode() and 0x7fffffff) % STAGE_BGS.size]          // a different colour for every song
                    else -> STAGE_BGS[(look.stageBg - 3).coerceIn(0, STAGE_BGS.size - 1)]
                }
                CoverStage(
                    CoverStyle.of(look.coverStyle), art, radioLogo, isPlaying, bass * (if (AuraLook.reactive) AuraLook.pulse / 60f else 0f), look.coverMotion, pal, stagePanel, tokens,
                    Modifier.fillMaxWidth(0.78f)
                )
                Spacer(Modifier.height(14.dp))
                Text(title, color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(track?.artist?.takeIf { it.isNotBlank() }, subtitle).joinToString(" • "),
                    color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )

                val meta = TrackMetaStore.meta(track?.uri)
                if (meta != null && !isRadio) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(meta.line(), color = tokens.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        if (meta.hiRes) Text(
                            "HR", color = Color(0xFFF2A81D), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.border(1.dp, Color(0xFFF2A81D), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }

                // lyrics glass card
                if (look.lyricsOn && !isRadio && (lines.isNotEmpty() || status.isNotEmpty())) {      // no lyrics: no empty frame
                    Spacer(Modifier.height(12.dp))
                    val shape = RoundedCornerShape(18.dp)
                    Box(
                        Modifier.fillMaxWidth().height(138.dp).clip(shape)
                            .background(Color.White.copy(alpha = look.lyricsGlass / 100f * 0.5f))
                            .background(tokens.surface.copy(alpha = look.lyricsGlass / 100f))
                            .border(1.dp, tokens.hairline, shape).padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (lines.isEmpty()) {
                            Text(
                                status,
                                color = tokens.textMuted, fontSize = 12.sp, textAlign = TextAlign.Center
                            )
                        } else {
                            val cur = lines.indexOfLast { it.first in 0..pos }
                            val st = rememberLazyListState()
                            LaunchedEffect(cur) { if (cur >= 0) st.animateScrollToItem(maxOf(0, cur - 1)) }
                            LazyColumn(state = st, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                itemsIndexed(lines) { i, l ->
                                    Text(
                                        l.second, textAlign = TextAlign.Center,
                                        fontSize = if (i == cur) 16.sp else 13.sp,
                                        fontWeight = if (i == cur) FontWeight.Bold else FontWeight.Normal,
                                        color = if (i == cur) tokens.accent else tokens.textSecondary,
                                        modifier = Modifier.fillMaxWidth().then(if (l.first >= 0) Modifier.pointerInput(l.first) { detectTapGestures { onSeek(l.first) } } else Modifier)
                                    )
                                }
                            }
                        }
                    }
                }

                // seek
                if (!isRadio) {
                    Spacer(Modifier.height(8.dp))
                    var drag by remember { mutableStateOf<Float?>(null) }
                    val dur = durationMs.coerceAtLeast(1L)
                    WaveSeekBar(
                        TrackMetaStore.wave(track?.uri), title.hashCode(), drag ?: (pos.toFloat() / dur).coerceIn(0f, 1f), durationMs > 0, tokens,
                        onDrag = { drag = it }, onDone = { drag?.let { f -> onSeek((f * dur).toLong()) }; drag = null }
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtTime(drag?.let { (it * dur).toLong() } ?: pos), color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        Text(if (durationMs > 0) fmtTime(durationMs) else "--:--", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                    Text("● LIVE", color = Color(0xFFEF4444), fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                // transport
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onShuffle, enabled = !isRadio) {
                        Icon(Icons.Rounded.Shuffle, null, tint = if (shuffleOn) tokens.accent else tokens.textMuted)
                    }
                    IconButton(onClick = onPrev, enabled = !isRadio) { Icon(Icons.Rounded.SkipPrevious, null, tint = tokens.textPrimary, modifier = Modifier.size(32.dp)) }
                    Box(Modifier.size(64.dp).clip(CircleShape).background(tokens.accent).clickable { onPlayPause() }, contentAlignment = Alignment.Center) {
                        Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tokens.accentFg, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = onNext, enabled = !isRadio) { Icon(Icons.Rounded.SkipNext, null, tint = tokens.textPrimary, modifier = Modifier.size(32.dp)) }
                    IconButton(onClick = onSleep) {
                        Icon(Icons.Rounded.Bedtime, null, tint = if (sleepMin > 0) tokens.accent else tokens.textMuted)
                    }
                }
                if (sleepMin > 0) Text("ปิดเพลงใน $sleepMin นาที", color = tokens.accent, fontSize = 10.sp, fontFamily = FontFamily.Monospace)

                Spacer(Modifier.height(12.dp))
                if (look.vuOn) {
                    DualNeedleVuMeter(telemetry.lDb, telemetry.rDb, telemetry.corr, tokens)
                    Spacer(Modifier.height(10.dp))
                }
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
                        .background(if (abHolding) Color(0xFFF59E0B) else tokens.elevated)
                        .border(1.dp, if (abHolding) Color(0xFFF59E0B) else tokens.strong, RoundedCornerShape(11.dp))
                        .pointerInput(Unit) {
                            detectTapGestures(onPress = { onAbHoldChange(true); tryAwaitRelease(); onAbHoldChange(false) })
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (abHolding) "A/B: กำลังฟังต้นฉบับ (Raw Bypass)" else "กดค้าง = เทียบเสียงต้นฉบับ (A/B Compare)",
                        color = if (abHolding) Color.Black else tokens.textPrimary,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        // ---------- 3-dot menu: drill-in pages (root list -> page, back button) ----------
        if (menu) {
            var page by remember { mutableStateOf("root") }
            val closeMenu = { menu = false; page = "root" }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { closeMenu() } })
            Column(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 52.dp, end = 12.dp, start = 12.dp)
                    .widthIn(max = 380.dp).fillMaxWidth()
                    .heightIn(max = 660.dp)
                    .clip(RoundedCornerShape(22.dp)).background(tokens.elevated)
                    .border(1.dp, tokens.strong, RoundedCornerShape(22.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, t: String, sub: String? = null, chevron: Boolean = false, onClick: () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tokens.surface.copy(alpha = 0.5f)).bounceClick(onClick = onClick).padding(vertical = 11.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tokens.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                            Icon(icon, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(t, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            if (sub != null) Text(sub, color = tokens.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (chevron) Icon(Icons.Rounded.ChevronRight, null, tint = tokens.textMuted, modifier = Modifier.size(18.dp))
                    }
                }
                @Composable fun back(t: String) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(tokens.surface).bounceClick { page = "root" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ArrowBack, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(t, color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
                @Composable fun toggle(t: String, v: Boolean, on: (Boolean) -> Unit) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(t, color = tokens.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(v, { on(it); look.save(ctx) })
                    }
                }
                @Composable fun slide(t: String, v: Int, lo: Int, hi: Int, unit: String, on: (Int) -> Unit) {
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(t, color = tokens.textSecondary, fontSize = 11.sp)
                            Text("$v$unit", color = tokens.accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        Slider(
                            value = v.toFloat(), onValueChange = { on(it.toInt()) }, onValueChangeFinished = { look.save(ctx) },
                            valueRange = lo.toFloat()..hi.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent, inactiveTrackColor = tokens.strong)
                        )
                    }
                }
                @Composable fun chip(t: String, sel: Boolean, onClick: () -> Unit) {
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(if (sel) tokens.accent else tokens.surface)
                            .border(1.dp, if (sel) tokens.accent else tokens.strong, RoundedCornerShape(10.dp))
                            .bounceClick(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)
                    ) { Text(t, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }

                when (page) {
                    "root" -> {
                        item(Icons.Rounded.Album, "Album cover", "${CoverStyle.of(look.coverStyle).label} · 16 แบบและพื้นหลัง", true) { page = "cover" }
                        item(Icons.Rounded.PlayCircle, "Playback", "ย้อน/ข้าม 15 วิ · ตั้งเวลาปิด", true) { page = "tools" }
                        item(Icons.Rounded.Headphones, "Audio output (DAC)", route?.routeName ?: "ชื่ออุปกรณ์เสียง", true) { page = "dac" }
                        item(Icons.Rounded.LibraryMusic, "Songs", "เพิ่มเพลง · สแกนโฟลเดอร์", true) { page = "songs" }
                        item(Icons.Rounded.Lyrics, "Lyrics", if (look.lyricsOn) "เปิดอยู่ · ไฟล์ .lrc / ออนไลน์" else "ปิดอยู่", true) { page = "lyrics" }
                        item(Icons.Rounded.Opacity, "Transparency", "กล่องเนื้อเพลง ${look.lyricsGlass}% · พื้นหลัง ${look.npOpacity}%", true) { page = "transp" }
                        item(Icons.Rounded.MoreHoriz, "Other", "มิเตอร์ VU · LUFS · Sound Lab · ธีม", true) { page = "other" }
                    }
                    "dac" -> {
                        back("Audio output (DAC)")
                        if (route == null) Text("ไม่มีข้อมูลเส้นทางเสียง", color = tokens.textMuted, fontSize = 12.sp)
                        else {
                            listOf(
                                "อุปกรณ์" to route.routeName,
                                "ชนิด" to route.routeKind,
                                "Sample rate ขาออก" to "${route.sampleRateHz} Hz",
                                "Sample rate ต้นทาง" to if (route.sourceRateHz > 0) "${route.sourceRateHz} Hz" + (if (route.sourceRateHz != route.sampleRateHz) " → resample" else " (ตรงกัน)") else "—",
                                "API / โหมด" to "${if (route.aaudio) "AAudio" else "OpenSL"} · ${if (route.exclusive) "Exclusive" else "Shared"}",
                                "ความหน่วง" to "${"%.1f".format(route.latencyMs)} ms",
                                "Burst / Buffer" to "${route.burstFrames} / ${route.bufferFrames} เฟรม",
                                "XRun" to "${route.xRuns}"
                            ).forEach { (k, v) ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tokens.surface.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(k, color = tokens.textSecondary, fontSize = 11.sp)
                                    Text(v, color = tokens.textPrimary, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                                }
                            }
                            Text("ถ้าเป็น USB DAC ให้ดู Sample rate ขาออก ว่าตรงกับที่ DAC รองรับ", color = tokens.textMuted, fontSize = 10.sp)
                        }
                    }
                    "cover" -> {
                        back("Album cover")
                        val groups = listOf(
                            "Records" to listOf(CoverStyle.PICDISC, CoverStyle.VINYL, CoverStyle.CD, CoverStyle.SLEEVE),
                            "Minimal" to listOf(CoverStyle.CARD, CoverStyle.CLEAN, CoverStyle.POSTER, CoverStyle.ARCH, CoverStyle.STACK),
                            "Premium" to listOf(CoverStyle.POLAROID, CoverStyle.GALLERY, CoverStyle.CRYSTAL, CoverStyle.HOLO, CoverStyle.FLOAT3D, CoverStyle.NEON, CoverStyle.JEWEL)
                        )
                        var tab by remember { mutableIntStateOf(groups.indexOfFirst { g -> g.second.any { it.id == look.coverStyle } }.coerceAtLeast(0)) }
                        Text("Cover style", color = tokens.textSecondary, fontSize = 11.sp)
                        SlidingPillRow(groups.size, tab, tokens, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tokens.surface).padding(3.dp), 3.dp, 11.dp) { i, sel ->
                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).bounceClick { tab = i }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                Text(groups[i].first, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        groups[tab].second.chunked(3).forEach { rowStyles ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowStyles.forEach { st ->
                                    val sel = look.coverStyle == st.id
                                    Column(
                                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                            .background(if (sel) tokens.accent.copy(alpha = 0.18f) else tokens.surface)
                                            .border(1.dp, if (sel) tokens.accent else tokens.strong, RoundedCornerShape(12.dp))
                                            .bounceClick { look.coverStyle = st.id; look.save(ctx) }.padding(vertical = 11.dp, horizontal = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(st.icon, null, tint = if (sel) tokens.accent else tokens.textSecondary, modifier = Modifier.size(22.dp))
                                        Spacer(Modifier.height(4.dp))
                                        Text(st.label, color = if (sel) tokens.textPrimary else tokens.textMuted, fontSize = 10.sp, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 12.sp)
                                    }
                                }
                                repeat(3 - rowStyles.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Background", color = tokens.textSecondary, fontSize = 11.sp)
                            Text(when (look.stageBg) { 0 -> "None"; 1 -> "Auto (ตามปก)"; 2 -> "สุ่มทุกเพลง"; else -> "Colour" }, color = tokens.textMuted, fontSize = 11.sp)
                        }
                        @Composable fun swatch(sel: Boolean, onClick: () -> Unit, fill: @Composable BoxScope.() -> Unit) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).border(if (sel) 2.5.dp else 1.dp, if (sel) tokens.accent else tokens.strong, CircleShape).bounceClick(onClick = onClick),
                                contentAlignment = Alignment.Center, content = fill
                            )
                        }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            swatch(look.stageBg == 0, { look.stageBg = 0; look.save(ctx) }) {
                                Canvas(Modifier.fillMaxSize()) { for (i in -2..6) drawLine(Color.Gray.copy(alpha = 0.6f), Offset(i * 8f, size.height), Offset(i * 8f + size.height, 0f), 2f) }
                            }
                            swatch(look.stageBg == 1, { look.stageBg = 1; look.save(ctx) }) {
                                Box(Modifier.fillMaxSize().background(Brush.sweepGradient(listOf(Color(0xFFFF5A5A), Color(0xFFFFE066), Color(0xFF66FFA8), Color(0xFF58C8FF), Color(0xFFB070FF), Color(0xFFFF5A5A)))))
                            }
                            swatch(look.stageBg == 2, { look.stageBg = 2; look.save(ctx) }) {
                                Icon(Icons.Rounded.Shuffle, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
                            }
                            STAGE_BGS.forEachIndexed { i, c -> swatch(look.stageBg == i + 3, { look.stageBg = i + 3; look.save(ctx) }) { Box(Modifier.fillMaxSize().background(c)) } }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Motion", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("หมุน เอียง พัลส์ตามเบส", color = tokens.textMuted, fontSize = 10.sp)
                            }
                            Switch(look.coverMotion, { look.coverMotion = it; look.save(ctx) })
                        }
                        item(Icons.Rounded.Image, "Change this song's cover", "เลือกรูปจากเครื่อง") { closeMenu(); coverPicker.launch(arrayOf("image/*")) }
                    }
                    "songs" -> {
                        back("เพลง")
                        item(Icons.Rounded.LibraryAdd, "เพิ่มเพลง", "เลือกไฟล์เสียงจากเครื่อง") { closeMenu(); onAddSongs() }
                        item(Icons.Rounded.FolderOpen, "สแกนโฟลเดอร์", "เพิ่มทั้งโฟลเดอร์ในครั้งเดียว") { closeMenu(); onScanFolder() }
                    }
                    "lyrics" -> {
                        back("เนื้อเพลง")
                        toggle("แสดงเนื้อเพลง", look.lyricsOn) { look.lyricsOn = it }
                        item(Icons.Rounded.Description, "เลือกไฟล์ .lrc / .txt", "เนื้อเพลงซิงก์เวลา") { closeMenu(); lrcPicker.launch(arrayOf("*/*")) }
                        toggle("ค้นหาเนื้อเพลงอัตโนมัติเมื่อไม่มี", look.autoLyrics) { look.autoLyrics = it; look.save(ctx) }
                        item(Icons.Rounded.Search, "ค้นหาเนื้อเพลงออนไลน์", "เลือกจากผลค้นหา · แก้คำค้นได้ · LRCLIB + NetEase") {
                            closeMenu()
                            if (track == null) status = "ค้นหาออนไลน์ใช้กับเพลงในคลังเท่านั้น" else showLyricsSearch = true
                        }
                    }
                    "transp" -> {
                        back("ความโปร่งใส")
                        Text("กล่องเนื้อเพลง", color = tokens.textSecondary, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chip("ใสมาก 8%", look.lyricsGlass == 8) { look.lyricsGlass = 8; look.save(ctx) }
                            chip("ใส 22%", look.lyricsGlass == 22) { look.lyricsGlass = 22; look.save(ctx) }
                            chip("ฝ้า 46%", look.lyricsGlass == 46) { look.lyricsGlass = 46; look.save(ctx) }
                        }
                        slide("ปรับละเอียด", look.lyricsGlass, 6, 70, "%") { look.lyricsGlass = it }
                        // live preview of the glass card
                        Box(
                            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp))
                                .background(Brush.horizontalGradient(listOf(tokens.accent.copy(0.55f), Color(0xFF7C3AED).copy(0.45f))))
                        ) {
                            Box(
                                Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = look.lyricsGlass / 100f * 0.5f))
                                    .background(tokens.surface.copy(alpha = look.lyricsGlass / 100f))
                                    .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) { Text("ตัวอย่างเนื้อเพลง", color = tokens.textPrimary, fontSize = 12.sp) }
                        }
                        slide("พื้นหลังหน้านี้", look.npOpacity, 30, 100, "%") { look.npOpacity = it }
                        toggle("ซ่อนหน้าแอปด้านหลัง (เห็นแต่แสงไฟ)", look.clearBehind) { look.clearBehind = it }
                        toggle("แสงเบลอจากปก", look.ambientOn) { look.ambientOn = it }
                        if (look.ambientOn) slide("ความแรงแสง", look.ambient, 0, 80, "%") { look.ambient = it }
                        toggle("ใช้ปกเป็นพื้นหลัง", look.coverBg) { look.coverBg = it }
                        if (look.coverBg) {
                            slide("ความเข้มปก", look.coverInt, 20, 100, "%") { look.coverInt = it }
                            slide("เบลอ", look.coverBlur, 0, 50, "px") { look.coverBlur = it }
                        }
                        item(Icons.Rounded.RestartAlt, "รีเซ็ตค่าหน้าเพลง", "ความโปร่งใส · สไตล์ปก · มิเตอร์") { look.reset(ctx) }
                    }
                    "tools" -> {
                        back("เครื่องมือเล่นเพลง")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(tokens.surface).border(1.dp, tokens.strong, RoundedCornerShape(14.dp))
                                    .bounceClick(enabled = !isRadio && durationMs > 0) { onSeek((pos - 15000L).coerceAtLeast(0L)) }.padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Replay10, null, tint = tokens.accent); Spacer(Modifier.width(6.dp)); Text("ย้อน 15 วิ", color = tokens.textPrimary, fontSize = 12.sp) } }
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(tokens.surface).border(1.dp, tokens.strong, RoundedCornerShape(14.dp))
                                    .bounceClick(enabled = !isRadio && durationMs > 0) { onSeek((pos + 15000L).coerceAtMost(durationMs)) }.padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) { Row(verticalAlignment = Alignment.CenterVertically) { Text("ข้าม 15 วิ", color = tokens.textPrimary, fontSize = 12.sp); Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Forward10, null, tint = tokens.accent) } }
                        }
                        item(Icons.Rounded.Bedtime, "ตั้งเวลาปิด", if (sleepMin == 0) "ปิดอยู่ · แตะเพื่อสลับ OFF / 15 / 30 / 60" else "ปิดเพลงใน $sleepMin นาที · แตะเพื่อสลับ") { onSleep() }
                        item(Icons.Rounded.Tune, "เปิด Sound Lab", "ปรับเสียงทั้งหมด") { closeMenu(); onOpenLab() }
                    }
                    else -> {
                        back("อื่น ๆ")
                        toggle("มิเตอร์ VU ซ้าย/ขวา", look.vuOn) { look.vuOn = it }
                        toggle("ค่า LUFS / True Peak ด้านบน", look.lufsOn) { look.lufsOn = it }
                        item(Icons.Rounded.Palette, "ตั้งค่าธีมและการแสดงผล", "ธีม สี แสงพื้นหลัง สกิน ปุ่มหมุน") { closeMenu(); onOpenVisuals() }
                    }
                }
            }
        }
    }
}


/** Bar-style seek: real peaks of the file when decoded (otherwise a soft placeholder), played part in accent, tap or drag to seek. */
@Composable
fun WaveSeekBar(
    wave: FloatArray?, seed: Int, progress: Float, enabled: Boolean, tokens: AuraThemeTokens,
    onDrag: (Float) -> Unit, onDone: () -> Unit
) {
    val bars = TrackMetaStore.WAVE_BINS
    val data = remember(wave, seed) {
        wave ?: run { val r = java.util.Random(seed.toLong()); FloatArray(bars) { 0.25f + 0.35f * r.nextFloat() } }
    }
    val real = wave != null
    val ready by animateFloatAsState(if (real) 1f else 0.55f, tween(500), label = "waveReady")
    val onDragNow by rememberUpdatedState(onDrag)
    val onDoneNow by rememberUpdatedState(onDone)
    Canvas(
        Modifier.fillMaxWidth().height(54.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { o -> onDragNow((o.x / size.width).coerceIn(0f, 1f)); onDoneNow() }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { o -> onDragNow((o.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = { onDoneNow() }, onDragCancel = { onDoneNow() }
                ) { change, _ -> change.consume(); onDragNow((change.position.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        val gap = 1.6.dp.toPx(); val bw = (size.width - gap * (bars - 1)) / bars
        val mid = size.height / 2f
        for (i in 0 until bars) {
            val x = i * (bw + gap)
            val played = (i + 0.5f) / bars <= progress
            val h = (data[i] * size.height * 0.92f).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                if (played) tokens.accent.copy(alpha = 0.95f * ready.coerceAtLeast(0.7f)) else tokens.textMuted.copy(alpha = 0.38f * ready.coerceAtLeast(0.7f)),
                Offset(x, mid - h / 2f), Size(bw, h), androidx.compose.ui.geometry.CornerRadius(bw / 2f)
            )
        }
        val px = (progress * size.width).coerceIn(0f, size.width)
        drawRoundRect(Color.White, Offset(px - 2.5.dp.toPx(), mid - size.height * 0.46f), Size(5.dp.toPx(), size.height * 0.92f), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        drawRoundRect(tokens.accent.copy(alpha = 0.5f), Offset(px - 2.5.dp.toPx(), mid - size.height * 0.46f), Size(5.dp.toPx(), size.height * 0.92f), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
}
