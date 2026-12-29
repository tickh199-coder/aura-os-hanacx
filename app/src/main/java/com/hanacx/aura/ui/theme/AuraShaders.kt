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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.hanacx.aura.ui.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import com.hanacx.aura.ui.instantDrag
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.hanacx.aura.model.*
import com.hanacx.aura.ui.PeqLook
import com.hanacx.aura.ui.PeqScene
import com.hanacx.aura.ui.PeqSkins
import com.hanacx.aura.ui.createPeqShader
import com.hanacx.aura.ui.drawSkinBackdrop
import com.hanacx.aura.ui.drawSkinCurve
import com.hanacx.aura.ui.rememberPeqSceneClock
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
fun AuroraGpuBackdrop(palette: AuroraPalette, brightness: Float, bass: Float, mid: Float, high: Float, colors: List<Color>? = null) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || brightness <= 0.01f) return
    val shader = remember { RuntimeShader(AURORA_2_AGSL) }
    // Time is integrated frame by frame so the flow speed can change live without the pattern jumping.
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { n ->
                if (last != 0L) t = (t + (n - last) / 1e9f * 5.236f * com.hanacx.aura.ui.AuraLook.auroraSpeed / 100f) % 628.3f
                last = n
            }
        }
    }

    val c0 by animateColorAsState(colors?.getOrNull(0) ?: palette.c0, tween(450, easing = FastOutSlowInEasing), label = "c0")
    val c1 by animateColorAsState(colors?.getOrNull(1) ?: palette.c1, tween(450, easing = FastOutSlowInEasing), label = "c1")
    val c2 by animateColorAsState(colors?.getOrNull(2) ?: palette.c2, tween(450, easing = FastOutSlowInEasing), label = "c2")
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
fun DotMatrixGridBackdrop(tokens: AuraThemeTokens, enabled: Boolean = true) {
    if (!enabled) return
    val dotColor = tokens.textPrimary.copy(alpha = if (tokens.isLight) 0.07f else 0.06f)
    Canvas(Modifier.fillMaxSize()) {
        val step = 18.dp.toPx()
        val r = 0.9.dp.toPx()
        var y = step * 0.5f
        while (y < size.height) {
            var x = step * 0.5f
            while (x < size.width) {
                drawCircle(dotColor, radius = r, center = Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

@Composable
fun AuraGlassCard(
    tokens: AuraThemeTokens,
    alpha: Float,
    modifier: Modifier = Modifier,
    activeGlow: Boolean = false,
    paddingValues: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val borderColor = if (activeGlow) tokens.accent.copy(alpha = (0.42f * com.hanacx.aura.ui.AuraLook.edgeGlow / 100f).coerceAtMost(1f)) else tokens.textPrimary.copy(alpha = 0.11f)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.surface.copy(alpha = alpha))
            .background(
                Brush.verticalGradient(
                    listOf(
                        tokens.textPrimary.copy(alpha = (if (tokens.isLight) 0.05f else 0.045f) * com.hanacx.aura.ui.AuraLook.gloss / 100f),
                        Color.Transparent
                    )
                )
            )
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = (0.10f * com.hanacx.aura.ui.AuraLook.depth / 100f).coerceAtMost(0.16f)))))
            .border(1.dp, borderColor, shape)
    ) {
        // Signature R130/R131 top-edge luminous highlight line
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.2.dp)
                .padding(horizontal = 20.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            tokens.accent.copy(alpha = ((if (activeGlow) 0.72f else 0.36f) * com.hanacx.aura.ui.AuraLook.edgeGlow / 100f).coerceAtMost(1f)),
                            Color.Transparent
                        )
                    )
                )
        )
        Column(
            Modifier.fillMaxWidth().padding(paddingValues),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun AuraSectionTitle(title: String, subtitle: String?, tokens: AuraThemeTokens) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(tokens.accent, tokens.accent.copy(alpha = 0.25f))
                        )
                    )
            )
            Text(title, color = tokens.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
        }
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = tokens.textSecondary, fontSize = 11.sp, modifier = Modifier.padding(start = 11.dp))
        }
    }
}

private val peqPalette = listOf(0xFF60A5FA, 0xFF34D399, 0xFFFBBF24, 0xFFF87171, 0xFFA78BFA, 0xFF22D3EE, 0xFFF472B6, 0xFFA3E635).map { Color(it) }
internal fun peqBandColor(i: Int): Color = peqPalette[((i % peqPalette.size) + peqPalette.size) % peqPalette.size]

@Composable
fun InteractivePeqCanvas(
    bands: List<PeqBand>,
    curveDb32: FloatArray,
    spectrum64: FloatArray,
    selectedIdx: Int,
    locked: Boolean,
    tokens: AuraThemeTokens,
    onSelect: (Int) -> Unit,
    onDragBand: (Int, Float, Float) -> Unit,
    dynBands: List<DynEqBand> = emptyList(),
    dynGainsDb: FloatArray = FloatArray(0),
    phaseDeg: FloatArray? = null,
    resonances: List<Pair<Float, Float>> = emptyList(),   // (frequency Hz, prominence dB)
    distill: Boolean = false,       // spectrum is contained by the set curve; anything beyond it is drawn as red spikes
    showReal: Boolean = false,      // measured post-pre response vs the set curve
    preAmpDb: Float = 0f,
    distillTolDb: Float = 2f,
    realSpeed: Float = 0.5f
) {
    val skin = PeqSkins.byId(PeqLook.skin)
    @Suppress("NAME_SHADOWING")
    val tokens = if (skin == null) tokens else tokens.copy(
        accent = skin.colA1, canvasBg = skin.colBg, isLight = skin.light,
        textMuted = if (skin.light) Color(0xFF475569) else tokens.textMuted
    )
    val scene = remember { PeqScene() }
    val skinScratch = remember { Path() }
    val skinShader = remember { createPeqShader() }
    val skinTick = rememberPeqSceneClock(scene, skin != null, skin)
    val haptic = LocalHapticFeedback.current
    val logMin = ln(20f)
    val logMax = ln(20000f)
    val peakHold = remember { FloatArray(64) }
    val realSm = remember { FloatArray(32) }
    val devSm = remember { FloatArray(32) }
    val wallAnim = rememberInfiniteTransition(label = "wall")
    val sweep by wallAnim.animateFloat(0f, 1f, infiniteRepeatable(tween(3800, easing = LinearEasing)), label = "sweep")
    val bandCurves = remember(bands) { bands.map { if (it.enabled) PeqMath.bandResponse(it, 96) else null } }
    val peakAbs = curveDb32.maxOfOrNull { abs(it) } ?: 0f
    // The pointerInput block below is keyed on (locked, bands.size) only, so it would keep hit-testing against the
    // band positions of its first composition while dragging. Always read the latest values through these.
    val bandsNow by rememberUpdatedState(bands)
    val onSelectNow by rememberUpdatedState(onSelect)
    val onDragBandNow by rememberUpdatedState(onDragBand)

    val textPaint = remember(tokens.textMuted) {
        Paint().apply {
            isAntiAlias = true
            color = tokens.textMuted.toArgb()
            textSize = 23f
            typeface = android.graphics.Typeface.MONOSPACE
        }
    }

    // The readout bubble only lives while the finger is on a node (or a band was just changed); then it fades by itself.
    var touching by remember { mutableStateOf(false) }
    val tipAlpha = remember { androidx.compose.animation.core.Animatable(0f) }
    val tipBand = bands.getOrNull(selectedIdx)
    var tipFirst by remember { mutableStateOf(true) }
    LaunchedEffect(selectedIdx, tipBand?.fc, tipBand?.gainDb, touching) {
        if (tipFirst) { tipFirst = false; return@LaunchedEffect }
        tipAlpha.snapTo(1f)
        if (!touching) {
            kotlinx.coroutines.delay(1500)
            tipAlpha.animateTo(0f, androidx.compose.animation.core.tween(450))
        }
    }
    val bubblePaint = remember {
        Paint().apply { isAntiAlias = true; color = android.graphics.Color.WHITE; textSize = 24f; typeface = android.graphics.Typeface.MONOSPACE }
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (skin != null) 340.dp else 240.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.canvasBg)
            .drawWithContent {
                drawContent()
                if (skin != null) return@drawWithContent
                // The "limiter wall": a glowing frame the curve can never leave. It heats from amber to red as the
                // curve approaches +-12 dB, and two light comets race around it like track lights.
                val inset = 1.2.dp.toPx()
                val hot = (peakAbs / 12f).coerceIn(0f, 1f)
                val wallC = androidx.compose.ui.graphics.lerp(Color(0xFFF59E0B), Color(0xFFE5484D), hot * hot)
                val rr = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx())
                val tl = Offset(inset, inset)
                val sz = Size(size.width - inset * 2, size.height - inset * 2)
                drawRoundRect(wallC.copy(alpha = 0.10f + 0.20f * hot), tl, sz, rr, style = Stroke(7.dp.toPx()))
                drawRoundRect(
                    wallC.copy(alpha = if (locked) 0.90f else 0.62f), tl, sz, rr,
                    style = Stroke(1.4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 6f)))
                )
                val rw = sz.width; val rh = sz.height; val per = 2f * (rw + rh)
                fun onWall(d: Float): Offset {
                    val t = ((d % per) + per) % per
                    return when {
                        t < rw -> Offset(inset + t, inset)
                        t < rw + rh -> Offset(inset + rw, inset + (t - rw))
                        t < 2f * rw + rh -> Offset(inset + rw - (t - rw - rh), inset + rh)
                        else -> Offset(inset, inset + rh - (t - 2f * rw - rh))
                    }
                }
                for (k in 0..1) {
                    val head = (sweep + k * 0.5f) * per
                    for (n in 0 until 20) {
                        val a = 1f - n / 20f
                        drawCircle(
                            androidx.compose.ui.graphics.lerp(wallC, Color.White, a * 0.7f).copy(alpha = a * 0.9f),
                            3.4.dp.toPx() * (0.25f + 0.75f * a), onWall(head - n * per * 0.007f)
                        )
                    }
                }
            }
            .pointerInput(locked) {
                if (locked) return@pointerInput
                var active = -1
                detectDragGestures(
                    onDragStart = { offset ->
                        var best = -1
                        var bestDist = 96f
                        bandsNow.forEachIndexed { idx, b ->
                            val nx = ((ln(b.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
                            val ny = size.height * 0.5f - (softDb(b.gainDb) / 16f) * (size.height * 0.38f)
                            val d = hypot(offset.x - nx, offset.y - ny)
                            if (d < bestDist) { bestDist = d; best = idx }
                        }
                        if (best >= 0) {
                            active = best
                            touching = true
                            onSelectNow(best)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onDrag = { change, _ ->
                        if (active >= 0) {
                            change.consume()
                            val xNorm = (change.position.x / size.width).coerceIn(0f, 1f)
                            val newFc = exp(logMin + xNorm * (logMax - logMin))
                            val newGain = unSoftDb(((size.height * 0.5f - change.position.y) / (size.height * 0.38f)) * 16f).coerceIn(-15f, 15f)
                            onDragBandNow(active, newFc.roundToInt().toFloat(), (newGain * 10f).roundToInt() / 10f)
                        }
                    },
                    onDragEnd = { active = -1; touching = false },
                    onDragCancel = { active = -1; touching = false }
                )
            }
    ) {
        if (skin != null) {
            skinTick.longValue   // redraw every scene frame
            var bsum = 0f
            for (i in 0 until min(8, spectrum64.size)) bsum += spectrum64[i]
            scene.sub += ((bsum / 8f - 0.3f).coerceIn(0f, 1f) - scene.sub) * 0.15f
            scene.w = size.width; scene.h = size.height
            drawSkinBackdrop(scene, skin, skinShader, PeqLook.oled, PeqSkins.effAtmos(skin), PeqLook.tension, PeqLook.gpuWater)
        }
        // Subtle radial ambient glow inside the analyzer glass well
        drawRect(
            Brush.radialGradient(
                listOf(tokens.accent.copy(alpha = 0.08f), Color.Transparent),
                center = Offset(size.width * 0.5f, 0f),
                radius = size.width * 0.75f
            )
        )

        // Spectrum as a smooth filled area (Catmull-Rom through the 64 log-spaced bands) + decaying peak-hold trace.
        val count = min(64, spectrum64.size)
        if (count >= 2) {
            val sx = FloatArray(count) { (it + 0.5f) / count * size.width }
            val preSp = LiveSpectrum.pre
            val preOk = distill && preSp.size >= 32 && spectrum64.size >= 64 && preSp.average() > 0.05
            val spikes = BooleanArray(count); val rawY = FloatArray(count)
            val sy = FloatArray(count) { i ->
                val mag = spectrum64[i].coerceIn(0f, 1f)
                peakHold[i] = max(mag, peakHold[i] * 0.965f)
                var shown = mag
                rawY[i] = size.height - mag * size.height * 0.80f
                if (preOk) {
                    // ceiling = what the input spectrum plus the curve we set predicts (+2 dB of tolerance)
                    val fc = 25f * (18000f / 25f).pow(i / 63f)
                    val cx = ((ln(fc) - logMin) / (logMax - logMin)).coerceIn(0f, 1f) * (curveDb32.size - 1)
                    val c0 = cx.toInt().coerceIn(0, curveDb32.size - 1); val c1 = min(c0 + 1, curveDb32.size - 1)
                    val exp = curveDb32[c0] + (curveDb32[c1] - curveDb32[c0]) * (cx - c0) + preAmpDb
                    val pf = ((i - 1) / 2f).coerceIn(0f, 31f); val p0 = pf.toInt(); val p1 = min(p0 + 1, 31)
                    val pre = preSp[p0] + (preSp[p1] - preSp[p0]) * (pf - p0)
                    if (pre > 0.03f) {
                        val ceiling = (pre + (exp + distillTolDb) / 78f).coerceIn(0f, 1f)
                        if (mag > ceiling) { shown = ceiling; spikes[i] = true }
                    }
                }
                size.height - shown * size.height * 0.80f
            }
            val area = Path(); val top = Path()
            area.moveTo(0f, size.height); area.lineTo(sx[0], sy[0]); top.moveTo(sx[0], sy[0])
            for (i in 0 until count - 1) {
                val p0 = max(i - 1, 0); val p3 = min(i + 2, count - 1)
                val c1x = sx[i] + (sx[i + 1] - sx[p0]) / 6f; val c1y = (sy[i] + (sy[i + 1] - sy[p0]) / 6f).coerceIn(0f, size.height)
                val c2x = sx[i + 1] - (sx[p3] - sx[i]) / 6f; val c2y = (sy[i + 1] - (sy[p3] - sy[i]) / 6f).coerceIn(0f, size.height)
                area.cubicTo(c1x, c1y, c2x, c2y, sx[i + 1], sy[i + 1]); top.cubicTo(c1x, c1y, c2x, c2y, sx[i + 1], sy[i + 1])
            }
            area.lineTo(size.width, size.height); area.close()
            if (skin == null) {
                drawPath(area, Brush.verticalGradient(listOf(tokens.accent.copy(alpha = 0.95f), tokens.accent.copy(alpha = 0.62f))))
                drawPath(top, tokens.accent.copy(alpha = 0.95f), style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
            } else {
                // skinned graph: the spectrum is a quiet mist behind the curve, like the studio prototype
                drawPath(area, Brush.verticalGradient(listOf(skin.colA2.copy(alpha = 0.16f), skin.colA1.copy(alpha = 0.02f))))
                drawPath(top, skin.colA2.copy(alpha = 0.30f), style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round))
            }
            val peakTrace = Path()
            for (i in 0 until count) {
                val py = size.height - peakHold[i] * size.height * 0.80f
                if (i == 0) peakTrace.moveTo(sx[i], py) else peakTrace.lineTo(sx[i], py)
            }
            if (skin == null) drawPath(peakTrace, tokens.accent.copy(alpha = 0.85f), style = Stroke(width = 0.9.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f))))
            // what the system did beyond the setting (limiter / dynamics / loudness / resonances): red spikes over the contained mass
            if (preOk) {
                val bw = size.width / count * 0.8f
                for (i in 0 until count) if (spikes[i] && rawY[i] < sy[i] - 1.5f) {
                    drawRoundRect(Color(0xFFFF4D6A).copy(alpha = 0.85f), Offset(sx[i] - bw / 2f, rawY[i]), Size(bw, sy[i] - rawY[i]), androidx.compose.ui.geometry.CornerRadius(bw / 2f))
                    drawCircle(Color.White, 1.6.dp.toPx(), Offset(sx[i], rawY[i]))
                }
            }
        }

        listOf(0.12f, 0.31f, 0.5f, 0.69f, 0.88f).forEachIndexed { idx, ry ->
            val stroke = if (idx == 2) 1.2.dp.toPx() else 0.7.dp.toPx()
            val c = if (idx == 2) tokens.strong.copy(alpha = 0.48f) else tokens.hairline
            drawLine(c, Offset(0f, size.height * ry), Offset(size.width, size.height * ry), stroke)
        }
        listOf(32f to "32", 64f to "64", 125f to "125", 250f to "250", 500f to "500", 1000f to "1k", 2000f to "2k", 4000f to "4k", 8000f to "8k", 16000f to "16k").forEach { (gf, lbl) ->
            val gx = ((ln(gf) - logMin) / (logMax - logMin)) * size.width
            drawLine(tokens.hairline, Offset(gx, 0f), Offset(gx, size.height), 0.7.dp.toPx())
            drawContext.canvas.nativeCanvas.drawText(lbl, gx + 3f, size.height - 8f, textPaint)
        }

        val path = Path()
        val fillPath = Path()
        val skinPath = skinScratch
        val midY = size.height * 0.5f
        val lastIdx = (curveDb32.size - 1).coerceAtLeast(1)
        run {
            // Catmull-Rom through the 32 curve points so the line is silky instead of a polyline.
            val m = curveDb32.size
            val px = FloatArray(m) { (it / lastIdx.toFloat()) * size.width }
            val py = FloatArray(m) { midY - (softDb(curveDb32[it]) / 16f) * (size.height * 0.38f) }
            path.moveTo(px[0], py[0]); fillPath.moveTo(px[0], midY); fillPath.lineTo(px[0], py[0])
            for (i in 0 until m - 1) {
                val i0 = max(i - 1, 0); val i3 = min(i + 2, m - 1)
                val c1x = px[i] + (px[i + 1] - px[i0]) / 6f; val c1y = py[i] + (py[i + 1] - py[i0]) / 6f
                val c2x = px[i + 1] - (px[i3] - px[i]) / 6f; val c2y = py[i + 1] - (py[i3] - py[i]) / 6f
                path.cubicTo(c1x, c1y, c2x, c2y, px[i + 1], py[i + 1]); fillPath.cubicTo(c1x, c1y, c2x, c2y, px[i + 1], py[i + 1])
            }
        }
        fillPath.lineTo(size.width, midY)
        fillPath.close()
        // EQ curve: solid accent mass from the 0 dB line (like the web), with a soft glow and a bright rim.
        if (skin == null) {
            // Mass gets denser the further the curve strays from 0 dB (boost above, cut below).
            drawPath(fillPath, Brush.verticalGradient(
                0f to tokens.accent.copy(alpha = 0.78f), 0.5f to tokens.accent.copy(alpha = 0.22f), 1f to tokens.accent.copy(alpha = 0.78f),
                startY = 0f, endY = size.height
            ))
            drawPath(path, tokens.accent.copy(alpha = 0.30f), style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, tokens.accent.copy(alpha = 0.45f), style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(path, Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.lerp(tokens.accent, Color.White, 0.25f), Color.White, androidx.compose.ui.graphics.lerp(tokens.accent, Color.White, 0.25f)), 0f, size.width),
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawPath(fillPath, Brush.verticalGradient(listOf(skin.colA1.copy(alpha = 0.34f), skin.colA2.copy(alpha = 0.04f))))
            val n = 160
            val cxs = FloatArray(n); val cys = FloatArray(n)
            for (i in 0 until n) {
                val fx = i / (n - 1f) * lastIdx
                val i0 = fx.toInt().coerceIn(0, lastIdx); val i1 = min(i0 + 1, lastIdx)
                val db = curveDb32[i0] + (curveDb32[i1] - curveDb32[i0]) * (fx - i0)
                cxs[i] = i / (n - 1f) * size.width
                cys[i] = midY - (softDb(db) / 16f) * (size.height * 0.38f)
            }
            scene.curveY = { x -> cys[((x / size.width) * (n - 1)).toInt().coerceIn(0, n - 1)] }
            drawSkinCurve(PeqSkins.effCurve(skin), cxs, cys, n, skin, scene.time, scene.sub, PeqLook.tension, PeqLook.bloom, skinPath)
        }

        // REAL: measured response (post / pre spectrum, minus the pre-amp) over the set curve. The ribbon between them
        // is the system acting: pink = it pushed above the setting, cyan = it pulled below it.
        val preLive = LiveSpectrum.pre
        if (showReal && preLive.size >= 32 && spectrum64.size >= 64 && preLive.average() > 0.05) {
            val rp = Path(); var started = false
            var worst = 0f; var worstF = 0f
            for (k in 0 until 32) {
                val bi = 2 * k + 1
                val fc = 25f * (18000f / 25f).pow(bi / 63f)
                val xn = ((ln(fc) - logMin) / (logMax - logMin)).coerceIn(0f, 1f)
                val cx = xn * (curveDb32.size - 1)
                val c0 = cx.toInt().coerceIn(0, curveDb32.size - 1); val c1 = min(c0 + 1, curveDb32.size - 1)
                val expected = curveDb32[c0] + (curveDb32[c1] - curveDb32[c0]) * (cx - c0)
                val valid = preLive[k] > 0.03f && spectrum64[bi] > 0.03f
                val target = if (valid) ((spectrum64[bi] - preLive[k]) * 78f - preAmpDb).coerceIn(-18f, 18f) else expected
                realSm[k] += (target - realSm[k]) * (if (target > realSm[k]) 0.10f + 0.40f * realSpeed else 0.04f + 0.16f * realSpeed)
                val dev = realSm[k] - expected
                devSm[k] += (dev - devSm[k]) * 0.25f
                val x = xn * size.width
                val yR = midY - (softDb(realSm[k]) / 16f) * (size.height * 0.38f)
                val yE = midY - (softDb(expected) / 16f) * (size.height * 0.38f)
                val d = devSm[k]
                if (abs(d) > 1.2f) {
                    val c = if (d > 0) Color(0xFFFF4D9A) else Color(0xFF22D3EE)
                    val bw = size.width / 32f * 0.78f
                    drawRoundRect(c.copy(alpha = (abs(d) / 7f).coerceIn(0.12f, 0.75f)), Offset(x - bw / 2f, min(yR, yE)), Size(bw, abs(yR - yE).coerceAtLeast(2f)), androidx.compose.ui.geometry.CornerRadius(bw / 2f))
                }
                if (abs(d) > abs(worst)) { worst = d; worstF = fc }
                if (!started) { rp.moveTo(x, yR); started = true } else rp.lineTo(x, yR)
            }
            drawPath(rp, Color.White.copy(alpha = 0.25f), style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
            drawPath(rp, Color.White.copy(alpha = 0.95f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
            if (abs(worst) > 2.5f) {
                val fT = if (worstF >= 1000f) "%.1fk".format(worstF / 1000f) else "${worstF.roundToInt()}"
                drawContext.canvas.nativeCanvas.drawText("${if (worst > 0) "ระบบดันเกิน" else "ระบบดึงลง"} ${"%+.1f".format(worst)} dB @ $fT", 12f, 26f, textPaint)
            }
        }

        // Every enabled band's own response in its colour (selected one filled), like a pro parametric EQ.
        bandCurves.forEachIndexed { i, br ->
            if (br == null || skin != null) return@forEachIndexed
            val col = peqBandColor(i)
            val isSelB = i == selectedIdx
            val bp = Path(); val bf = Path(); bf.moveTo(0f, midY)
            for (k in br.indices) {
                val x = k / (br.size - 1f) * size.width
                val y = midY - (softDb(br[k]) / 16f) * (size.height * 0.38f)
                if (k == 0) bp.moveTo(x, y) else bp.lineTo(x, y)
                bf.lineTo(x, y)
            }
            bf.lineTo(size.width, midY); bf.close()
            if (isSelB) drawPath(bf, col.copy(alpha = 0.30f))
            drawPath(bp, col.copy(alpha = if (isSelB) 1f else 0.55f), style = Stroke(if (isSelB) 2.2.dp.toPx() else 1.1.dp.toPx(), cap = StrokeCap.Round))
        }

        // Phase response (natural / minimum phase), dotted violet, scale +-180 deg.
        phaseDeg?.let { ph ->
            val pp = Path()
            for (k in ph.indices) {
                val x = k / (ph.size - 1f) * size.width
                val y = midY - (ph[k] / 180f) * (size.height * 0.38f)
                if (k == 0) pp.moveTo(x, y) else pp.lineTo(x, y)
            }
            drawPath(pp, Color(0xFFA78BFA), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 9f))))
            drawContext.canvas.nativeCanvas.drawText("PHASE ±180°", size.width - 150f, 26f, textPaint)
        }

        // Dynamic EQ: live gain of each active band as a breathing bar at its frequency.
        dynBands.forEachIndexed { i, db ->
            if (!db.enabled) return@forEachIndexed
            val g = dynGainsDb.getOrNull(i) ?: 0f
            val x = ((ln(db.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
            val y = midY - (softDb(g) / 16f) * (size.height * 0.38f)
            val dc = Color(0xFFF472B6)
            drawLine(dc.copy(alpha = 0.25f), Offset(x, midY), Offset(x, y), 10.dp.toPx(), StrokeCap.Round)
            drawLine(dc, Offset(x, midY), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 3.dp.toPx(), Offset(x, y))
            drawCircle(dc, 5.5.dp.toPx(), Offset(x, y), style = Stroke(1.5.dp.toPx()))
            drawContext.canvas.nativeCanvas.drawText("DYN${i + 1}", (x - 28f).coerceIn(2f, size.width - 80f), 26f, textPaint)
        }

        // Resonance hunter markers: pulsing red flags where a narrow peak keeps sticking out of the spectrum.
        resonances.forEach { (fc, prom) ->
            val x = ((ln(fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
            val pulse = 0.55f + 0.45f * sin(sweep * 6.2832f * 3f)
            val rc = Color(0xFFFF5470)
            drawLine(rc.copy(alpha = 0.55f * pulse), Offset(x, 30f), Offset(x, size.height - 28f), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
            val tri = Path(); tri.moveTo(x - 9f, 8f); tri.lineTo(x + 9f, 8f); tri.lineTo(x, 26f); tri.close()
            drawPath(tri, rc.copy(alpha = 0.55f + 0.45f * pulse))
            drawContext.canvas.nativeCanvas.drawText("+${prom.roundToInt()}", (x + 12f).coerceAtMost(size.width - 60f), 24f, textPaint)
        }

        if (skin != null) {
            // Harman-style ghost target (dashed), as in the prototype
            val gp = Path()
            for (i in 0..140) {
                val gx = i / 140f * size.width
                val f = exp(logMin + (gx / size.width) * (logMax - logMin))
                val tgt = (if (f < 140f) 3.5f * (1f - f / 140f) else 0f) + (if (f > 1800f && f < 4500f) 2.2f * sin(((f - 1800f) / 2700f) * PI.toFloat()) else 0f)
                val gy = midY - (softDb(tgt) / 16f) * (size.height * 0.38f)
                if (i == 0) gp.moveTo(gx, gy) else gp.lineTo(gx, gy)
            }
            drawPath(gp, skin.colA2.copy(alpha = 0.30f), style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))))
        }
        if (skin != null && PeqLook.creatures) with(scene) { drawCreatures(skin, PeqLook.companion) }
        if (skin == null) {
            // dB scale tags on the left edge, tinted to sit quietly behind the curve
            for (db in listOf(12f, 6f, 0f, -6f, -12f)) {
                val ly = midY - (softDb(db) / 16f) * (size.height * 0.38f)
                drawContext.canvas.nativeCanvas.drawText(if (db > 0) "+${db.toInt()}" else "${db.toInt()}", 6f, ly - 5f, textPaint)
            }
            // guide line through the selected band
            bands.getOrNull(selectedIdx)?.let { sb ->
                val gx = ((ln(sb.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
                drawLine(peqBandColor(selectedIdx).copy(alpha = 0.35f), Offset(gx, 0f), Offset(gx, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
            }
            // soft glass highlight along the top edge
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent), startY = 0f, endY = size.height * 0.3f), size = Size(size.width, size.height * 0.3f))
        }
        // Headroom rails (±12 dB dashed): the limiter keeps the curve between these, no numbers on purpose.
        if (skin == null) for (sgn in listOf(-1f, 1f)) {
            val ry = midY - sgn * (softDb(12f) / 16f) * (size.height * 0.38f)
            drawLine(Color(0xFFF59E0B).copy(alpha = 0.28f), Offset(0f, ry), Offset(size.width, ry), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 9f)))
        }
        bands.forEachIndexed { i, b ->
            val nx = ((ln(b.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
            val ny = midY - (softDb(b.gainDb) / 16f) * (size.height * 0.38f)
            val isSel = i == selectedIdx
            if (isSel) {
                drawCircle(peqBandColor(i).copy(alpha = 0.30f), radius = 15.dp.toPx(), center = Offset(nx, ny))
            }
            if (skin != null) {
                val rP = if (isSel) 10.dp.toPx() else 7.5.dp.toPx()
                drawCircle(skin.colA1.copy(alpha = 0.28f * PeqLook.bloom + 0.1f), rP * 2f, Offset(nx, ny))
                drawCircle(if (isSel) skin.colA2 else skin.colA1, rP, Offset(nx, ny))
                drawCircle(Color(0xFF09090D), rP, Offset(nx, ny), style = Stroke(2.dp.toPx()))
                val tw = textPaint.measureText((i + 1).toString())
                val tp = Paint().apply { isAntiAlias = true; color = android.graphics.Color.rgb(9, 9, 13); textSize = 25f; isFakeBoldText = true; typeface = android.graphics.Typeface.DEFAULT_BOLD }
                drawContext.canvas.nativeCanvas.drawText((i + 1).toString(), nx - tp.measureText((i + 1).toString()) / 2f, ny + 9f, tp)
                return@forEachIndexed
            }
            val rNode = if (isSel) 7.5.dp.toPx() else 5.dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.55f), radius = rNode, center = Offset(nx, ny))
            drawCircle(if (isSel) Color.White else if (b.enabled) peqBandColor(i) else tokens.textMuted, radius = rNode, center = Offset(nx, ny), style = Stroke(2.dp.toPx()))
            drawContext.canvas.nativeCanvas.drawText((i + 1).toString(), nx - 6f, ny - rNode - 6f, textPaint)
        }
        // Readout bubble for the selected band: type · frequency · gain, kept inside the frame.
        val tipA = tipAlpha.value
        if (tipA > 0.01f) bands.getOrNull(selectedIdx)?.let { sb ->
            val tipLayer = drawContext.canvas.nativeCanvas.saveLayerAlpha(null, (tipA * 255f).toInt().coerceIn(0, 255))
            val nx = ((ln(sb.fc.coerceIn(20f, 20000f)) - logMin) / (logMax - logMin)) * size.width
            val ny = midY - (softDb(sb.gainDb) / 16f) * (size.height * 0.38f)
            val fTxt = if (sb.fc >= 1000f) "%.1f kHz".format(sb.fc / 1000f) else "${sb.fc.roundToInt()} Hz"
            val txt = "$fTxt  ${"%+.1f".format(sb.gainDb)} dB"
            val bw = bubblePaint.measureText(txt) + 26f
            val bh = 40f
            val rN = (if (skin != null) 12.dp else 7.5.dp).toPx()
            // About 3 mm of clear air between the node and the bubble, so it never sits on the node or the curve it describes.
            val gap = 20.dp.toPx()
            val bx = (nx - bw / 2f).coerceIn(6f, size.width - bw - 6f)
            val above = ny - rN - gap - bh
            val by = (if (above >= 6f) above else ny + rN + gap).coerceIn(6f, size.height - bh - 6f)
            val tagTop = by < ny
            val accent = tokens.accent
            // leader line from the bubble to the node ring
            val lx = nx.coerceIn(bx + 14f, bx + bw - 14f)
            drawLine(accent.copy(alpha = 0.55f), Offset(lx, if (tagTop) by + bh else by), Offset(nx, if (tagTop) ny - rN - 2f else ny + rN + 2f), 1.4f)
            drawCircle(accent, 2.6f, Offset(lx, if (tagTop) by + bh else by))
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFF14161F).copy(alpha = 0.86f), Color(0xFF07080D).copy(alpha = 0.9f)), startY = by, endY = by + bh),
                Offset(bx, by), Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(14f)
            )
            drawRoundRect(accent.copy(alpha = 0.9f), Offset(bx, by), Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(14f), style = Stroke(1.4f))
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(bx + 3f, by + 3f), Size(bw - 6f, bh * 0.38f), androidx.compose.ui.geometry.CornerRadius(11f))
            drawContext.canvas.nativeCanvas.drawText(txt, bx + 13f, by + 27f, bubblePaint)
            drawContext.canvas.nativeCanvas.restoreToCount(tipLayer)
        }
    }
}

@Composable
fun VectorscopeCanvas(
    scopeXy32: FloatArray,
    corr: Float,
    lDb: Float,
    rDb: Float,
    tokens: AuraThemeTokens
) {
    val labelPaint = remember(tokens.textMuted) {
        Paint().apply {
            isAntiAlias = true
            color = tokens.textMuted.toArgb()
            textSize = 22f
            typeface = android.graphics.Typeface.MONOSPACE
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.canvasBg)
            .border(1.dp, tokens.strong, RoundedCornerShape(14.dp))
    ) {
        drawRect(
            Brush.radialGradient(
                listOf(tokens.accent.copy(alpha = 0.08f), Color.Transparent),
                center = Offset(size.width * 0.33f, size.height * 0.5f),
                radius = size.height * 0.75f
            )
        )
        val gonioCx = size.width * 0.33f
        val cy = size.height * 0.5f
        val r = min(size.width * 0.26f, size.height * 0.40f)

        drawCircle(tokens.hairline, radius = r, center = Offset(gonioCx, cy), style = Stroke(1.dp.toPx()))
        drawCircle(tokens.hairline, radius = r * 0.5f, center = Offset(gonioCx, cy), style = Stroke(0.8.dp.toPx()))
        drawLine(tokens.hairline, Offset(gonioCx - r, cy), Offset(gonioCx + r, cy), 1.dp.toPx())
        drawLine(tokens.hairline, Offset(gonioCx, cy - r), Offset(gonioCx, cy + r), 1.dp.toPx())

        val diag = r * 0.707f
        drawLine(tokens.hairline, Offset(gonioCx - diag, cy - diag), Offset(gonioCx + diag, cy + diag), 0.9.dp.toPx())
        drawLine(tokens.hairline, Offset(gonioCx - diag, cy + diag), Offset(gonioCx + diag, cy - diag), 0.9.dp.toPx())
        drawContext.canvas.nativeCanvas.drawText("M", gonioCx - 6f, cy - r - 6f, labelPaint)
        drawContext.canvas.nativeCanvas.drawText("L", gonioCx - diag - 14f, cy - diag, labelPaint)
        drawContext.canvas.nativeCanvas.drawText("R", gonioCx + diag + 4f, cy - diag, labelPaint)

        val lissPath = Path()
        val waveL = Path()
        val waveR = Path()
        val scopeX0 = size.width * 0.62f
        val scopeW = size.width * 0.34f
        val waveAmp = size.height * 0.34f
        val pairs = min(16, scopeXy32.size / 2)

        for (i in 0 until pairs) {
            val l = scopeXy32[i * 2].coerceIn(-1f, 1f)
            val rVal = scopeXy32[i * 2 + 1].coerceIn(-1f, 1f)
            val side = (l - rVal) * 0.707f
            val mid = (l + rVal) * 0.707f
            val px = gonioCx + side * r * 1.35f
            val py = cy - mid * r * 1.35f
            if (i == 0) lissPath.moveTo(px, py) else lissPath.lineTo(px, py)
            drawCircle(tokens.accent.copy(alpha = 0.65f), radius = 2.2.dp.toPx(), center = Offset(px, py))

            val wx = scopeX0 + (i / (pairs - 1).coerceAtLeast(1).toFloat()) * scopeW
            val wyL = (size.height * 0.34f) - l * waveAmp * 0.45f
            val wyR = (size.height * 0.68f) - rVal * waveAmp * 0.45f
            if (i == 0) { waveL.moveTo(wx, wyL); waveR.moveTo(wx, wyR) }
            else { waveL.lineTo(wx, wyL); waveR.lineTo(wx, wyR) }
        }
        drawPath(lissPath, tokens.accent.copy(alpha = 0.85f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))

        drawLine(tokens.hairline, Offset(scopeX0, size.height * 0.34f), Offset(scopeX0 + scopeW, size.height * 0.34f), 0.8.dp.toPx())
        drawLine(tokens.hairline, Offset(scopeX0, size.height * 0.68f), Offset(scopeX0 + scopeW, size.height * 0.68f), 0.8.dp.toPx())
        drawPath(waveL, tokens.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        drawPath(waveR, Color(0xFF38BDF8), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))

        drawContext.canvas.nativeCanvas.drawText("CH L ${if (lDb > -59f) "%.1f".format(lDb) else "-inf"}", scopeX0, 26f, labelPaint)
        drawContext.canvas.nativeCanvas.drawText("CH R ${if (rDb > -59f) "%.1f".format(rDb) else "-inf"}", scopeX0, size.height * 0.56f, labelPaint)
        drawContext.canvas.nativeCanvas.drawText("CORR ${"%+.2f".format(corr)}", scopeX0, size.height - 10f, labelPaint)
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
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.canvasBg)
            .border(1.dp, tokens.strong, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("CH L ${if (lDb > -59f) "%.1f dB".format(lDb) else "−∞"}", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (lDb > -0.4f || rDb > -0.4f) Color(0xFFE5484D) else Color(0xFF34D399)))
                Text("PHASE ${"%+.2f".format(corr)}", color = if (corr < 0f) Color(0xFFE5484D) else tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Text("CH R ${if (rDb > -59f) "%.1f dB".format(rDb) else "−∞"}", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(94.dp)) {
            val halfW = size.width / 2f
            val r = min(halfW * 0.44f, size.height * 0.68f)
            val cy = size.height * 0.78f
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

/**
 * Shared meter bar. The value is spring-smoothed per frame and read only in the draw phase, so a 4–8 Hz telemetry
 * feed still looks fluid (no stepping, no recomposition per frame). Rounded track, glowing gradient fill, bright head.
 */
@Composable
fun AuraMeterBar(
    value: Float, tokens: AuraThemeTokens, modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 8.dp, bipolar: Boolean = false,
    color: Color = tokens.accent, stiffness: Float = 180f
) {
    val v by animateFloatAsState(
        value.coerceIn(if (bipolar) -1f else 0f, 1f),
        spring(dampingRatio = 1f, stiffness = stiffness), label = "meterBar"
    )
    Canvas(modifier.height(height)) {
        val h = size.height; val w = size.width
        val r = CornerRadius(h / 2f)
        drawRoundRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.40f), tokens.strong.copy(alpha = 0.30f))), cornerRadius = r)
        val x0 = if (bipolar) w / 2f else 0f
        val x1 = if (bipolar) w / 2f + v * w / 2f else v * w
        val left = min(x0, x1); val len = abs(x1 - x0)
        if (len > 0.5f) {
            val bw = max(len, h * 0.9f)
            val bl = if (bipolar && x1 < x0) x0 - bw else left
            drawRoundRect(color.copy(alpha = 0.28f), Offset(bl - 1.5.dp.toPx(), -1.5.dp.toPx()), Size(bw + 3.dp.toPx(), h + 3.dp.toPx()), CornerRadius(h / 2f + 1.5.dp.toPx()))
            drawRoundRect(
                Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color), bl, bl + bw),
                Offset(bl, 0f), Size(bw, h), r
            )
            drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(bl + h * 0.4f, h * 0.18f), Size((bw - h * 0.8f).coerceAtLeast(0f), h * 0.22f), CornerRadius(h * 0.11f))
            if (len > h * 1.4f) drawCircle(Color.White.copy(alpha = 0.92f), h * 0.26f, Offset(if (x1 >= x0) bl + bw - h * 0.5f else bl + h * 0.5f, h / 2f))
        }
        if (bipolar) drawLine(Color.White.copy(alpha = 0.45f), Offset(w / 2f, -1.dp.toPx()), Offset(w / 2f, h + 1.dp.toPx()), 1.2.dp.toPx())
    }
}

@Composable
fun ProGainReductionBar(
    label: String,
    reductionDb: Float,
    maxDb: Float,
    tokens: AuraThemeTokens,
    warnColor: Color = Color(0xFFF59E0B)
) {
    val norm by animateFloatAsState((abs(reductionDb) / maxDb.coerceAtLeast(1f)).coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMedium), label = "gr_$label")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(
                if (abs(reductionDb) > 0.05f) "-${"%.1f".format(abs(reductionDb))} dB" else "0.0 dB",
                color = if (abs(reductionDb) > 0.4f) warnColor else tokens.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        AuraMeterBar(norm, tokens, Modifier.fillMaxWidth(), 8.dp, color = warnColor)
    }
}

/** Big orange pill switch used on the web (accent track, white thumb). */
@Composable
fun AuraPillSwitch(checked: Boolean, tokens: AuraThemeTokens, onChange: (Boolean) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val x by animateDpAsState(if (checked) 26.dp else 2.dp, spring(stiffness = Spring.StiffnessMedium), label = "pill")
    val track by animateColorAsState(if (checked) tokens.accent else tokens.strong, label = "pillc")
    Box(
        Modifier.width(56.dp).height(32.dp).clip(CircleShape).background(track)
            .border(1.dp, if (checked) tokens.accent else tokens.hairline, CircleShape)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onChange(!checked) }
    ) {
        Box(Modifier.offset(x, 2.dp).size(28.dp).clip(CircleShape).background(Color.White))
    }
}

@Composable
fun AuraRotaryKnob(
    label: String, value: Float, min: Float, max: Float, def: Float, unit: String,
    sub: String, tokens: AuraThemeTokens,
    curve: ((Float) -> Float)? = null, fx: String = "",
    onChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    // pointerInput blocks are keyed on min/max only: always go through the latest value/onChange, otherwise a drag
    // calls a stale `dsp.copy(...)` and silently overwrites every other control with its old value.
    val valueNow by rememberUpdatedState(value)
    val onChangeNow by rememberUpdatedState(onChange)
    var dragVal by remember { mutableStateOf(value) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val normTarget = ((value - min) / (max - min)).coerceIn(0f, 1f)
    val norm by animateFloatAsState(normTarget, spring(stiffness = Spring.StiffnessMedium), label = "knob")
    val zeroNorm = if (min < 0f && max > 0f) -min / (max - min) else 0f
    val active = abs(value - def) > 0.05f
    val isDb = unit.contains("dB")
    val numText = (if (isDb) "%+.1f".format(value) else value.roundToInt().toString())
    val shape = RoundedCornerShape(24.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(tokens.surface.copy(alpha = 0.78f), tokens.elevated.copy(alpha = 0.62f))))
            .border(1.dp, if (active) tokens.accent.copy(alpha = 0.40f) else tokens.hairline, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(2.dp))
        Canvas(
            modifier = Modifier
                .size(92.dp)
                .pointerInput(def) {
                    detectTapGestures(onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onChangeNow(def)
                    })
                }
                .instantDrag(onStart = { dragVal = valueNow }) { _, _, dy ->
                    val prev = dragVal
                    // slow drags are finer than fast ones; full travel ≈ 200 dp
                    val gain = if (kotlin.math.abs(dy) < 2f) 0.4f else 1f
                    dragVal = (dragVal - dy * gain / (200f * density) * (max - min)).coerceIn(min, max)
                    if ((prev - def) * (dragVal - def) <= 0f && prev != dragVal) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onChangeNow((dragVal * 10f).roundToInt() / 10f)
                }
        ) {
            val start = 135f
            val sweep = 270f
            val c = center
            val trackR = size.minDimension * 0.44f
            val sw = 5.dp.toPx()
            val tl = Offset(c.x - trackR, c.y - trackR)
            val sz = Size(trackR * 2f, trackR * 2f)
            // 11 fine ticks just outside the track
            for (i in 0..10) {
                val a = Math.toRadians((start + sweep * i / 10f).toDouble())
                val d = Offset(cos(a).toFloat(), sin(a).toFloat())
                drawLine(tokens.textMuted.copy(alpha = 0.45f), c + d * (trackR + sw * 1.3f), c + d * (trackR + sw * (if (i % 5 == 0) 2.8f else 2.1f)), 1.3.dp.toPx(), StrokeCap.Round)
            }
            drawArc(tokens.strong.copy(alpha = 0.55f), start, sweep, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            val a0 = start + zeroNorm * sweep
            val a1 = start + norm * sweep
            val span = abs(a1 - a0)
            if (span > 0.6f) {
                drawArc((com.hanacx.aura.ui.AuraLook.knobStyle.arc ?: tokens.accent).copy(alpha = (0.28f * com.hanacx.aura.ui.AuraLook.knobGlow).coerceAtMost(0.7f)), min(a0, a1), span, false, tl, sz, style = Stroke(sw * 2.2f, cap = StrokeCap.Round))
                drawArc(com.hanacx.aura.ui.AuraLook.knobStyle.arc ?: tokens.accent, min(a0, a1), span, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            }
            // machined cap: dark dome, concentric grooves, bright rim
            val r = size.minDimension * 0.31f
            drawCircle(Color.Black.copy(alpha = 0.30f), r + 3.dp.toPx(), c + Offset(0f, 3.dp.toPx()))
            drawCircle(Brush.radialGradient(listOf(com.hanacx.aura.ui.AuraLook.knobStyle.light, com.hanacx.aura.ui.AuraLook.knobStyle.dark), c - Offset(r * 0.3f, r * 0.4f), r * 1.7f), r, c)
            for (g in 1..6) drawCircle(Color.White.copy(alpha = if (g % 2 == 0) 0.05f else 0.025f), r * g / 6.5f, c, style = Stroke(0.8.dp.toPx()))
            drawCircle(if (active) tokens.accent.copy(alpha = 0.55f) else (com.hanacx.aura.ui.AuraLook.knobStyle.rim?.copy(alpha = 0.7f) ?: Color.White.copy(alpha = 0.16f)), r, c, style = Stroke(1.2.dp.toPx()))
            val rad = Math.toRadians(a1.toDouble())
            val dir = Offset(cos(rad).toFloat(), sin(rad).toFloat())
            drawLine(com.hanacx.aura.ui.AuraLook.knobStyle.arc ?: tokens.accent, c + dir * (r * 0.50f), c + dir * (r * 0.88f), 3.6.dp.toPx(), StrokeCap.Round)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(numText, color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(unit.trim(), color = tokens.accent.copy(alpha = 0.8f), fontSize = 11.sp, modifier = Modifier.padding(start = 3.dp, bottom = 2.dp))
        }
        Text(sub, color = tokens.textSecondary, fontSize = 12.sp, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        // Live "what does this do" strip: the real filter shape for tone knobs, a centred amount bar for the rest.
        Canvas(Modifier.fillMaxWidth().height(30.dp)) {
            val w = size.width; val h = size.height; val mid = h / 2f
            drawRoundRect(Color.White.copy(alpha = 0.04f), size = Size(w, h), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
            if (curve != null) {
                drawLine(Color.White.copy(alpha = 0.10f), Offset(0f, mid), Offset(w, mid), 1.dp.toPx())
                val path = androidx.compose.ui.graphics.Path()
                val fill = androidx.compose.ui.graphics.Path()
                val n = 48
                for (i in 0..n) {
                    val x = i / n.toFloat()
                    val y = mid - (curve(x).coerceIn(-14f, 14f) / 14f) * (mid - 3.dp.toPx())
                    if (i == 0) { path.moveTo(0f, y); fill.moveTo(0f, mid); fill.lineTo(0f, y) } else { path.lineTo(x * w, y); fill.lineTo(x * w, y) }
                }
                fill.lineTo(w, mid); fill.close()
                drawPath(fill, tokens.accent.copy(alpha = if (active) 0.28f else 0.10f))
                drawPath(path, if (active) tokens.accent else tokens.textMuted, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
            } else {
                val bh = 6.dp.toPx(); val top = mid - bh / 2f; val pad = 8.dp.toPx(); val tw = w - pad * 2f
                drawRoundRect(tokens.strong.copy(alpha = 0.45f), Offset(pad, top), Size(tw, bh), androidx.compose.ui.geometry.CornerRadius(bh / 2f))
                val x0 = pad + tw * zeroNorm; val x1 = pad + tw * norm
                if (abs(x1 - x0) > 0.5f) {
                    drawRoundRect(tokens.accent.copy(alpha = 0.30f), Offset(min(x0, x1), top - 2.dp.toPx()), Size(abs(x1 - x0), bh + 4.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(bh))
                    drawRoundRect(tokens.accent, Offset(min(x0, x1), top), Size(abs(x1 - x0), bh), androidx.compose.ui.geometry.CornerRadius(bh / 2f))
                }
                drawCircle(Color.White, 4.dp.toPx(), Offset(x1, mid))
            }
        }
        if (fx.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text(fx, color = if (active) tokens.accent else tokens.textMuted, fontSize = 11.sp, maxLines = 1, fontWeight = FontWeight.Medium)
        }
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
        AuraMeterBar(norm, tokens, Modifier.fillMaxWidth(), 9.dp, color = if (norm > 0.9f) Color(0xFFE5484D) else tokens.accent)
    }
}


/** Display mapping for gain: linear up to +-12 dB, then soft-compressed so the curve/handles can never leave the plot frame. */
internal fun softDb(x: Float): Float {
    val a = kotlin.math.abs(x)
    return if (a <= 12f) x else kotlin.math.sign(x) * (12f + 4f * kotlin.math.tanh((a - 12f) / 4f))
}

internal fun unSoftDb(v: Float): Float {
    val a = kotlin.math.abs(v).coerceAtMost(15.99f)
    if (a <= 12f) return v
    val u = ((a - 12f) / 4f).coerceAtMost(0.999f)
    return kotlin.math.sign(v) * (12f + 2f * kotlin.math.ln((1f + u) / (1f - u)))
}
