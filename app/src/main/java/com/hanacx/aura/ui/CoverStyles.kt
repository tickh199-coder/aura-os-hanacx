package com.hanacx.aura.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.hanacx.aura.model.AuraThemeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The 16 cover designs of the web Now Playing page. [tilt] = how much the card sways in 3D while playing. */
enum class CoverStyle(val id: String, val label: String, val icon: ImageVector, val tilt: Float) {
    PICDISC("picdisc", "แผ่นภาพ", Icons.Rounded.Album, 0.6f),
    VINYL("vinyl", "แผ่นดำคลาสสิก", Icons.Rounded.Adjust, 0.5f),
    CD("cd", "ซีดีโฮโลแกรม", Icons.Rounded.BlurCircular, 0.6f),
    SLEEVE("sleeve", "แผ่นในซอง", Icons.Rounded.LibraryMusic, 0.8f),
    CARD("card", "ปกเดิม", Icons.Rounded.CropSquare, 0f),
    CLEAN("clean", "มินิมอล", Icons.Rounded.Image, 0.9f),
    POSTER("poster", "โปสเตอร์", Icons.Rounded.Wallpaper, 0.8f),
    ARCH("arch", "โค้งอาร์ช", Icons.Rounded.Style, 0.9f),
    STACK("stack", "การ์ดซ้อน", Icons.Rounded.Layers, 0.9f),
    POLAROID("polaroid", "โพลารอยด์", Icons.Rounded.Photo, 1f),
    GALLERY("gallery", "กรอบแกลเลอรี", Icons.Rounded.Collections, 0.8f),
    CRYSTAL("crystal", "คริสตัลกระจก", Icons.Rounded.AutoAwesome, 1.1f),
    HOLO("holo", "โฮโลฟอยล์", Icons.Rounded.Star, 1.3f),
    FLOAT3D("float3d", "การ์ดลอย 3D", Icons.Rounded.ViewInAr, 1.25f),
    NEON("neon", "แอมบิไลท์", Icons.Rounded.LightMode, 0.9f),
    JEWEL("jewel", "กล่องซีดี", Icons.Rounded.Inventory2, 0.9f);

    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: PICDISC }
}

/** Three vivid colours from the cover (hue-bucketed, saturation-weighted) used for glows and foil. Cheap: 24x24 sample. */
@Composable
fun rememberCoverPalette(art: ImageBitmap?, fallback: Color): List<Color> = remember(art, fallback) {
    val def = listOf(fallback, fallback.copy(alpha = 1f), fallback)
    if (art == null) return@remember def
    runCatching {
        val src = art.asAndroidBitmap().let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        val tiny = Bitmap.createScaledBitmap(src, 24, 24, true)
        val px = IntArray(24 * 24); tiny.getPixels(px, 0, 24, 0, 0, 24, 24)
        val w = FloatArray(12); val rr = FloatArray(12); val gg = FloatArray(12); val bb = FloatArray(12)
        val hsv = FloatArray(3)
        for (p in px) {
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[2] < 0.18f) continue
            val k = (hsv[0] / 30f).toInt().coerceIn(0, 11)
            val wt = hsv[1] * hsv[1] * hsv[2] + 0.001f
            w[k] += wt; rr[k] += android.graphics.Color.red(p) * wt; gg[k] += android.graphics.Color.green(p) * wt; bb[k] += android.graphics.Color.blue(p) * wt
        }
        val order = (0 until 12).filter { w[it] > 0.02f }.sortedByDescending { w[it] }
        val picked = ArrayList<Int>()
        for (k in order) if (picked.size < 3 && picked.all { val d = kotlin.math.abs(it - k); minOf(d, 12 - d) >= 2 }) picked.add(k)
        val cols = picked.map { k ->
            val c = android.graphics.Color.rgb((rr[k] / w[k]).toInt(), (gg[k] / w[k]).toInt(), (bb[k] / w[k]).toInt())
            android.graphics.Color.colorToHSV(c, hsv)
            hsv[1] = maxOf(hsv[1], 0.6f); hsv[2] = maxOf(hsv[2], 0.88f)
            Color(android.graphics.Color.HSVToColor(hsv))
        }.toMutableList()
        if (cols.isEmpty()) cols.add(fallback)
        while (cols.size < 3) {
            android.graphics.Color.colorToHSV(cols[0].toArgb(), hsv)
            hsv[0] = (hsv[0] + 50f * cols.size) % 360f
            cols.add(Color(android.graphics.Color.HSVToColor(hsv)))
        }
        cols
    }.getOrDefault(def)
}

@Composable
private fun Face(art: ImageBitmap?, logo: ImageBitmap?, tokens: AuraThemeTokens, modifier: Modifier) {
    when {
        art != null -> Image(art, null, modifier, contentScale = ContentScale.Crop)
        logo != null -> Image(logo, null, modifier.background(Color.White).padding(14.dp), contentScale = ContentScale.Fit)
        else -> Box(modifier.background(Brush.linearGradient(listOf(tokens.accent, tokens.chassis))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.fillMaxSize(0.38f))
        }
    }
}

private val archShape = GenericShape { size, _ ->
    moveTo(0f, size.height); lineTo(0f, size.width / 2f)
    arcTo(Rect(0f, 0f, size.width, size.width), 180f, 180f, false)
    lineTo(size.width, size.height); close()
}

/**
 * One cover stage for all 16 designs. Spin / sway / foil sweep are State objects read only inside graphicsLayer/draw
 * lambdas, so the animation never recomposes anything.
 */
@Composable
fun CoverStage(
    style: CoverStyle, art: ImageBitmap?, logo: ImageBitmap?, isPlaying: Boolean, bass: Float, motion: Boolean,
    pal: List<Color>, panel: Color?, tokens: AuraThemeTokens, modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "cover")
    val spin = inf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (style == CoverStyle.CD) 3600 else 5200, easing = LinearEasing)), label = "spin")
    val sway = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(7500, easing = LinearEasing)), label = "sway")
    val sweep = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "sweep")
    val arm by animateFloatAsState(if (isPlaying && motion) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 60f), label = "arm")
    val live = motion && isPlaying
    val disc = style == CoverStyle.PICDISC || style == CoverStyle.VINYL || style == CoverStyle.CD

    Box(
        modifier.aspectRatio(1f).let { if (panel != null) it.clip(RoundedCornerShape(28.dp)).background(panel).padding(10.dp) else it }
            .graphicsLayer {
                val s = 1f + bass * (if (disc) 0.05f else 0.035f); scaleX = s; scaleY = s
                if (motion && style.tilt > 0f) {
                    val a = sin(sway.value * 2f * PI.toFloat()); val b = cos(sway.value * 2f * PI.toFloat())
                    rotationY = 6f * style.tilt * a; rotationX = 3f * style.tilt * b
                    cameraDistance = 14f * density
                    if (style == CoverStyle.POLAROID) rotationZ = -2.5f * a
                    if (style == CoverStyle.FLOAT3D) translationY = -8.dp.toPx() * (0.5f + 0.5f * b)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when (style) {
            CoverStyle.PICDISC, CoverStyle.VINYL, CoverStyle.CD -> DiscBody(style, art, logo, live, spin, arm, tokens)
            CoverStyle.SLEEVE -> Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxHeight(0.86f).aspectRatio(1f).align(Alignment.CenterEnd)
                        .graphicsLayer { rotationZ = if (live) spin.value else 0f }
                        .clip(CircleShape).background(Color(0xFF0A0A0E))
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        for (i in 0 until 9) drawCircle(Color.White.copy(alpha = 0.06f), size.minDimension * (0.47f - i * 0.028f), style = Stroke(0.7.dp.toPx()))
                        drawCircle(pal[0], size.minDimension * 0.15f)
                        drawCircle(Color.Black, size.minDimension * 0.03f)
                    }
                }
                Face(art, logo, tokens, Modifier.fillMaxHeight(0.86f).aspectRatio(1f).align(Alignment.CenterStart).shadow(14.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)))
            }
            CoverStyle.CARD -> Face(art, logo, tokens, Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)).border(1.dp, tokens.strong, RoundedCornerShape(22.dp)))
            CoverStyle.CLEAN -> Face(art, logo, tokens, Modifier.fillMaxSize(0.94f).shadow(26.dp, RoundedCornerShape(30.dp), ambientColor = pal[0], spotColor = pal[0]).clip(RoundedCornerShape(30.dp)))
            CoverStyle.POSTER -> Box(Modifier.fillMaxSize(0.92f).shadow(18.dp, RoundedCornerShape(3.dp)).background(Color(0xFFF4F1EA)).padding(10.dp)) {
                Column(Modifier.fillMaxSize()) {
                    Face(art, logo, tokens, Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(9.dp))
                    Box(Modifier.height(3.dp).fillMaxWidth(0.42f).background(Color.Black.copy(alpha = 0.65f)))
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.height(2.dp).fillMaxWidth(0.26f).background(Color.Black.copy(alpha = 0.3f)))
                    Spacer(Modifier.height(2.dp))
                }
            }
            CoverStyle.ARCH -> Face(art, logo, tokens, Modifier.fillMaxSize(0.9f).shadow(20.dp, archShape).clip(archShape).border(2.dp, Color.White.copy(alpha = 0.5f), archShape))
            CoverStyle.STACK -> Box(Modifier.fillMaxSize(0.88f)) {
                for (i in 2 downTo 1) Face(art, logo, tokens, Modifier.fillMaxSize().graphicsLayer {
                    val sc = 1f - 0.08f * i; scaleX = sc; scaleY = sc; translationY = -size.height * 0.055f * i; alpha = 0.7f - 0.25f * i
                }.clip(RoundedCornerShape(20.dp)))
                Face(art, logo, tokens, Modifier.fillMaxSize().shadow(20.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)))
            }
            CoverStyle.POLAROID -> Box(Modifier.fillMaxSize(0.86f).shadow(20.dp, RoundedCornerShape(3.dp)).background(Color(0xFFFAFAF7)).padding(start = 11.dp, end = 11.dp, top = 11.dp, bottom = 40.dp)) {
                Face(art, logo, tokens, Modifier.fillMaxSize())
            }
            CoverStyle.GALLERY -> Box(
                Modifier.fillMaxSize(0.9f).shadow(22.dp, RoundedCornerShape(2.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFD9B35A), Color(0xFF7C5A1E), Color(0xFFC9A24B)))).padding(11.dp)
            ) { Box(Modifier.fillMaxSize().background(Color(0xFFF2EEE4)).padding(15.dp)) { Face(art, logo, tokens, Modifier.fillMaxSize()) } }
            CoverStyle.CRYSTAL -> Box(Modifier.fillMaxSize(0.92f).shadow(26.dp, RoundedCornerShape(28.dp), ambientColor = pal[0], spotColor = pal[1]).clip(RoundedCornerShape(28.dp))) {
                Face(art, logo, tokens, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f), Color.Transparent, Color.White.copy(alpha = 0.08f)), Offset.Zero, Offset(size.width, size.height)))
                    drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.8f), Color.White.copy(alpha = 0.1f), Color.White.copy(alpha = 0.5f))), cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()), style = Stroke(2.dp.toPx()))
                }
            }
            CoverStyle.HOLO -> Box(Modifier.fillMaxSize(0.92f).shadow(22.dp, RoundedCornerShape(20.dp), ambientColor = pal[1], spotColor = pal[2]).clip(RoundedCornerShape(20.dp))) {
                Face(art, logo, tokens, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    val rainbow = listOf(pal[0], pal[1], pal[2], Color(0xFFFFE066), Color(0xFF66FFD6), pal[0])
                    rotate(sweep.value * 360f) {
                        drawRect(Brush.sweepGradient(rainbow.map { it.copy(alpha = 0.34f) }, center), size = Size(size.width, size.height), blendMode = BlendMode.Screen)
                    }
                }
            }
            CoverStyle.FLOAT3D -> Face(art, logo, tokens, Modifier.fillMaxSize(0.88f).shadow(34.dp, RoundedCornerShape(24.dp), ambientColor = pal[1], spotColor = pal[1]).clip(RoundedCornerShape(24.dp)))
            CoverStyle.NEON -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Face(art, logo, tokens, Modifier.fillMaxSize(0.98f).graphicsLayer { alpha = 0.55f + bass * 0.35f }.blur(38.dp))
                Face(art, logo, tokens, Modifier.fillMaxSize(0.82f).clip(RoundedCornerShape(22.dp)).border(2.dp, pal[0], RoundedCornerShape(22.dp)))
            }
            CoverStyle.JEWEL -> Box(Modifier.fillMaxSize(0.9f).shadow(20.dp, RoundedCornerShape(6.dp)).background(Color(0xFF111114)).padding(4.dp)) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxHeight().width(22.dp).background(Brush.horizontalGradient(listOf(Color(0xFF1B1B20), Color(0xFF2C2C33)))))
                    Face(art, logo, tokens, Modifier.fillMaxSize())
                }
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent), Offset.Zero, Offset(size.width * 0.6f, size.height * 0.6f)))
                }
            }
        }
    }
}

@Composable
private fun DiscBody(
    style: CoverStyle, art: ImageBitmap?, logo: ImageBitmap?, live: Boolean,
    spin: State<Float>, arm: Float, tokens: AuraThemeTokens
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize(if (style == CoverStyle.VINYL) 0.94f else 0.9f)
                .graphicsLayer { rotationZ = if (live) spin.value else 0f }
                .clip(CircleShape).background(Color(0xFF050507)).border(1.5.dp, tokens.strong, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            when (style) {
                CoverStyle.VINYL -> {
                    Canvas(Modifier.fillMaxSize()) {
                        val m = size.minDimension
                        for (i in 0 until 16) drawCircle(Color.White.copy(alpha = if (i % 3 == 0) 0.10f else 0.045f), m * (0.495f - i * 0.0185f), style = Stroke(0.7.dp.toPx()))
                    }
                    Face(art, logo, tokens, Modifier.fillMaxSize(0.38f).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape))
                }
                else -> Face(art, logo, tokens, Modifier.fillMaxSize())
            }
            Canvas(Modifier.fillMaxSize()) {
                val m = size.minDimension
                if (style == CoverStyle.CD) {
                    drawCircle(Brush.sweepGradient(listOf(Color(0x55FF5AC8), Color(0x5558C8FF), Color(0x55FFE066), Color(0x5566FFD6), Color(0x55FF5AC8)), center), m / 2f, blendMode = BlendMode.Screen)
                    drawCircle(Color.White.copy(alpha = 0.55f), m * 0.16f, style = Stroke(m * 0.045f))
                }
                if (style != CoverStyle.VINYL) {
                    drawCircle(Color.Black.copy(alpha = 0.30f), m / 2f, style = Stroke(m * 0.012f))
                    drawCircle(Color(0xFF020203), m * 0.052f)
                    drawCircle(Color.White.copy(alpha = 0.18f), m * 0.052f, style = Stroke(1.dp.toPx()))
                } else drawCircle(Color(0xFF020203), m * 0.018f)
            }
        }
        // fixed light: highlights stay still while the disc turns under them
        Canvas(Modifier.fillMaxSize(if (style == CoverStyle.VINYL) 0.94f else 0.9f)) {
            drawCircle(
                Brush.sweepGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = 0.14f), Color.Transparent), center
                ),
                size.minDimension / 2f
            )
        }
        if (style == CoverStyle.VINYL) Canvas(Modifier.fillMaxSize()) {
            // tonearm swings onto the record while playing
            val pivot = Offset(size.width * 0.93f, size.height * 0.07f)
            rotate(8f + 20f * arm, pivot) {
                val len = size.height * 0.66f
                val end = Offset(pivot.x, pivot.y + len)
                drawLine(Color(0xFFB9BCC4), pivot, end, 3.5.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.5f), pivot.copy(x = pivot.x - 1.dp.toPx()), end.copy(x = end.x - 1.dp.toPx()), 1.dp.toPx(), StrokeCap.Round)
                drawRoundRect(Color(0xFF8A8D96), Offset(end.x - 7.dp.toPx(), end.y - 4.dp.toPx()), Size(14.dp.toPx(), 18.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            }
            drawCircle(Color(0xFF2B2D33), 11.dp.toPx(), pivot)
            drawCircle(Color(0xFF8A8D96), 5.dp.toPx(), pivot)
        }
    }
}
