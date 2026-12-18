package com.hanacx.aura.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.composed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.*
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun Collapsible(title: String, tokens: AuraThemeTokens, alpha: Float, content: @Composable () -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(shape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, shape)
            .clickable { open = !open }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(if (open) "แตะเพื่อหุบ" else "แตะเพื่อเปิด", color = tokens.textMuted, fontSize = 11.sp)
        }
        AnimatedVisibility(open) { content() }
    }
}

/**
 * Rotary knob: drag up/down (fine mode when dragging slowly), double-tap to reset, 270 degree sweep.
 * Bipolar ranges (min < 0 < max) draw the value arc outward from the centre detent; a haptic tick fires every 5 %.
 */
@Composable
private fun Knob(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, sub: String,
    tokens: AuraThemeTokens, alpha: Float, modifier: Modifier, onChange: (Float) -> Unit
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(18.dp)
    val span = range.endInclusive - range.start
    val bipolar = range.start < 0f && range.endInclusive > 0f
    val home = if (bipolar) 0f else range.start
    val frac by animateFloatAsState(((value - range.start) / span).coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMedium), label = "knob")
    var dragging by remember { mutableStateOf(false) }
    var v by remember { mutableFloatStateOf(0f) }
    var lastTick by remember { mutableIntStateOf(-1) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val light = lerp(tokens.accent, Color.White, 0.35f)
    Column(
        modifier.clip(shape)
            .background(Brush.verticalGradient(listOf(tokens.surface.copy(alpha = alpha), tokens.elevated.copy(alpha = alpha))))
            .border(1.dp, if (dragging) tokens.accent.copy(alpha = 0.7f) else tokens.hairline, shape).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Canvas(
            Modifier.padding(vertical = 8.dp).size(76.dp)
                .pointerInput(range) { detectTapGestures(onDoubleTap = { change(home); haptic.performHapticFeedback(HapticFeedbackType.LongPress) }) }
                .instantDrag(
                    onStart = { v = current; dragging = true; lastTick = ((v - range.start) / span * 20f).toInt() },
                    onEnd = { dragging = false }
                ) { _, _, dy ->
                    // slow drags are 3x finer than fast ones
                    val gain = if (kotlin.math.abs(dy) < 2f) 0.35f else 1f
                    v = (v - dy * gain / 200f / density * span).coerceIn(range.start, range.endInclusive)
                    val tick = ((v - range.start) / span * 20f).toInt()
                    if (tick != lastTick) { lastTick = tick; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    change(v)
                }
        ) {
            val r = size.minDimension / 2f
            val track = r * 0.80f
            val sw = 4.5.dp.toPx()
            val arcTL = Offset(center.x - track, center.y - track)
            val arcSize = Size(track * 2f, track * 2f)
            // tick ring
            for (k in 0..20) {
                val a = Math.toRadians(135.0 + 270.0 * k / 20.0)
                val d = Offset(cos(a).toFloat(), sin(a).toFloat())
                val major = k % 5 == 0
                drawLine(if (major) tokens.textMuted else tokens.hairline, center + d * (r * 0.93f), center + d * (r * if (major) 0.84f else 0.88f), if (major) 1.6.dp.toPx() else 1.dp.toPx(), StrokeCap.Round)
            }
            // glow while dragging
            if (dragging) drawCircle(Brush.radialGradient(listOf(tokens.accent.copy(alpha = 0.28f), Color.Transparent), center, r), r)
            // track + value arc
            drawArc(tokens.hairline, 135f, 270f, false, arcTL, arcSize, style = Stroke(sw, cap = StrokeCap.Round))
            val homeFrac = ((home - range.start) / span).coerceIn(0f, 1f)
            val a0 = minOf(homeFrac, frac); val a1 = maxOf(homeFrac, frac)
            if (a1 - a0 > 0.002f) {
                drawArc(
                    Brush.sweepGradient(listOf(tokens.accent, light, tokens.accent), center), 135f + 270f * a0, 270f * (a1 - a0), false, arcTL, arcSize,
                    style = Stroke(sw, cap = StrokeCap.Round)
                )
            }
            if (bipolar) {
                val a = Math.toRadians(135.0 + 270.0 * homeFrac)
                val d = Offset(cos(a).toFloat(), sin(a).toFloat())
                drawLine(tokens.textSecondary, center + d * (track + sw), center + d * (track - sw), 1.5.dp.toPx(), StrokeCap.Round)
            }
            // cap
            val cap = r * 0.56f
            drawCircle(Color.Black.copy(alpha = 0.35f), cap + 2.dp.toPx(), center + Offset(0f, 2.dp.toPx()))
            drawCircle(Brush.radialGradient(listOf(lerp(tokens.elevated, Color.White, 0.10f), tokens.elevated, tokens.canvasBg), center - Offset(cap * 0.3f, cap * 0.35f), cap * 1.6f), cap, center)
            drawCircle(tokens.strong, cap, center, style = Stroke(1.dp.toPx()))
            val a = Math.toRadians(135.0 + 270.0 * frac)
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(tokens.accent, center + dir * (cap * 0.42f), center + dir * (cap * 0.88f), 3.2.dp.toPx(), StrokeCap.Round)
        }
        Text(text, color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(sub, color = tokens.textMuted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
fun QuickKnobs(dsp: DspConfig, tokens: AuraThemeTokens, alpha: Float, onUpdate: (DspConfig) -> Unit) {
    BoxWithConstraints {
        val columns = if (maxWidth >= 480.dp) 4 else 2
        val knobs: List<@Composable (Modifier) -> Unit> = listOf(
            { m -> Knob("Bass", dsp.bassDb, -12f..12f, "%+.1f dB".format(dsp.bassDb), "${dsp.bassFreq.toInt()} Hz", tokens, alpha, m) { onUpdate(dsp.copy(bassDb = it)) } },
            { m -> Knob("Vocal Clarity", dsp.clarityDb, -6f..12f, "%+.1f dB".format(dsp.clarityDb), "3.2 kHz", tokens, alpha, m) { onUpdate(dsp.copy(clarityDb = it)) } },
            { m -> Knob("Stereo Width", dsp.widthPct, 0f..200f, "${dsp.widthPct.toInt()} %", "M/S", tokens, alpha, m) { onUpdate(dsp.copy(widthPct = it)) } },
            { m -> Knob("Room Mix", dsp.roomMixPct, 0f..100f, "${dsp.roomMixPct.toInt()} %", "Room", tokens, alpha, m) { onUpdate(dsp.copy(roomMixPct = it)) } },
            { m -> Knob("Mid", dsp.midDb, -12f..12f, "%+.1f dB".format(dsp.midDb), "Body", tokens, alpha, m) { onUpdate(dsp.copy(midDb = it)) } },
            { m -> Knob("Treble", dsp.trebleDb, -12f..12f, "%+.1f dB".format(dsp.trebleDb), "Shelf", tokens, alpha, m) { onUpdate(dsp.copy(trebleDb = it)) } },
            { m -> Knob("Mud Cut", dsp.mudCutDb, 0f..12f, "-%.1f dB".format(dsp.mudCutDb), "Low-mid", tokens, alpha, m) { onUpdate(dsp.copy(mudCutDb = it)) } },
            { m -> Knob("Warmth", dsp.exciterWarmthPct, 0f..100f, "${dsp.exciterWarmthPct.toInt()} %", "Tube", tokens, alpha, m) { onUpdate(dsp.copy(exciterWarmthPct = it)) } },
            { m -> Knob("Air", dsp.airPct, 0f..100f, "${dsp.airPct.toInt()} %", "Sparkle", tokens, alpha, m) { onUpdate(dsp.copy(airPct = it)) } },
            { m -> Knob("Ceiling", dsp.limiterCeilDb, -6f..0f, "%.1f dB".format(dsp.limiterCeilDb), "Limiter", tokens, alpha, m) { onUpdate(dsp.copy(limiterCeilDb = it)) } }
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            knobs.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { it(Modifier.weight(1f)) } }
            }
        }
    }
}

@Composable
fun PresetGrid(
    presets: List<AuraPreset>, active: String, tokens: AuraThemeTokens,
    onApply: (AuraPreset) -> Unit, onDelete: (String) -> Unit
) {
    BoxWithConstraints {
        val columns = if (maxWidth >= 600.dp) 3 else 2
        Column(
            Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            presets.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { p ->
                        val sel = p.name == active
                        val shape = RoundedCornerShape(14.dp)
                        Column(
                            Modifier.weight(1f).heightIn(min = 70.dp).clip(shape)
                                .background(if (sel) tokens.accent.copy(alpha = 0.14f) else tokens.elevated.copy(alpha = 0.55f))
                                .border(if (sel) 1.5.dp else 1.dp, if (sel) tokens.accent else tokens.hairline, shape)
                                .clickable { onApply(p) }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(p.name, color = tokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, lineHeight = 18.sp, overflow = TextOverflow.Ellipsis)
                            Text(p.badge.uppercase(), color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.cat == "user") Text("ลบ", color = tokens.accent, fontSize = 11.sp, modifier = Modifier.clickable { onDelete(p.name) })
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * App-wide switch. Shadows material3 Switch inside this package (same trick as Text) so every toggle gets the
 * web-style pill: accent track with glow, big white thumb that stretches while pressed, and a haptic tick.
 */
@Composable
fun Switch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val haptic = LocalHapticFeedback.current
    val accent = androidx.compose.material3.MaterialTheme.colorScheme.primary
    val off = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val track by androidx.compose.animation.animateColorAsState(if (checked) accent else off, label = "swTrack")
    val x by androidx.compose.animation.core.animateDpAsState(if (checked) 24.dp else 2.dp, spring(stiffness = Spring.StiffnessMedium), label = "swX")
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val thumbW by androidx.compose.animation.core.animateDpAsState(if (pressed) 30.dp else 24.dp, label = "swW")
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f)
            .width(52.dp).height(28.dp).clip(RoundedCornerShape(99.dp)).background(track)
            .border(1.dp, if (checked) accent.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(99.dp))
            .clickable(interactionSource = interaction, indication = null, enabled = enabled && onCheckedChange != null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onCheckedChange?.invoke(!checked)
            }
    ) {
        Box(
            Modifier.offset(x - (if (checked) (thumbW - 24.dp) else 0.dp), 2.dp).width(thumbW).height(24.dp)
                .shadow(3.dp, RoundedCornerShape(99.dp)).clip(RoundedCornerShape(99.dp)).background(Color.White)
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
/** App-wide slider (shadows material3 Slider in this package): slim glowing accent track, ringed thumb that grows while dragged. */
@Composable
fun Slider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: androidx.compose.material3.SliderColors? = null
) {
    val accent = androidx.compose.material3.MaterialTheme.colorScheme.primary
    val rail = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val grow by androidx.compose.animation.core.animateDpAsState(if (dragging || pressed) 24.dp else 18.dp, label = "thumb")
    androidx.compose.material3.Slider(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled,
        valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished, interactionSource = interaction,
        thumb = {
            Box(
                Modifier.size(grow).shadow(6.dp, CircleShape, ambientColor = accent, spotColor = accent)
                    .clip(CircleShape).background(Color.White).border(3.dp, accent, CircleShape)
            )
        },
        track = { st ->
            val span = (st.valueRange.endInclusive - st.valueRange.start).coerceAtLeast(1e-6f)
            val f = ((st.value - st.valueRange.start) / span).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(rail)) {
                Box(
                    Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.55f), accent)))
                )
            }
        }
    )
}

/**
 * Drag that wins immediately: the knob consumes the finger on touch-down, so the page's vertical scroll can never steal
 * the gesture (the usual reason knobs "feel hard to turn" inside a scrolling screen). No touch-slop wait either.
 */
fun Modifier.instantDrag(
    onStart: (Offset) -> Unit = {},
    onEnd: () -> Unit = {},
    onDrag: (position: Offset, dx: Float, dy: Float) -> Unit
): Modifier = composed {
    val start by rememberUpdatedState(onStart)
    val end by rememberUpdatedState(onEnd)
    val drag by rememberUpdatedState(onDrag)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            start(down.position)
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) { c.consume(); break }
                val d = c.positionChange()
                if (d != Offset.Zero) { drag(c.position, d.x, d.y); c.consume() }
            }
            end()
        }
    }
}
