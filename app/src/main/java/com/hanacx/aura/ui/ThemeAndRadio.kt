package com.hanacx.aura.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.audio.*
import com.hanacx.aura.model.*
import java.io.File

enum class AuraImageKind(val file: String) { BACKGROUND("aura_bg"), COVER("aura_cover"), BRAND("aura_brand") }

/** User-chosen background and cover, copied into app storage so they survive restarts. */
object AuraImages {
    private val images = mutableStateMapOf<AuraImageKind, ImageBitmap>()
    fun get(k: AuraImageKind): ImageBitmap? = images[k]

    fun load(ctx: Context) = AuraImageKind.entries.forEach { k ->
        decode(File(ctx.filesDir, k.file))?.let { images[k] = it }
    }

    private fun decode(f: File): ImageBitmap? = runCatching {
        if (!f.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / sample > 2048) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()

    fun set(ctx: Context, k: AuraImageKind, uri: Uri) {
        runCatching {
            val tmp = File(ctx.filesDir, k.file + ".tmp")
            ctx.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            val bmp = decode(tmp)
            if (bmp != null && tmp.renameTo(File(ctx.filesDir, k.file))) images[k] = bmp else tmp.delete()
        }
    }

    fun clear(ctx: Context, k: AuraImageKind) {
        File(ctx.filesDir, k.file).delete()
        images.remove(k)
    }
}

@Composable
fun AuraBackgroundImage(tokens: AuraThemeTokens) {
    AuraImages.get(AuraImageKind.BACKGROUND)?.let {
        Image(
            it, null,
            Modifier.fillMaxSize().graphicsLayer { alpha = AuraLook.wpOpacity / 100f }
                .let { m -> if (AuraLook.wpBlur > 0) m.blur(AuraLook.wpBlur.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded) else m },
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = AuraLook.wpTint / 100f * 0.8f)))
    }
}

/** Embedded cover art of local tracks (ID3 / FLAC picture / MP4 covr), decoded off the main thread and cached. */
object TrackArt {
    private val art = mutableStateMapOf<String, ImageBitmap>()
    private val tried = HashSet<String>()
    /** The track currently playing (set by the player); AuraCover shows its embedded picture first. */
    var current by mutableStateOf<Uri?>(null)

    fun get(uri: Uri?): ImageBitmap? = uri?.let { art[it.toString()] ?: thumbs[it.toString()] }

    // ---- list thumbnails: small, disk-cached, loaded by a few workers so the library scrolls without waiting on big FLAC/DSF files
    private val thumbs = mutableStateMapOf<String, ImageBitmap>()
    private val thumbMiss = HashSet<String>()
    private val gate = kotlinx.coroutines.sync.Semaphore(3)


    /** Cover bytes for a track: embedded picture (platform, then our own parser), the provider's thumbnail, then cover.jpg / folder.jpg next to the file. */
    private fun readCoverBytes(ctx: Context, uri: Uri): ByteArray? {
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try { r.setDataSource(ctx, uri); r.embeddedPicture } finally { runCatching { r.release() } }
        }.getOrNull()?.let { return it }
        runCatching { com.hanacx.aura.audio.EmbeddedTags.read(ctx, uri)?.cover }.getOrNull()?.let { return it }
        if (android.os.Build.VERSION.SDK_INT >= 29) runCatching {
            val bm = ctx.contentResolver.loadThumbnail(uri, android.util.Size(512, 512), null)
            val o = java.io.ByteArrayOutputStream(); bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, o); o.toByteArray()
        }.getOrNull()?.let { return it }
        return runCatching {
            val docId = android.provider.DocumentsContract.getDocumentId(uri)
            val treeId = android.provider.DocumentsContract.getTreeDocumentId(uri)
            val parent = docId.substringBeforeLast('/', "")
            if (parent.isEmpty()) return@runCatching null
            val tree = android.provider.DocumentsContract.buildTreeDocumentUri(uri.authority, treeId)
            val kids = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            val want = listOf("cover", "folder", "front", "albumart", "album", "artwork", "thumb")
            var best: String? = null; var bestRank = 99
            ctx.contentResolver.query(kids, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1).lowercase()
                    if (!(n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp"))) continue
                    val base = n.substringBeforeLast('.')
                    val rk = want.indexOfFirst { base == it || base.startsWith(it) }.let { if (it < 0) 50 else it }
                    if (rk < bestRank) { bestRank = rk; best = c.getString(0) }
                }
            }
            best?.let { id ->
                ctx.contentResolver.openInputStream(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id))?.use { it.readBytes() }
            }
        }.getOrNull()
    }

    fun thumb(uri: Uri?): ImageBitmap? = uri?.let { thumbs[it.toString()] ?: art[it.toString()] }

    suspend fun ensureThumb(ctx: Context, uri: Uri) {
        val key = uri.toString()
        if (thumbs.containsKey(key) || art.containsKey(key) || synchronized(thumbMiss) { key in thumbMiss }) return
        val dir = java.io.File(ctx.cacheDir, "cover_thumbs").apply { mkdirs() }
        val name = "v2_" + Integer.toHexString(key.hashCode()) + "_" + key.length
        val jpg = java.io.File(dir, "$name.jpg"); val none = java.io.File(dir, "$name.none")
        val bmp: ImageBitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (none.exists() && System.currentTimeMillis() - none.lastModified() < 6 * 3600_000L) return@withContext null
            if (jpg.exists()) BitmapFactory.decodeFile(jpg.path)?.let { return@withContext it.asImageBitmap() }
            gate.acquire()
            try {
                val b = readCoverBytes(ctx, uri)
                if (b == null) { runCatching { none.delete(); none.createNewFile() }; return@withContext null }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(b, 0, b.size, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= 200 && o.outHeight / (sample * 2) >= 200) sample *= 2
                val bm = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })
                if (bm == null) { runCatching { none.createNewFile() }; return@withContext null }
                runCatching { java.io.FileOutputStream(jpg).use { bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) } }
                bm.asImageBitmap()
            } finally { gate.release() }
        }
        if (bmp != null) {
            if (thumbs.size > 400) thumbs.keys.take(100).forEach { thumbs.remove(it) }
            thumbs[key] = bmp
        } else synchronized(thumbMiss) { thumbMiss += key }
    }

    suspend fun ensure(ctx: Context, uri: Uri) {
        val key = uri.toString()
        if (art.containsKey(key)) return
        synchronized(tried) { if (!tried.add(key)) return }
        val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val b = readCoverBytes(ctx, uri) ?: return@runCatching null
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(b, 0, b.size, o)
                var sample = 1
                while (o.outWidth / sample > 768 || o.outHeight / sample > 768) sample *= 2
                BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
        if (bmp != null) art[key] = bmp else synchronized(tried) { tried.remove(key) }   // allow a retry next time the track becomes current
    }
}

@Composable
fun AuraCover(modifier: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val uri = TrackArt.current
    androidx.compose.runtime.LaunchedEffect(uri) { if (uri != null) TrackArt.ensure(ctx, uri) }
    (TrackArt.get(uri) ?: AuraImages.get(AuraImageKind.COVER))?.let {
        Image(it, null, modifier.clip(CircleShape), contentScale = ContentScale.Crop)
    }
}

/** Small rounded cover thumbnail for list rows; empty (invisible) until/unless the file has embedded art. */
@Composable
fun TrackThumb(uri: Uri, size: androidx.compose.ui.unit.Dp, tokens: AuraThemeTokens) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(uri) { TrackArt.ensureThumb(ctx, uri) }
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.size(size).clip(shape).background(tokens.elevated).border(1.dp, tokens.hairline, shape), contentAlignment = Alignment.Center) {
        val b = TrackArt.thumb(uri)
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else androidx.compose.material3.Icon(Icons.Rounded.Album, null, tint = tokens.textMuted, modifier = Modifier.size(size * 0.55f))
    }
}

private val folds = mutableStateMapOf<String, Boolean>()

@Composable
fun Fold(title: String, tokens: AuraThemeTokens, alpha: Float, startOpen: Boolean = false, sub: String = "", badge: String = "",
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, content: @Composable ColumnScope.() -> Unit) {
    val open = folds[title] ?: startOpen
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, shape)) {
        Row(Modifier.fillMaxWidth().clickable { folds[title] = !open }.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Box(Modifier.size(38.dp).background(if (open) tokens.accent else tokens.elevated, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (open) tokens.accentFg else tokens.textPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotEmpty()) Text(sub, color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (badge.isNotEmpty()) Text(badge, color = tokens.textSecondary, fontSize = 10.sp, maxLines = 1,
                modifier = Modifier.background(tokens.elevated, CircleShape).padding(horizontal = 9.dp, vertical = 5.dp))
            Icon(if (open) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight, null, tint = tokens.textMuted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable
fun ThemePreviewPicker(current: AuraThemeId, tokens: AuraThemeTokens, onTheme: (AuraThemeId) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AuraThemeId.entries.forEach { id ->
            val p = themeTokens(id)
            val sel = id == current
            val shape = RoundedCornerShape(18.dp)
            Column(Modifier.width(116.dp).clip(shape).background(tokens.elevated)
                .border(if (sel) 2.dp else 1.dp, if (sel) tokens.accent else tokens.hairline, shape)
                .clickable { onTheme(id) }.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.fillMaxWidth().height(132.dp).background(p.chassis, RoundedCornerShape(12.dp)).padding(8.dp),
                    verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                    MiniRow(p)
                    Box(Modifier.size(38.dp).background(p.accent, RoundedCornerShape(11.dp)))
                    MiniRow(p)
                }
                Text(id.title, color = tokens.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MiniRow(p: AuraThemeTokens) {
    Row(Modifier.fillMaxWidth().background(p.elevated, RoundedCornerShape(6.dp)).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(34.dp).height(3.dp).background(p.textSecondary, CircleShape))
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(16.dp).height(8.dp).background(p.accent, CircleShape))
    }
}

private val ACCENTS = listOf(0xFFFF4D4D, 0xFFFF8A3D, 0xFFFFC83D, 0xFF7DFF6A, 0xFF2FE0B0, 0xFF3DC8FF, 0xFF5B7CFF, 0xFFA96BFF, 0xFFFF5CC8)

@Composable
fun ThemeSettings(
    themeId: AuraThemeId, customAccent: Color?, auroraPal: AuroraPalette, auroraBright: Float, dotGridOn: Boolean,
    panelAlpha: Float, fontScale: UiFontScale, tokens: AuraThemeTokens,
    onTheme: (AuraThemeId) -> Unit, onAccent: (Color?) -> Unit, onPalette: (AuroraPalette) -> Unit, onBright: (Float) -> Unit,
    onDotGrid: (Boolean) -> Unit, onAlpha: (Float) -> Unit, onFontScale: (UiFontScale) -> Unit
) {
    val ctx = LocalContext.current
    remember { PeqLook.load(ctx); 0 }
    val titles = listOf("ธีมและสี", "ตอบสนองเพลง", "พื้นหลังและแสง", "ความโปร่งใสและสกิน", "ปุ่มและรูปปก", "ธีม True PEQ Response")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${titles.size} หมวด", Modifier.weight(1f), color = tokens.textMuted, fontSize = 11.sp)
            OutlinedButton(onClick = { titles.forEach { folds[it] = false } }) { Text("หุบทั้งหมด", fontSize = 11.sp) }
            OutlinedButton(onClick = { titles.forEach { folds[it] = true } }) { Text("เปิดทั้งหมด", fontSize = 11.sp) }
        }
        Fold(titles[0], tokens, panelAlpha, true, "ธีมวัสดุ สีเน้น ลายจุด", themeId.title, Icons.Rounded.Palette) {
            Text("ซูมหน้าจอ UI (ย่อ/ขยายทั้งแอป)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                fun setZoom(v: Int) { AuraLook.uiZoom = v.coerceIn(40, 120); AuraLook.save(ctx) }
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(12.dp)).clickable { setZoom(AuraLook.uiZoom - 5) }, contentAlignment = Alignment.Center) {
                    Text("−", color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(12.dp)).background(tokens.surface).border(1.dp, tokens.hairline, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Text("${AuraLook.uiZoom}%", color = tokens.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(12.dp)).clickable { setZoom(AuraLook.uiZoom + 5) }, contentAlignment = Alignment.Center) {
                    Text("+", color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }
            PeqChips(listOf("60" to "60%", "70" to "70%", "80" to "80%", "100" to "100%"), { it.toInt() == AuraLook.uiZoom }, tokens, 4) { AuraLook.uiZoom = it.toInt(); AuraLook.save(ctx) }
            ThemePreviewPicker(themeId, tokens, onTheme)
            Text("สีเน้นอิสระ", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf<Color?>(null) + ACCENTS.map { Color(it) }).forEach { c ->
                    Box(Modifier.size(32.dp).clip(CircleShape).background(c ?: tokens.elevated)
                        .border(2.dp, if (c == customAccent) tokens.textPrimary else tokens.hairline, CircleShape).clickable { onAccent(c) },
                        contentAlignment = Alignment.Center) {
                        if (c == null) Icon(Icons.Rounded.Block, "ค่าของธีม", tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dot-Matrix Grid", Modifier.weight(1f), color = tokens.textPrimary, fontSize = 12.sp)
                Switch(checked = dotGridOn, onCheckedChange = onDotGrid)
            }
        }
        Fold(titles[1], tokens, panelAlpha, false, "สีตามปก แสงตามจังหวะ", if (AuraLook.reactive) "ตอบสนอง ${AuraLook.pulse}%" else "ปิด", Icons.Rounded.GraphicEq) {
            SwitchRow("ธีมสีตามปกเพลง", "แสงและไฮไลต์ทั้งแอปเปลี่ยนตามปกที่กำลังเล่น", AuraLook.coverAccent, tokens) { AuraLook.coverAccent = it; AuraLook.save(ctx) }
            SwitchRow("UI ตอบสนองเสียง", "แสงและปกเต้นตามเบสและจังหวะจริง", AuraLook.reactive, tokens) { AuraLook.reactive = it; AuraLook.save(ctx) }
            if (AuraLook.reactive) DspSliderRow("ความแรงการตอบสนอง", AuraLook.pulse.toFloat(), 0f, 100f, "%", tokens) { AuraLook.pulse = it.toInt(); AuraLook.save(ctx) }
        }
        Fold(titles[2], tokens, panelAlpha, false, "ออโรร่า วอลเปเปอร์ จอ OLED", auroraPal.title, Icons.Rounded.Image) {
            Text("Aurora backdrop", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            AuroraPalette.entries.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { pal ->
                        val sel = pal == auroraPal
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (sel) tokens.accent.copy(alpha = 0.16f) else tokens.elevated)
                                .border(if (sel) 2.dp else 1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(14.dp))
                                .clickable { onPalette(pal) }.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val cols = when (pal) {
                                AuroraPalette.ACCENT -> listOf(tokens.accent, tokens.accent.hueShift(35f), tokens.accent.hueShift(-30f, 0.6f))
                                AuroraPalette.COVER -> listOf(Color(0xFFFF5AC8), Color(0xFF58C8FF), Color(0xFFFFE066))
                                else -> listOf(pal.c0, pal.c1, pal.c2)
                            }
                            Box(Modifier.size(34.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(cols)))
                            Spacer(Modifier.height(4.dp))
                            Text(pal.title, color = if (sel) tokens.textPrimary else tokens.textMuted, fontSize = 9.sp, maxLines = 1)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            DspSliderRow("ความสว่าง (0 = ปิด ประหยัดแบต)", auroraBright * 100f, 0f, 100f, "%", tokens) { onBright(it / 100f) }
            DspSliderRow("ความเร็วการไหลของแสง", AuraLook.auroraSpeed.toFloat(), 0f, 250f, "%", tokens) { AuraLook.auroraSpeed = it.toInt(); AuraLook.save(ctx) }
            SwitchRow("ตามจังหวะเพลง", "แสงเต้นตามเบส กลาง และจังหวะ", AuraLook.reactive, tokens) { AuraLook.reactive = it; AuraLook.save(ctx) }

            Text("วอลเปเปอร์ (นำเข้ารูป)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            ImageSlot(AuraImageKind.BACKGROUND, tokens)
            if (AuraImages.get(AuraImageKind.BACKGROUND) != null) {
                DspSliderRow("ความทึบรูป", AuraLook.wpOpacity.toFloat(), 0f, 100f, "%", tokens) { AuraLook.wpOpacity = it.toInt(); AuraLook.save(ctx) }
                DspSliderRow("เบลอรูป", AuraLook.wpBlur.toFloat(), 0f, 40f, " px", tokens) { AuraLook.wpBlur = it.toInt(); AuraLook.save(ctx) }
                DspSliderRow("เงามืดทับรูป", AuraLook.wpTint.toFloat(), 0f, 90f, "%", tokens) { AuraLook.wpTint = it.toInt(); AuraLook.save(ctx) }
            }

            Text("หรี่จอ OLED เมื่อไม่แตะ", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            SwitchRow(if (AuraLook.idleOn) "เปิด (${AuraLook.idleSec} วิ)" else "ปิด", "ใช้กับธีม OLED Pitch Black: จอหรี่ลงเมื่อไม่มีการแตะ แตะจอเพื่อปลุกทันที", AuraLook.idleOn, tokens) { AuraLook.idleOn = it; AuraLook.save(ctx) }
            if (AuraLook.idleOn) {
                DspSliderRow("หรี่หลัง", AuraLook.idleSec.toFloat(), 5f, 120f, " วิ", tokens) { AuraLook.idleSec = it.toInt(); AuraLook.save(ctx) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(10, 15, 30, 60).forEach { v -> Chip("${v}s", AuraLook.idleSec == v, tokens) { AuraLook.idleSec = v; AuraLook.save(ctx) } } }
            }
        }
        Fold(titles[3], tokens, panelAlpha, false, "สกินพรีเมียม ความทึบ เบลอ", "ทึบ ${(panelAlpha * 100).toInt()}%", Icons.Rounded.Tune) {
            Text("Premium Skin", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("ปรับความเงา แสงขอบ ความลึกของการ์ด และความทึบแถบบน/เมนูล่าง", color = tokens.textMuted, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { AuraLook.resetSkin(ctx) }) { Text("Reset", fontSize = 11.sp) }
                listOf(
                    Triple("Crystal", intArrayOf(140, 130, 60, 70), 0.45f),
                    Triple("Satin", intArrayOf(90, 80, 100, 90), 0.75f),
                    Triple("Matte", intArrayOf(25, 40, 140, 100), 1f)
                ).forEach { (n, v, a) ->
                    Chip(n, AuraLook.skin == n, tokens) {
                        AuraLook.gloss = v[0]; AuraLook.edgeGlow = v[1]; AuraLook.depth = v[2]; AuraLook.barOpacity = v[3]; AuraLook.skin = n
                        AuraLook.save(ctx); onAlpha(a)
                    }
                }
            }
            DspSliderRow("Gloss (ความเงา)", AuraLook.gloss.toFloat(), 0f, 150f, "%", tokens) { AuraLook.gloss = it.toInt(); AuraLook.skin = ""; AuraLook.save(ctx) }
            DspSliderRow("Edge glow (แสงขอบ)", AuraLook.edgeGlow.toFloat(), 0f, 150f, "%", tokens) { AuraLook.edgeGlow = it.toInt(); AuraLook.skin = ""; AuraLook.save(ctx) }
            DspSliderRow("Shadow depth (ความลึก)", AuraLook.depth.toFloat(), 0f, 150f, "%", tokens) { AuraLook.depth = it.toInt(); AuraLook.skin = ""; AuraLook.save(ctx) }
            DspSliderRow("Bar opacity (แถบบน / เมนูล่าง)", AuraLook.barOpacity.toFloat(), 20f, 100f, "%", tokens) { AuraLook.barOpacity = it.toInt(); AuraLook.skin = ""; AuraLook.save(ctx) }

            Text("UI transparency", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Solid" to 1f, "Frosted" to 0.84f, "Clear" to 0.55f, "Airy" to 0.40f, "Crystal" to 0.28f).forEach { (n, a) ->
                    Chip(n, kotlin.math.abs(panelAlpha - a) < 0.02f, tokens) { onAlpha(a) }
                }
            }
            DspSliderRow("ความทึบแผงและการ์ด", panelAlpha * 100f, 20f, 100f, "%", tokens) { onAlpha(it / 100f) }
            val np = NowPlayingLook
            DspSliderRow("ความทึบพื้นหลังหน้าเพลง", np.npOpacity.toFloat(), 30f, 100f, "%", tokens) { np.npOpacity = it.toInt(); np.save(ctx) }
            SwitchRow("ปกเบลอเป็นพื้นหลัง", null, np.coverBg, tokens) { np.coverBg = it; np.save(ctx) }
            if (np.coverBg) {
                DspSliderRow("ความเข้มปกพื้นหลัง", np.coverInt.toFloat(), 20f, 100f, "%", tokens) { np.coverInt = it.toInt(); np.save(ctx) }
                DspSliderRow("ความเบลอปก (0 = ชัด)", np.coverBlur.toFloat(), 0f, 50f, " px", tokens) { np.coverBlur = it.toInt(); np.save(ctx) }
            }
            SwitchRow("ซ่อนหน้าแอปด้านหลังหน้าเพลง", "เห็นแต่แสงไฟและสีพื้นหลัง", np.clearBehind, tokens) { np.clearBehind = it; np.save(ctx) }
            Text("หมายเหตุ: เบลอกระจกแบบทะลุเห็นฉากหลัง (backdrop blur) ทำบน Compose ไม่ได้อย่างประหยัด จึงไม่มีตัวเลื่อน Glass blur / Saturation", color = tokens.textMuted, fontSize = 10.sp)
        }
        Fold(titles[4], tokens, panelAlpha, false, "สไตล์ปุ่มหมุน รูปปก ไอคอนแบรนด์", AuraLook.knobStyle.label, Icons.Rounded.Album) {
            Text("Knob style", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("วัสดุของปุ่ม Quick Lab ทั้งหมด", color = tokens.textMuted, fontSize = 11.sp)
            KnobStyle.entries.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { k ->
                        val sel = AuraLook.knobStyle == k
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (sel) tokens.accent.copy(alpha = 0.12f) else tokens.elevated)
                                .border(if (sel) 2.dp else 1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(16.dp))
                                .clickable { AuraLook.knobStyle = k; AuraLook.save(ctx) }.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            KnobPreview(k, tokens, Modifier.size(72.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(k.label, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(k.desc, color = tokens.textMuted, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
            DspSliderRow("แสงเรืองของปุ่ม (ที่เส้นโค้ง)", AuraLook.knobGlow * 100f, 0f, 150f, "%", tokens) { AuraLook.knobGlow = it / 100f; AuraLook.save(ctx) }
            Text("รูปปกอัลบั้ม", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("อ่านจากไฟล์เพลงอัตโนมัติ รูปนี้ใช้เมื่อเพลงไม่มีปก", color = tokens.textMuted, fontSize = 11.sp)
            ImageSlot(AuraImageKind.COVER, tokens)
            Text("Brand icon (โลโก้มุมซ้ายบน)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            ImageSlot(AuraImageKind.BRAND, tokens)
            OutlinedButton(onClick = { AuraLook.reset(ctx) }) { Text("รีเซ็ตค่าลักษณะทั้งหมดในหน้านี้", fontSize = 11.sp) }
        }
        Fold(titles[5], tokens, panelAlpha, false, "สกิน สัตว์ เส้นกราฟ บรรยากาศ", PeqSkins.byId(PeqLook.skin)?.name ?: "Classic", Icons.Rounded.GraphicEq) {
            PeqSkinSettings(tokens)
            OutlinedButton(onClick = { PeqLook.reset(ctx) }) { Text("รีเซ็ต True PEQ Response", fontSize = 11.sp) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, v: Boolean, tokens: AuraThemeTokens, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (sub != null) Text(sub, color = tokens.textMuted, fontSize = 10.sp)
        }
        Switch(checked = v, onCheckedChange = onChange)
    }
}

/** Static look of a knob material, drawn like the real knob (arc, cap gradient, rim, pointer). */
@Composable
private fun KnobPreview(k: KnobStyle, tokens: AuraThemeTokens, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val c = center; val m = size.minDimension; val r = m * 0.30f
        val arc = k.arc ?: tokens.accent
        val tl = androidx.compose.ui.geometry.Offset(c.x - m * 0.44f, c.y - m * 0.44f); val sz = androidx.compose.ui.geometry.Size(m * 0.88f, m * 0.88f)
        drawArc(tokens.hairline, 135f, 270f, false, tl, sz, style = androidx.compose.ui.graphics.drawscope.Stroke(m * 0.045f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawArc(arc.copy(alpha = 0.3f), 135f, 190f, false, tl, sz, style = androidx.compose.ui.graphics.drawscope.Stroke(m * 0.10f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawArc(arc, 135f, 190f, false, tl, sz, style = androidx.compose.ui.graphics.drawscope.Stroke(m * 0.045f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(k.light, k.dark), c - androidx.compose.ui.geometry.Offset(r * 0.3f, r * 0.4f), r * 1.7f), r, c)
        for (i in 1..4) drawCircle(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.07f), r * (0.2f * i), c, style = androidx.compose.ui.graphics.drawscope.Stroke(0.7f))
        drawCircle(k.rim ?: androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(m * 0.022f))
        val ang = Math.toRadians(325.0); val dir = androidx.compose.ui.geometry.Offset(kotlin.math.cos(ang).toFloat(), kotlin.math.sin(ang).toFloat())
        drawLine(arc, c + dir * (r * 0.5f), c + dir * (r * 0.88f), m * 0.04f, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
fun ImageSlot(kind: AuraImageKind, tokens: AuraThemeTokens) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) AuraImages.set(ctx, kind, uri)
    }
    val img = AuraImages.get(kind)
    if (img != null) Image(img, null, Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
    else Text("ยังไม่ได้เลือกรูป", color = tokens.textSecondary, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { pick.launch(arrayOf("image/*")) }) { Text("เลือกรูป", color = tokens.accentFg) }
        if (img != null) OutlinedButton(onClick = { AuraImages.clear(ctx, kind) }) { Text("ลบ") }
    }
}



@Composable
private fun PeqChips(options: List<Pair<String, String>>, isOn: (String) -> Boolean, tokens: AuraThemeTokens, perRow: Int = 3, onClick: (String) -> Unit) {
    options.chunked(perRow).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { (id, label) ->
                val on = isOn(id)
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) tokens.accent.copy(0.18f) else tokens.elevated)
                        .border(1.dp, if (on) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                        .clickable { onClick(id) }.padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(label, color = if (on) tokens.accent else tokens.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A live miniature of the chosen skin: same backdrop, curve style and creatures as the real graph, on a demo curve. */
@Composable
private fun PeqSkinPreview(skin: PeqSkin?, tokens: AuraThemeTokens) {
    val scene = remember { PeqScene() }
    val scratch = remember { Path() }
    val shader = remember { createPeqShader() }
    val tick = rememberPeqSceneClock(scene, skin != null, skin)
    Canvas(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(14.dp)).background(skin?.colBg ?: tokens.canvasBg)) {
        if (skin == null) {
            drawRect(Brush.verticalGradient(listOf(tokens.canvasBg, tokens.elevated)))
            return@Canvas
        }
        tick.longValue
        scene.w = size.width; scene.h = size.height
        val n = 120
        val xs = FloatArray(n) { it / (n - 1f) * size.width }
        val ys = FloatArray(n) { i ->
            val x = i / (n - 1f)
            size.height * (0.5f - 0.2f * kotlin.math.sin(x * 6.2f + 0.6f) * (0.5f + 0.5f * x) - 0.1f * kotlin.math.exp(-((x - 0.2f) * (x - 0.2f)) * 60f))
        }
        scene.curveY = { x -> ys[((x / size.width) * (n - 1)).toInt().coerceIn(0, n - 1)] }
        drawSkinBackdrop(scene, skin, shader, PeqLook.oled, PeqSkins.effAtmos(skin), PeqLook.tension, PeqLook.gpuWater)
        drawSkinCurve(PeqSkins.effCurve(skin), xs, ys, n, skin, scene.time, scene.sub, PeqLook.tension, PeqLook.bloom, scratch)
        if (PeqLook.creatures) with(scene) { drawCreatures(skin, PeqLook.companion) }
    }
}

@Composable
private fun PeqSkinSettings(tokens: AuraThemeTokens) {
    val ctx = LocalContext.current
    fun save() = PeqLook.save(ctx)
    val skin = PeqSkins.byId(PeqLook.skin)
    PeqSkinPreview(skin, tokens)
    Text("ธีมกราฟิก", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    Text("Classic = กราฟแบบเดิม  •  เลือกสกินแล้วดูผลได้ที่หน้า ปรับแต่งเสียง → True PEQ Response", color = tokens.textMuted, fontSize = 11.sp)
    PeqChips(listOf("classic" to "Classic") + PeqSkins.all.map { it.id to it.name }, { it == PeqLook.skin }, tokens, 2) { PeqLook.skin = it; save() }
    if (skin != null) {
        Text("เส้นกราฟ", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        PeqChips(listOf("" to "ตามสกิน") + PeqSkins.curves, { it == PeqLook.curveStyle }, tokens) { PeqLook.curveStyle = it; save() }
        SwitchRow("ฉากพื้นหลัง/พื้น", "ภูเขา ป่า เมือง พื้นสะท้อน แสงลอด ตามแต่ละสกิน", PeqLook.scenery, tokens) { PeqLook.scenery = it; save() }
        SwitchRow("สัตว์ในกราฟ", "สัตว์ลอยตามเส้น EQ และขยับตามเบส", PeqLook.creatures, tokens) { PeqLook.creatures = it; save() }
        if (PeqLook.creatures) {
            SwitchRow("สัตว์สไตล์ญี่ปุ่น (วอชิ/หมึก)", "ชุดใหม่ 12 ตัว เปลี่ยนท่าเองตามเพลง: บิน นั่ง นอน ร้อง กระโจน", PeqLook.jpCreatures, tokens) { PeqLook.jpCreatures = it; save() }
            if (PeqLook.jpCreatures) PeqChips(listOf("0" to "เรียบมินิมอล", "1" to "หมึกพู่กัน", "2" to "ลายทองคำเปลว"), { it == PeqLook.creatureStyle.toString() }, tokens) { PeqLook.creatureStyle = it.toInt(); save() }
            Text("สัตว์หลัก", color = tokens.textMuted, fontSize = 11.sp)
            PeqChips(listOf("" to "ตามสกิน") + PeqSkins.creatures, { it == PeqLook.c1 }, tokens) { PeqLook.c1 = it; save() }
            SwitchRow("สัตว์คู่หู", null, PeqLook.companion, tokens) { PeqLook.companion = it; save() }
            if (PeqLook.companion) PeqChips(listOf("" to "ตามสกิน") + PeqSkins.creatures, { it == PeqLook.c2 }, tokens) { PeqLook.c2 = it; save() }
            DspSliderRow("ความเร็วการเคลื่อนไหว", PeqLook.speed * 100f, 30f, 200f, "%", tokens) { PeqLook.speed = it / 100f; save() }
        }
        Text("บรรยากาศ (เลือกซ้อนได้)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        val cur = PeqSkins.effAtmos(skin)
        PeqChips(listOf("" to "ตามสกิน", "none" to "ปิด") + PeqSkins.atmosList, { id -> if (id == "") PeqLook.atmos == "" else if (id == "none") PeqLook.atmos == "none" else id in cur }, tokens) { id ->
            PeqLook.atmos = when (id) {
                "", "none" -> id
                else -> (if (id in cur) cur - id else cur + id).let { if (it.isEmpty()) "none" else it.joinToString(",") }
            }
            save()
        }
        DspSliderRow("ความตึงผิวน้ำ", PeqLook.tension * 100f, 0f, 100f, "%", tokens) { PeqLook.tension = it / 100f; save() }
        DspSliderRow("แสงเรือง (Bloom)", PeqLook.bloom * 100f, 0f, 100f, "%", tokens) { PeqLook.bloom = it / 100f; save() }
        SwitchRow("พื้นหลังดำสนิท (OLED)", "ปิดสีพื้นของสกิน ประหยัดแบตบนจอ OLED", PeqLook.oled, tokens) { PeqLook.oled = it; save() }
        SwitchRow("ผิวน้ำ GPU (Android 13+)", "แสงน้ำแบบ shader สำหรับสไตล์น้ำ/ออโรร่า/โอปอล/ผ้าไหม", PeqLook.gpuWater, tokens) { PeqLook.gpuWater = it; save() }
    }
    SwitchRow("กลั่นกราฟ (DISTILL)", "สเปกตรัมไม่กระเพื่อมเกินเส้นที่ตั้ง ส่วนที่ระบบดันเกินแสดงเป็นแท่งแดง", PeqLook.distill, tokens) { PeqLook.distill = it; save() }
    if (PeqLook.distill) DspSliderRow("เพดานเผื่อ", PeqLook.distillTol, 0f, 8f, " dB", tokens) { PeqLook.distillTol = it; save() }
    SwitchRow("เส้นผลจริง (REAL)", "เส้นขาวผลจริงหลัง DSP + แท่งชมพู/ฟ้าบอกว่าระบบดัน/ดึงต่างจากที่ตั้ง", PeqLook.showReal, tokens) { PeqLook.showReal = it; save() }
    if (PeqLook.showReal) DspSliderRow("ความไวเส้นผลจริง", PeqLook.realSpeed * 100f, 0f, 100f, "%", tokens) { PeqLook.realSpeed = it / 100f; save() }
}
