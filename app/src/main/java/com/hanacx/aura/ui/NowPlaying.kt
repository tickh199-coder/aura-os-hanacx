package com.hanacx.aura.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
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
    var vuOn by mutableStateOf(false)
    var lufsOn by mutableStateOf(false)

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
        vuOn = p.getBoolean("vu2", false)
        lufsOn = p.getBoolean("lu2", false)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences(P, Context.MODE_PRIVATE).edit()
            .putInt("lg", lyricsGlass).putInt("op", npOpacity).putBoolean("cb", clearBehind)
            .putBoolean("ao", ambientOn).putInt("am", ambient).putBoolean("cv", coverBg)
            .putInt("ci", coverInt).putInt("cl", coverBlur).putBoolean("ly", lyricsOn).putBoolean("vu2", vuOn).putBoolean("lu2", lufsOn).apply()
    }

    fun reset(ctx: Context) {
        lyricsGlass = 22; npOpacity = 100; clearBehind = false; ambientOn = true; ambient = 45
        coverBg = false; coverInt = 85; coverBlur = 14; vuOn = false; lufsOn = false
        save(ctx)
    }
}

/** Online lyrics (LRCLIB) with an on-disk cache. */
object OnlineLyrics {
    private val mem = mutableStateMapOf<String, String>()
    private fun file(ctx: Context, key: String) = File(File(ctx.filesDir, "lyrics").also { it.mkdirs() }, "${key.hashCode().toUInt()}.lrc")

    fun cached(ctx: Context, key: String): String? =
        mem[key] ?: runCatching { file(ctx, key).takeIf { it.exists() }?.readText()?.also { mem[key] = it } }.getOrNull()

    /** Returns the lyric text (synced if available) or null. */
    suspend fun fetch(ctx: Context, key: String, title: String, artist: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val q = URLEncoder.encode("$artist $title".trim(), "UTF-8")
            val c = URL("https://lrclib.net/api/search?q=$q").openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "AURA-OS-HANACX/1.0")
            val arr = try { JSONArray(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
            var best: String? = null
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
                if (synced != null) { best = synced; break }
                if (best == null) best = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
            }
            best?.also { file(ctx, key).writeText(it); mem[key] = it }
        }.getOrNull()
    }
}

private fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun NowPlayingScreen(
    title: String,
    subtitle: String,
    track: LocalTrack?,
    isRadio: Boolean,
    radioIcon: String?,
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
    onAbHoldChange: (Boolean) -> Unit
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
    val radioLogo = rememberRadioLogo(if (isRadio) radioIcon else null)
    val art = if (isRadio) null else (TrackArt.get(artUri) ?: AuraImages.get(AuraImageKind.COVER))

    // ---- lyrics ----
    val key = track?.uri?.toString().orEmpty()
    val fromFile by produceState(emptyList<Pair<Long, String>>(), track?.lrc) {
        value = track?.lrc?.let { withContext(Dispatchers.IO) { readLyrics(ctx, it) } } ?: emptyList()
    }
    val online = if (key.isNotEmpty()) OnlineLyrics.cached(ctx, key) else null
    val lines = remember(fromFile, online) { if (fromFile.isNotEmpty()) fromFile else online?.let { parseLyrics(it) } ?: emptyList() }

    val lrcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { runCatching { ctx.contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }; onLyricsFile(u) }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) onCover(u) }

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
                // cover / vinyl
                if (art != null) {
                    Box(
                        Modifier.fillMaxWidth(0.72f).aspectRatio(1f)
                            .graphicsLayer { val s = 1f + bass * 0.03f; scaleX = s; scaleY = s }
                            .clip(RoundedCornerShape(22.dp))
                            .border(1.dp, tokens.strong, RoundedCornerShape(22.dp))
                    ) { androidx.compose.foundation.Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                } else {
                    Box(
                        Modifier.size(200.dp)
                            .graphicsLayer { val s = 1f + bass * 0.14f; scaleX = s; scaleY = s }
                            .rotate(if (isPlaying) spin else 0f)
                            .clip(CircleShape).background(Color(0xFF0A0A0E)).border(2.dp, tokens.strong, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(170.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape))
                        Box(Modifier.size(136.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.07f), CircleShape))
                        Box(Modifier.size(100.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape))
                        Box(Modifier.size(if (radioLogo != null) 92.dp else 68.dp).clip(CircleShape).background(tokens.accent), contentAlignment = Alignment.Center) {
                            if (radioLogo != null) androidx.compose.foundation.Image(radioLogo, null, Modifier.fillMaxSize().background(Color.White), contentScale = ContentScale.Fit)
                            else Box(Modifier.size(16.dp).clip(CircleShape).background(tokens.chassis))
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(title, color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(track?.artist?.takeIf { it.isNotBlank() }, subtitle).joinToString(" • "),
                    color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )

                // lyrics glass card
                if (look.lyricsOn && !isRadio) {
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
                                if (status.isNotEmpty()) status else "ยังไม่มีเนื้อเพลง — กดเมนู ⋮ เพื่อเลือกไฟล์ .lrc/.txt หรือค้นหาออนไลน์",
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
                    Slider(
                        value = drag ?: (pos.toFloat() / dur).coerceIn(0f, 1f),
                        onValueChange = { drag = it },
                        onValueChangeFinished = { drag?.let { onSeek((it * dur).toLong()) }; drag = null },
                        enabled = durationMs > 0,
                        colors = SliderDefaults.colors(thumbColor = tokens.accent, activeTrackColor = tokens.accent, inactiveTrackColor = tokens.strong)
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

        // ---------- 3-dot menu ----------
        if (menu) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) { detectTapGestures { menu = false } })
            Column(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 52.dp, end = 12.dp, start = 12.dp)
                    .widthIn(max = 360.dp).fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(20.dp)).background(tokens.elevated)
                    .border(1.dp, tokens.strong, RoundedCornerShape(20.dp))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                @Composable fun head(t: String) = Text(t, color = tokens.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, t: String, onClick: () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 9.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) { Icon(icon, null, tint = tokens.textSecondary, modifier = Modifier.size(18.dp)); Text(t, color = tokens.textPrimary, fontSize = 13.sp) }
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

                head("เพลง")
                item(Icons.Rounded.LibraryAdd, "เพิ่มเพลง") { menu = false; onAddSongs() }
                item(Icons.Rounded.FolderOpen, "สแกนโฟลเดอร์") { menu = false; onScanFolder() }

                head("เนื้อเพลง")
                toggle("แสดงเนื้อเพลง", look.lyricsOn) { look.lyricsOn = it }
                item(Icons.Rounded.Description, "เลือกไฟล์ .lrc / .txt") { menu = false; lrcPicker.launch(arrayOf("*/*")) }
                item(Icons.Rounded.Search, "ค้นหาเนื้อเพลงออนไลน์ (LRCLIB)") {
                    menu = false
                    if (track == null) status = "ค้นหาออนไลน์ใช้กับเพลงในคลังเท่านั้น"
                    else {
                        status = "กำลังค้นหา…"
                        scope.launch {
                            val r = OnlineLyrics.fetch(ctx, key, track.title, track.artist)
                            status = if (r == null) "ไม่พบเนื้อเพลงออนไลน์ (หรือไม่มีอินเทอร์เน็ต)" else ""
                        }
                    }
                }

                head("ปก")
                item(Icons.Rounded.Image, "เปลี่ยนรูปปก") { menu = false; coverPicker.launch(arrayOf("image/*")) }

                head("ความโปร่งใส")
                slide("กล่องเนื้อเพลง", look.lyricsGlass, 6, 70, "%") { look.lyricsGlass = it }
                slide("พื้นหลังหน้านี้", look.npOpacity, 30, 100, "%") { look.npOpacity = it }
                toggle("ซ่อนหน้าแอปด้านหลัง (เห็นแต่แสงไฟ)", look.clearBehind) { look.clearBehind = it }
                toggle("แสงเบลอจากปก", look.ambientOn) { look.ambientOn = it }
                if (look.ambientOn) slide("ความแรงแสง", look.ambient, 0, 80, "%") { look.ambient = it }
                toggle("ใช้ปกเป็นพื้นหลัง", look.coverBg) { look.coverBg = it }
                if (look.coverBg) {
                    slide("ความเข้มปก", look.coverInt, 20, 100, "%") { look.coverInt = it }
                    slide("เบลอ", look.coverBlur, 0, 50, "px") { look.coverBlur = it }
                }
                item(Icons.Rounded.RestartAlt, "รีเซ็ตค่าความโปร่งใส") { look.reset(ctx) }

                head("หน้าจอแสดงผล")
                toggle("มิเตอร์ VU ซ้าย/ขวา", look.vuOn) { look.vuOn = it }
                toggle("ค่า LUFS / True Peak ด้านบน", look.lufsOn) { look.lufsOn = it }

                head("อื่น ๆ")
                item(Icons.Rounded.Bedtime, "ตั้งเวลาปิด: ${if (sleepMin == 0) "OFF" else "$sleepMin นาที"}") { onSleep() }
                item(Icons.Rounded.Tune, "เปิด Sound Lab") { menu = false; onOpenLab() }
                item(Icons.Rounded.Palette, "ตั้งค่าการแสดงผลทั้งหมด") { menu = false; onOpenVisuals() }
            }
        }
    }
}
