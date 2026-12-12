package com.hanacx.aura.ui.theme

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.hanacx.aura.model.*
import kotlin.math.*

private const val AURORA_2_AGSL = """
uniform float2 uRes;
uniform float uTime;
uniform float uBass;
uniform float uMid;
uniform float uHigh;
uniform float uBright;
uniform float3 uC0;
uniform float3 uC1;
uniform float3 uC2;

float hash(float2 p) {
    return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / uRes;
    float shimmer = 1.0 + uHigh * 0.85;
    float lift = 1.0 + uMid * 0.55;
    float boost = 0.65 + uBass * 0.85;

    float y1 = 0.22 + 0.06 * sin(uv.x * 4.6 + uTime * 0.42) + 0.03 * sin(uv.x * 9.7 - uTime * 0.66 * shimmer);
    float y2 = 0.55 + 0.055 * sin(uv.x * 3.7 + uTime * 0.33 + 2.1) + 0.035 * cos(uv.x * 8.1 - uTime * 0.52);

    float r1 = smoothstep(0.28 * lift, 0.0, abs(uv.y - y1));
    float r2 = smoothstep(0.32 * lift, 0.0, abs(uv.y - y2));

    float3 col = uC0 * (r1 * 0.65) + mix(uC1, uC2, uv.x) * (r2 * 0.55);
    float grain = (hash(fragCoord + fract(uTime) * 100.0) - 0.5) * 0.04;
    float alpha = clamp((r1 + r2) * 0.5 * boost * uBright + grain, 0.0, 0.9);
    return half4(col * boost * uBright, alpha);
}
"""

@Composable
fun AuroraGpuBackdrop(palette: AuroraPalette, brightness: Float, bass: Float, mid: Float, high: Float) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || brightness <= 0.01f) return
    val shader = remember { RuntimeShader(AURORA_2_AGSL) }
    val inf = rememberInfiniteTransition(label = "au")
    val t by inf.animateFloat(0f, 628.3f, infiniteRepeatable(tween(120_000, easing = LinearEasing)), label = "t")

    val c0 by animateColorAsState(palette.c0, tween(450, easing = FastOutSlowInEasing), label = "c0")
    val c1 by animateColorAsState(palette.c1, tween(450, easing = FastOutSlowInEasing), label = "c1")
    val c2 by animateColorAsState(palette.c2, tween(450, easing = FastOutSlowInEasing), label = "c2")
    val sBass by animateFloatAsState(bass.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMediumLow), label = "sb")
    val sMid by animateFloatAsState(mid.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMediumLow), label = "sm")
    val sHigh by animateFloatAsState(high.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMediumLow), label = "sh")

    Canvas(Modifier.fillMaxSize()) {
        shader.setFloatUniform("uRes", size.width, size.height)
        shader.setFloatUniform("uTime", t)
        shader.setFloatUniform("uBass", sBass)
        shader.setFloatUniform("uMid", sMid)
        shader.setFloatUniform("uHigh", sHigh)
        shader.setFloatUniform("uBright", brightness.coerceIn(0f, 1f))
        shader.setFloatUniform("uC0", c0.red, c0.green, c0.blue)
        shader.setFloatUniform("uC1", c1.red, c1.green, c1.blue)
        shader.setFloatUniform("uC2", c2.red, c2.green, c2.blue)
        drawRect(ShaderBrush(shader))
    }
}

@Composable
fun InteractivePeqCanvas(
    bands: List<PeqBand>,
    curveDb32: FloatArray,
    spectrum16: FloatArray,
    selectedIdx: Int,
    locked: Boolean,
    tokens: AuraThemeTokens,
    onSelect: (Int) -> Unit,
    onDragBand: (Int, Float, Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val logMin = ln(20f)
    val logMax = ln(20000f)
    val textPaint = remember(tokens.textMuted) {
        Paint().apply {
            isAntiAlias = true
            color = tokens.textMuted.toArgb()
            textSize = 24f
            typeface = android.graphics.Typeface.MONOSPACE
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(205.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.canvasBg)
            .border(1.dp, if (locked) Color(0x99F59E0B) else tokens.strong, RoundedCornerShape(14.dp))
            .pointerInput(locked, bands.size) {
                if (locked) return@pointerInput
                var active = -1
                detectDragGestures(
                    onDragStart = { offset ->
                        var best = -1
                        var bestDist = 96f
                        bands.forEachIndexed { idx, b ->
                            val nx = ((ln(b.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
                            val ny = size.height * 0.5f - (b.gainDb.coerceIn(-16f, 16f) / 16f) * (size.height * 0.38f)
                            val d = hypot(offset.x - nx, offset.y - ny)
                            if (d < bestDist) { bestDist = d; best = idx }
                        }
                        if (best >= 0) {
                            active = best
                            onSelect(best)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onDrag = { change, _ ->
                        if (active >= 0) {
                            change.consume()
                            val xNorm = (change.position.x / size.width).coerceIn(0f, 1f)
                            val newFc = exp(logMin + xNorm * (logMax - logMin))
                            val newGain = (((size.height * 0.5f - change.position.y) / (size.height * 0.38f)) * 16f).coerceIn(-15f, 15f)
                            onDragBand(active, newFc, (newGain * 10f).roundToInt() / 10f)
                        }
                    },
                    onDragEnd = { active = -1 }
                )
            }
    ) {
        val barW = (size.width / 16f) * 0.62f
        for (i in 0 until min(16, spectrum16.size)) {
            val mag = spectrum16[i].coerceIn(0f, 1f)
            if (mag > 0.02f) {
                val barH = mag * size.height * 0.72f
                val bx = (i + 0.5f) * (size.width / 16f) - barW * 0.5f
                drawRoundRect(
                    color = tokens.accent.copy(alpha = 0.14f + mag * 0.22f),
                    topLeft = Offset(bx, size.height - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }

        listOf(0.25f, 0.5f, 0.75f).forEach { ry ->
            drawLine(tokens.hairline, Offset(0f, size.height * ry), Offset(size.width, size.height * ry), 1.dp.toPx())
        }
        listOf(50f to "50", 125f to "125", 500f to "500", 1000f to "1k", 4000f to "4k", 12000f to "12k").forEach { (gf, lbl) ->
            val gx = ((ln(gf) - logMin) / (logMax - logMin)) * size.width
            drawLine(tokens.hairline, Offset(gx, 0f), Offset(gx, size.height), 1.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(lbl, gx + 4f, size.height - 10f, textPaint)
        }

        val path = Path()
        val fillPath = Path()
        val midY = size.height * 0.5f
        for (i in curveDb32.indices) {
            val x = (i / 31f) * size.width
            val y = midY - (curveDb32[i].coerceIn(-16f, 16f) / 16f) * (size.height * 0.38f)
            if (i == 0) { path.moveTo(x, y); fillPath.moveTo(x, midY); fillPath.lineTo(x, y) }
            else { path.lineTo(x, y); fillPath.lineTo(x, y) }
        }
        fillPath.lineTo(size.width, midY)
        fillPath.close()
        drawPath(fillPath, Brush.verticalGradient(listOf(tokens.accent.copy(alpha = 0.26f), Color.Transparent)))
        drawPath(path, tokens.accent, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))

        bands.forEachIndexed { i, b ->
            val nx = ((ln(b.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
            val ny = midY - (b.gainDb.coerceIn(-16f, 16f) / 16f) * (size.height * 0.38f)
            val isSel = i == selectedIdx
            drawCircle(if (b.enabled) tokens.accent else tokens.textMuted, radius = if (isSel) 8.dp.toPx() else 5.5.dp.toPx(), center = Offset(nx, ny))
            drawCircle(if (isSel) Color.White else Color.Black.copy(alpha = 0.7f), radius = if (isSel) 8.dp.toPx() else 5.5.dp.toPx(), center = Offset(nx, ny), style = Stroke(1.8.dp.toPx()))
        }
    }
}

@Composable
fun DualNeedleVuMeter(lDb: Float, rDb: Float, corr: Float, tokens: AuraThemeTokens) {
    val animL by animateFloatAsState(((lDb + 40f) / 43f).coerceIn(0f, 1f), spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "vuL")
    val animR by animateFloatAsState(((rDb + 40f) / 43f).coerceIn(0f, 1f), spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "vuR")
    val animCorr by animateFloatAsState(corr.coerceIn(-1f, 1f), spring(stiffness = Spring.StiffnessMediumLow), label = "corr")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.canvasBg)
            .border(1.dp, tokens.hairline, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("CH L ${if (lDb > -59f) "%.1f dB".format(lDb) else "−∞"}", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("PHASE ${"%+.2f".format(corr)}", color = if (corr < 0f) Color(0xFFE5484D) else tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("CH R ${if (rDb > -59f) "%.1f dB".format(rDb) else "−∞"}", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(98.dp)) {
            val halfW = size.width / 2f
            val r = min(halfW * 0.44f, size.height * 0.68f)
            val cy = size.height * 0.80f
            val sweep = 46f

            listOf(animL, animR).forEachIndexed { idx, norm ->
                val cx = halfW * idx + halfW / 2f
                val dir = if (idx == 0) -1f else 1f
                for (k in 0..12) {
                    val deg = dir * (-sweep + 2f * sweep * k / 12f) - 90f
                    val rad = Math.toRadians(deg.toDouble())
                    val p1 = Offset(cx + cos(rad).toFloat() * r * 0.8f, cy + sin(rad).toFloat() * r * 0.8f)
                    val p2 = Offset(cx + cos(rad).toFloat() * r, cy + sin(rad).toFloat() * r)
                    drawLine(if (k >= 10) Color(0xFFE5484D) else Color.Gray.copy(alpha = 0.65f), p1, p2, strokeWidth = if (k % 4 == 0) 2.2.dp.toPx() else 1.2.dp.toPx())
                }
                val nDeg = dir * (-sweep + 2f * sweep * norm) - 90f
                val nRad = Math.toRadians(nDeg.toDouble())
                val tip = Offset(cx + cos(nRad).toFloat() * r * 0.94f, cy + sin(nRad).toFloat() * r * 0.94f)
                drawLine(tokens.accent, Offset(cx, cy), tip, strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(tokens.accent, radius = 3.8.dp.toPx(), center = Offset(cx, cy))
            }
            val barW = size.width - 16.dp.toPx()
            val barY = size.height - 6.dp.toPx()
            drawLine(tokens.hairline, Offset(8.dp.toPx(), barY), Offset(8.dp.toPx() + barW, barY), 3.dp.toPx())
            val dotX = 8.dp.toPx() + ((animCorr + 1f) * 0.5f) * barW
            drawCircle(if (corr < 0f) Color(0xFFE5484D) else tokens.accent, radius = 4.dp.toPx(), center = Offset(dotX, barY))
        }
    }
}

@Composable
fun AuraRotaryKnob(
    label: String, value: Float, min: Float, max: Float, def: Float, unit: String,
    sub: String, tokens: AuraThemeTokens, onChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var dragVal by remember { mutableStateOf(value) }
    val normTarget = ((value - min) / (max - min)).coerceIn(0f, 1f)
    val norm by animateFloatAsState(normTarget, spring(stiffness = Spring.StiffnessMedium), label = "knob")
    val zeroNorm = if (min < 0f && max > 0f) -min / (max - min) else 0f

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.surface.copy(alpha = 0.88f))
            .border(1.dp, tokens.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .size(72.dp)
                .pointerInput(def) {
                    detectTapGestures(onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onChange(def)
                    })
                }
                .pointerInput(min, max) {
                    detectDragGestures(
                        onDragStart = { dragVal = value },
                        onDrag = { change, drag ->
                            change.consume()
                            val prev = dragVal
                            dragVal = (dragVal - (drag.y / 240f) * (max - min)).coerceIn(min, max)
                            if ((prev - def) * (dragVal - def) <= 0f && prev != dragVal) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            onChange((dragVal * 10f).roundToInt() / 10f)
                        }
                    )
                }
        ) {
            val start = 135f; val sweep = 270f
            drawArc(tokens.hairline, start, sweep, false, style = Stroke(3.6.dp.toPx(), cap = StrokeCap.Round))
            val a0 = start + zeroNorm * sweep
            val a1 = start + norm * sweep
            drawArc(tokens.accent, min(a0, a1), abs(a1 - a0), false, style = Stroke(3.6.dp.toPx(), cap = StrokeCap.Round))
            val r = size.minDimension * 0.31f
            drawCircle(tokens.canvasBg, radius = r)
            drawCircle(tokens.strong, radius = r, style = Stroke(1.dp.toPx()))
            val rad = Math.toRadians(a1.toDouble())
            drawLine(
                tokens.accent,
                center + Offset(cos(rad).toFloat() * r * 0.42f, sin(rad).toFloat() * r * 0.42f),
                center + Offset(cos(rad).toFloat() * r * 0.86f, sin(rad).toFloat() * r * 0.86f),
                strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round
            )
        }
        Text(
            "${if (value > 0f && min < 0f) "+" else ""}$value$unit",
            color = if (abs(value - def) > 0.05f) tokens.accent else tokens.textPrimary,
            fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold
        )
        Text(sub, color = tokens.textMuted, fontSize = 11.sp)
    }
}

@Composable
fun LiveSignalMeterBar(levelDb: Float, tokens: AuraThemeTokens, label: String = "INPUT LEVEL") {
    val norm by animateFloatAsState(((levelDb + 60f) / 60f).coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMedium), label = "sig")
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(if (levelDb > -59f) "%.1f dBFS".format(levelDb) else "SILENT", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(tokens.canvasBg)
                .border(0.5.dp, tokens.hairline, RoundedCornerShape(4.dp))
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(norm)
                    .background(if (norm > 0.9f) Color(0xFFE5484D) else tokens.accent)
            )
        }
    }
}
