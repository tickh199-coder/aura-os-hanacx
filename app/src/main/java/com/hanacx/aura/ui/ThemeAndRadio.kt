package com.hanacx.aura.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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

enum class AuraImageKind(val file: String) { BACKGROUND("aura_bg"), COVER("aura_cover") }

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
        Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(tokens.chassis.copy(alpha = 0.55f)))
    }
}

/** Embedded cover art of local tracks (ID3 / FLAC picture / MP4 covr), decoded off the main thread and cached. */
object TrackArt {
    private val art = mutableStateMapOf<String, ImageBitmap>()
    private val tried = HashSet<String>()
    /** The track currently playing (set by the player); AuraCover shows its embedded picture first. */
    var current by mutableStateOf<Uri?>(null)

    fun get(uri: Uri?): ImageBitmap? = uri?.let { art[it.toString()] }

    suspend fun ensure(ctx: Context, uri: Uri) {
        val key = uri.toString()
        synchronized(tried) { if (!tried.add(key)) return }
        val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val r = android.media.MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, uri)
                    val b = r.embeddedPicture ?: return@runCatching null
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(b, 0, b.size, o)
                    var sample = 1
                    while (o.outWidth / sample > 768 || o.outHeight / sample > 768) sample *= 2
                    BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                } finally { runCatching { r.release() } }
            }.getOrNull()
        }
        if (bmp != null) art[key] = bmp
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
    androidx.compose.runtime.LaunchedEffect(uri) { TrackArt.ensure(ctx, uri) }
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.size(size).clip(shape).background(tokens.elevated).border(1.dp, tokens.hairline, shape), contentAlignment = Alignment.Center) {
        val b = TrackArt.get(uri)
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
    val titles = listOf("ธีมและสี", "ตอบสนองเพลง", "พื้นหลังและแสง", "ความโปร่งใสและสกิน", "ปุ่มและรูปปก")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${titles.size} หมวด", Modifier.weight(1f), color = tokens.textMuted, fontSize = 11.sp)
            OutlinedButton(onClick = { titles.forEach { folds[it] = false } }) { Text("หุบทั้งหมด", fontSize = 11.sp) }
            OutlinedButton(onClick = { titles.forEach { folds[it] = true } }) { Text("เปิดทั้งหมด", fontSize = 11.sp) }
        }
        Fold(titles[0], tokens, panelAlpha, true, "ธีมวัสดุ สีเน้น ลายจุด", themeId.title, Icons.Rounded.Palette) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ธีมสีตามปกเพลงที่กำลังเล่น", Modifier.weight(1f), color = tokens.textPrimary, fontSize = 12.sp)
                Switch(checked = AuraLook.coverAccent, onCheckedChange = { AuraLook.coverAccent = it; AuraLook.save(ctx) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("แสงพื้นหลังตอบสนองเสียง (เบส/กลาง/แหลม)", Modifier.weight(1f), color = tokens.textPrimary, fontSize = 12.sp)
                Switch(checked = AuraLook.reactive, onCheckedChange = { AuraLook.reactive = it; AuraLook.save(ctx) })
            }
            if (AuraLook.reactive) DspSliderRow("ความแรงการตอบสนอง", AuraLook.pulse.toFloat(), 0f, 100f, "%", tokens) { AuraLook.pulse = it.toInt(); AuraLook.save(ctx) }
        }
        Fold(titles[2], tokens, panelAlpha, false, "ออโรร่า วอลเปเปอร์", auroraPal.title, Icons.Rounded.Image) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AuroraPalette.entries.forEach { Chip(it.title, it == auroraPal, tokens) { onPalette(it) } }
            }
            DspSliderRow("Aurora Brightness", auroraBright * 100f, 0f, 100f, "%", tokens) { onBright(it / 100f) }
            DspSliderRow("ความเร็วการไหลของแสง", AuraLook.auroraSpeed.toFloat(), 0f, 250f, "%", tokens) { AuraLook.auroraSpeed = it.toInt(); AuraLook.save(ctx) }
            ImageSlot(AuraImageKind.BACKGROUND, tokens)
        }
        Fold(titles[3], tokens, panelAlpha, false, "สกินแผง ความทึบ", "ทึบ ${(panelAlpha * 100).toInt()}%", Icons.Rounded.Tune) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("คริสตัล (ใส)" to 0.45f, "ซาติน" to 0.75f, "แมตต์ (ทึบ)" to 1f).forEach { (n, a) ->
                    Chip(n, AuraLook.skin == n, tokens) { AuraLook.skin = n; AuraLook.save(ctx); onAlpha(a) }
                }
            }
            DspSliderRow("Panel Opacity", panelAlpha * 100f, 20f, 100f, "%", tokens) { onAlpha(it / 100f) }
        }
        Fold(titles[4], tokens, panelAlpha, false, "สไตล์ปุ่มหมุน รูปปก", AuraLook.knobStyle.label, Icons.Rounded.Album) {
            Text("สไตล์ปุ่มหมุน", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KnobStyle.entries.forEach { k ->
                    val sel = AuraLook.knobStyle == k
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { AuraLook.knobStyle = k; AuraLook.save(ctx) }) {
                        Box(
                            Modifier.size(46.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(k.light, k.dark)))
                                .border(if (sel) 2.dp else 1.dp, if (sel) tokens.accent else (k.rim ?: tokens.hairline), CircleShape)
                        )
                        Text(k.label, color = if (sel) tokens.accent else tokens.textMuted, fontSize = 10.sp)
                    }
                }
            }
            DspSliderRow("แสงเรืองของปุ่ม", AuraLook.knobGlow * 100f, 0f, 150f, "%", tokens) { AuraLook.knobGlow = it / 100f; AuraLook.save(ctx) }
            ImageSlot(AuraImageKind.COVER, tokens)
            OutlinedButton(onClick = { AuraLook.reset(ctx) }) { Text("รีเซ็ตค่าตอบสนอง/ปุ่ม", fontSize = 11.sp) }
        }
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

