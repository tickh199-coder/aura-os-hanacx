package com.hanacx.aura.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/** Rotary knob: drag up/down, 270 degree sweep. */
@Composable
private fun Knob(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, sub: String,
    tokens: AuraThemeTokens, alpha: Float, modifier: Modifier, onChange: (Float) -> Unit
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val shape = RoundedCornerShape(16.dp)
    val span = range.endInclusive - range.start
    Column(modifier.clip(shape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, shape).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Canvas(Modifier.padding(vertical = 8.dp).size(64.dp).pointerInput(range) {
            var v = 0f
            detectVerticalDragGestures(onDragStart = { v = current }) { event, dy ->
                event.consume()
                v = (v - dy / 220.dp.toPx() * span).coerceIn(range.start, range.endInclusive)
                change(v)
            }
        }) {
            val frac = ((value - range.start) / span).coerceIn(0f, 1f)
            val line = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
            drawArc(tokens.hairline, 135f, 270f, false, style = line)
            drawArc(tokens.accent, 135f, 270f * frac, false, style = line)
            drawCircle(tokens.elevated, size.minDimension * 0.34f)
            drawCircle(tokens.strong, size.minDimension * 0.34f, style = Stroke(1.dp.toPx()))
            val a = Math.toRadians(135.0 + 270.0 * frac)
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(tokens.textPrimary, center + dir * (size.minDimension * 0.17f), center + dir * (size.minDimension * 0.31f), 3.dp.toPx(), StrokeCap.Round)
        }
        Text(text, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
            { m -> Knob("Room Mix", dsp.roomMixPct, 0f..100f, "${dsp.roomMixPct.toInt()} %", "Room", tokens, alpha, m) { onUpdate(dsp.copy(roomMixPct = it)) } }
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
        val columns = if (maxWidth >= 480.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { p ->
                        val sel = p.name == active
                        val shape = RoundedCornerShape(12.dp)
                        Column(Modifier.weight(1f).height(66.dp).clip(shape).background(tokens.elevated)
                            .border(1.dp, if (sel) tokens.accent else tokens.hairline, shape)
                            .clickable { onApply(p) }.padding(9.dp)) {
                            Text(p.name, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, lineHeight = 14.sp, overflow = TextOverflow.Ellipsis)
                            Text(p.badge, color = tokens.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.cat == "user") Text("ลบ", color = tokens.accent, fontSize = 10.sp, modifier = Modifier.clickable { onDelete(p.name) })
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
