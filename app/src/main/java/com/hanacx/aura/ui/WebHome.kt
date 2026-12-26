package com.hanacx.aura.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.AuraThemeTokens

/** Animated 4-bar equaliser glyph (web "NOW PLAYING" marker and the active library row). Heights are read in draw only. */
@Composable
fun EqBars(color: Color, playing: Boolean, modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "eq")
    val hs = listOf(520, 380, 610, 450).mapIndexed { i, ms ->
        inf.animateFloat(0.25f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Reverse, initialStartOffset = androidx.compose.animation.core.StartOffset(i * 90)), label = "eq$i")
    }
    Canvas(modifier) {
        val n = 4; val gap = size.width * 0.12f; val bw = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val h = size.height * if (playing) hs[i].value else 0.3f
            drawRoundRect(color, Offset(i * (bw + gap), size.height - h), Size(bw, h), CornerRadius(bw / 2f))
        }
    }
}

/** Rounded cover with the thin colour ring of the web hero (ring colours come from the cover palette). */
@Composable
fun RingCover(art: ImageBitmap?, size: Dp, pal: List<Color>, tokens: AuraThemeTokens, modifier: Modifier = Modifier) {
    // A true circle: round cover art inside one solid ring in the cover's own colour (no more circle drawn over a rounded square).
    val ringW = (size.value * 0.05f).coerceIn(2f, 4f).dp
    val ringColor = if (art != null) pal[0] else tokens.hairline
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = ringW.toPx()
            drawCircle(ringColor, radius = (this.size.minDimension - w) / 2f, style = Stroke(w))
        }
        Box(Modifier.fillMaxSize().padding(ringW + 2.dp).clip(CircleShape).background(tokens.elevated), contentAlignment = Alignment.Center) {
            if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Rounded.Album, null, tint = tokens.textMuted, modifier = Modifier.size(size * 0.45f))
        }
    }
}

/** Thin web-style seek bar: rounded track, dark fill, tap or drag to seek. */
@Composable
fun ThinSeekBar(progress: Float, enabled: Boolean, tokens: AuraThemeTokens, modifier: Modifier = Modifier, onDrag: (Float) -> Unit, onDone: () -> Unit) {
    val onDragNow by rememberUpdatedState(onDrag)
    val onDoneNow by rememberUpdatedState(onDone)
    Canvas(
        modifier.height(26.dp)
            .pointerInput(enabled) { if (enabled) detectTapGestures { o -> onDragNow((o.x / size.width).coerceIn(0f, 1f)); onDoneNow() } }
            .pointerInput(enabled) {
                if (enabled) detectDragGestures(
                    onDragStart = { o -> onDragNow((o.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = { onDoneNow() }, onDragCancel = { onDoneNow() }
                ) { c, _ -> c.consume(); onDragNow((c.position.x / size.width).coerceIn(0f, 1f)) }
            }
    ) {
        val h = 6.dp.toPx(); val y = (size.height - h) / 2f
        drawRoundRect(tokens.textMuted.copy(alpha = 0.28f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
        val w = (size.width * progress).coerceIn(0f, size.width)
        if (w > 0f) drawRoundRect(Brush.horizontalGradient(listOf(tokens.accent.copy(alpha = 0.9f), tokens.accent)), Offset(0f, y), Size(w.coerceAtLeast(h), h), CornerRadius(h / 2f))
    }
}

@Composable
private fun TimeText(ms: Long, tokens: AuraThemeTokens, size: Int = 13) {
    val s = (ms / 1000).coerceAtLeast(0)
    Text("%d:%02d".format(s / 60, s % 60), color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = size.sp, maxLines = 1, softWrap = false)
}

/** Seek row "0:06 ━━━━ 2:37" shared by the hero and the mini player. */
@Composable
fun SeekRow(playToken: Int, isPlaying: Boolean, durationMs: Long, tokens: AuraThemeTokens, textSize: Int, onSeek: (Long) -> Unit) {
    val pos = PlayClock.ms(playToken, isPlaying).coerceIn(0L, if (durationMs > 0) durationMs else Long.MAX_VALUE)
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur = durationMs.coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TimeText(drag?.let { (it * dur).toLong() } ?: pos, tokens, textSize)
        ThinSeekBar(
            drag ?: (pos.toFloat() / dur).coerceIn(0f, 1f), durationMs > 0, tokens, Modifier.weight(1f),
            onDrag = { drag = it }, onDone = { drag?.let { f -> onSeek((f * dur).toLong()) }; drag = null }
        )
        if (durationMs > 0) TimeText(durationMs, tokens, textSize) else Text("--:--", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = textSize.sp)
    }
}

@Composable
private fun RoundCtl(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Dp, tokens: AuraThemeTokens, filled: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (filled) tokens.accent else tokens.surface.copy(alpha = 0.35f))
            .border(1.dp, if (filled) tokens.accent else tokens.strong, CircleShape)
            .bounceClick(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = if (filled) tokens.accentFg else tokens.textPrimary.copy(alpha = if (enabled) 1f else 0.35f), modifier = Modifier.size(size * 0.46f)) }
}

/** Web Home hero: cover with colour ring, "NOW PLAYING", title/artist, seek row and transport, tinted by the cover palette. */
@Composable
fun HomeHero(
    tokens: AuraThemeTokens, alpha: Float, art: ImageBitmap?, title: String?, artist: String?, subtitle: String?,
    hasSource: Boolean, live: Boolean, isPlaying: Boolean, playToken: Int, durationMs: Long,
    onSeek: (Long) -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onTogglePlay: () -> Unit, onOpenLibrary: () -> Unit
) {
    val pal = rememberCoverPalette(art, tokens.accent)
    val shape = RoundedCornerShape(30.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(tokens.surface.copy(alpha = alpha))
            .background(Brush.linearGradient(listOf(pal[0].copy(alpha = if (art != null) 0.34f else 0.10f), pal[1].copy(alpha = if (art != null) 0.20f else 0.05f), Color.Transparent)))
            .border(1.dp, tokens.strong, shape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RingCover(art, 112.dp, pal, tokens)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EqBars(tokens.textPrimary, isPlaying, Modifier.size(width = 16.dp, height = 14.dp))
                    Text(if (hasSource) "NOW PLAYING" else "เริ่มต้นใช้งาน", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1)
                }
                Text(title ?: "ยังไม่ได้เล่นอะไร", color = tokens.textPrimary, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 28.sp)
                Text(
                    (artist?.takeIf { it.isNotBlank() } ?: subtitle) ?: "เลือกเพลงจากคลัง หรือฟังวิทยุออนไลน์",
                    color = tokens.textSecondary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (hasSource && !live) SeekRow(playToken, isPlaying, durationMs, tokens, 13, onSeek)
        if (hasSource && live) Text("● LIVE", color = Color(0xFFEF4444), fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            if (hasSource) {
                RoundCtl(Icons.Rounded.SkipPrevious, 62.dp, tokens, false, !live, onPrev)
                RoundCtl(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 86.dp, tokens, true, true, onTogglePlay)
                RoundCtl(Icons.Rounded.SkipNext, 62.dp, tokens, false, !live, onNext)
            } else RoundCtl(Icons.Rounded.LibraryMusic, 86.dp, tokens, true, true, onOpenLibrary)
        }
    }
}

/** Web mini player: ring cover, title with chevron, artist line, prev / play / next and a seek row. */
@Composable
fun WebMiniPlayer(
    title: String, subtitle: String, art: ImageBitmap?, isPlaying: Boolean, live: Boolean, playToken: Int, durationMs: Long,
    bassEnergy: Float, tokens: AuraThemeTokens, alpha: Float,
    onExpand: () -> Unit, onPlayPause: () -> Unit, onPrev: () -> Unit, onNext: () -> Unit, onSeek: (Long) -> Unit,
    showSkip: Boolean = !live
) {
    val pal = rememberCoverPalette(art, tokens.accent)
    val shape = RoundedCornerShape(22.dp)
    val pulse by androidx.compose.animation.core.animateFloatAsState(
        if (isPlaying && AuraLook.reactive) 1f + bassEnergy * 0.06f * AuraLook.pulse / 60f else 1f,
        androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow), label = "mp"
    )
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(tokens.elevated.copy(alpha = ((alpha + 0.06f).coerceAtMost(0.95f) * AuraLook.barOpacity / 100f)))
            .border(1.dp, tokens.strong, shape).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth().bounceClick(onClick = onExpand), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RingCover(art, 56.dp, pal, tokens, Modifier.graphicsLayerScale(pulse))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = tokens.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.Rounded.KeyboardArrowUp, null, tint = tokens.textSecondary, modifier = Modifier.size(20.dp))
                }
                Text(subtitle, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showSkip) RoundCtl(Icons.Rounded.SkipPrevious, 38.dp, tokens, false, true, onPrev)
            RoundCtl(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 54.dp, tokens, true, true, onPlayPause)
            if (showSkip) RoundCtl(Icons.Rounded.SkipNext, 38.dp, tokens, false, true, onNext)
        }
        if (!live && durationMs > 0) SeekRow(playToken, isPlaying, durationMs, tokens, 12, onSeek)
    }
}

private fun Modifier.graphicsLayerScale(s: Float): Modifier = this.then(Modifier.graphicsLayer { scaleX = s; scaleY = s })
