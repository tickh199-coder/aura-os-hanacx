package com.hanacx.aura.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Switch
import com.hanacx.aura.ui.theme.AuraGlassCard
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.DspConfig
import com.hanacx.aura.model.EngineTelemetry
import com.hanacx.aura.ui.theme.AuraThemeTokens
import kotlin.math.*

/**
 * Best Sound Master: one knob owns the whole DSP (0 = flat reference, 100 = best).
 * Same flat/peak tables and adaptive nudges as the web build (R47).
 */
object BestSound {
    var amount by mutableFloatStateOf(0f)
    var manual by mutableStateOf(false)
    var adapt by mutableStateOf(true)
    var lastOn = 100f
    val adj = HashMap<String, Float>()
    /** last config we wrote; any difference in a controlled field means the user took over */
    var lastApplied: DspConfig? = null

    private val EQ_FC = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    private val EQ_PEAK = floatArrayOf(1.6f, 1.3f, 0.5f, -1.6f, -0.4f, 0.6f, 1.9f, 1.5f, 0.9f, 1.3f)

    private fun mix(flat: Float, peak: Float, a: Float, adjKey: String? = null): Float =
        flat + (peak - flat) * a + (adjKey?.let { (adj[it] ?: 0f) * a } ?: 0f)

    fun patch(d: DspConfig, pct: Float): DspConfig {
        val a = (pct / 100f).coerceIn(0f, 1f)
        val on = a > 0f
        val eq = d.peqBands.map { b ->
            val i = EQ_FC.indexOfFirst { abs(it - b.fc) < 0.5f }
            if (i >= 0 && b.type == 0) b.copy(gainDb = EQ_PEAK[i] * a) else b
        }
        return d.copy(
            bassDb = mix(0f, 2.5f, a), bassFreq = mix(85f, 80f, a), midDb = mix(0f, 0.5f, a),
            trebleDb = mix(0f, 1.0f, a, "treble"), mudCutDb = mix(0f, 2.2f, a), clarityDb = mix(0f, 2.8f, a, "clarity"),
            deEsserThreshDb = mix(-18f, -21f, a), deEsserDepthDb = mix(1.5f, 3.2f, a),
            transientKeepPct = mix(50f, 70f, a), bassEnhancePct = max(0f, mix(0f, 18f, a, "bassEnhance")),
            monitorGainDb = mix(0f, 0f, a, "monitorGain"), limiterCeilDb = mix(-0.3f, -1.0f, a),
            widthPct = mix(100f, 116f, a, "width").coerceIn(0f, 200f), stagePct = mix(50f, 55f, a),
            depthPct = mix(30f, 38f, a), heightPct = mix(0f, 8f, a), earlyRefPct = mix(20f, 24f, a),
            lateRefPct = mix(15f, 17f, a), roomMixPct = mix(0f, 9f, a), roomSizePct = 100f,
            roomDampingPct = mix(35f, 45f, a), exciterPct = max(0f, mix(0f, 14f, a)),
            gluePct = mix(0f, 18f, a, "glueAmount").coerceIn(0f, 100f), airPct = mix(0f, 10f, a, "airAmount").coerceIn(0f, 100f),
            advReleaseMs = mix(80f, 120f, a), peqBands = eq,
            deEsserOn = d.deEsserOn || on, sibilanceGuard = d.sibilanceGuard || on, limiterOn = d.limiterOn || on,
            loudnessMatchOn = d.loudnessMatchOn || on, advLookahead = d.advLookahead || on, truePeakOn = d.truePeakOn || on
        )
    }

    /** the same fields patch() controls, so a manual tweak elsewhere does not count */
    private fun controlled(d: DspConfig) = listOf(
        d.bassDb, d.bassFreq, d.midDb, d.trebleDb, d.mudCutDb, d.clarityDb, d.deEsserThreshDb, d.deEsserDepthDb,
        d.transientKeepPct, d.bassEnhancePct, d.monitorGainDb, d.limiterCeilDb, d.widthPct, d.stagePct, d.depthPct,
        d.heightPct, d.earlyRefPct, d.lateRefPct, d.roomMixPct, d.roomDampingPct, d.exciterPct, d.gluePct, d.airPct,
        d.advReleaseMs, d.peqBands.map { it.gainDb }
    )

    fun userTookOver(now: DspConfig): Boolean {
        val l = lastApplied ?: return false
        return amount > 0f && !manual && controlled(now) != controlled(l)
    }

    /** adaptive nudges from the live signal (centroid / crest / correlation / level) */
    fun target(t: EngineTelemetry, spec: FloatArray, playing: Boolean): Map<String, Float> {
        val r = HashMap<String, Float>()
        if (!(adapt && playing && t.preRmsDb > -50f && spec.size >= 64)) return r
        var sw = 0.0; var sf = 0.0
        for (i in 0 until 64) {
            val f = 25.0 * (18000.0 / 25.0).pow(i / 63.0)
            val w = 10.0.pow((spec[i] * 78.0 - 84.0) / 20.0)
            sw += w; sf += w * f
        }
        val c = if (sw > 0) (sf / sw).toFloat() else 0f
        fun k(v: Float) = v.coerceIn(0f, 1f)
        if (c > 3200f) { val q = k((c - 3200f) / 1500f); r["treble"] = -1.8f * q; r["clarity"] = -1.2f * q; r["airAmount"] = -8f * q }
        else if (c > 0f && c < 1400f) { val q = k((1400f - c) / 800f); r["treble"] = 1.5f * q; r["clarity"] = 1.0f * q; r["airAmount"] = 6f * q }
        if (t.crestFactorDb > 0f) {
            if (t.crestFactorDb < 8f) r["glueAmount"] = -12f * k((8f - t.crestFactorDb) / 4f)
            else if (t.crestFactorDb > 14f) r["glueAmount"] = 6f * k((t.crestFactorDb - 14f) / 6f)
        }
        if (t.corr != 0f && t.corr < 0.15f) r["width"] = -14f * k((0.15f - t.corr) / 0.5f)
        if (t.truePeakDb > -1f) r["monitorGain"] = -1.5f else if (t.preRmsDb > -12f) r["monitorGain"] = -1f
        return r
    }

    fun stepAdapt(t: Map<String, Float>) {
        listOf("treble", "clarity", "airAmount", "glueAmount", "monitorGain", "width", "bassEnhance").forEach { key ->
            val cur = adj[key] ?: 0f
            adj[key] = cur + ((t[key] ?: 0f) - cur) * 0.3f
        }
    }

    fun resetAdapt() = adj.clear()
}

@Composable
fun BestSoundMasterCard(
    dsp: DspConfig, telemetry: EngineTelemetry, spectrum64: FloatArray, isPlaying: Boolean,
    tokens: AuraThemeTokens, alpha: Float, onUpdateDsp: (DspConfig) -> Unit
) {
    val curDsp by rememberUpdatedState(dsp)
    val curTel by rememberUpdatedState(telemetry)
    val curSpec by rememberUpdatedState(spectrum64)
    val curPlaying by rememberUpdatedState(isPlaying)
    val upd by rememberUpdatedState(onUpdateDsp)
    val haptic = LocalHapticFeedback.current
    var collapsed by remember { mutableStateOf(false) }

    fun apply() {
        val n = BestSound.patch(curDsp, BestSound.amount)
        BestSound.lastApplied = n
        upd(n)
    }
    fun setAmount(v: Float) {
        val nv = v.roundToInt().coerceIn(0, 100).toFloat()
        val old = BestSound.amount
        if (listOf(0f, 50f, 75f, 100f).any { (old - it) * (nv - it) < 0f || (nv == it && old != it) }) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        BestSound.amount = nv; BestSound.manual = false
        if (nv > 0f) BestSound.lastOn = nv else BestSound.resetAdapt()
        apply()
    }

    // a manual change anywhere else pauses the master until the knob is turned again
    LaunchedEffect(dsp) { if (BestSound.userTookOver(dsp)) BestSound.manual = true }
    // adaptive loop (1 s, same cadence as the web)
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            if (BestSound.amount <= 0f || BestSound.manual) continue
            BestSound.stepAdapt(BestSound.target(curTel, curSpec, curPlaying))
            val n = BestSound.patch(curDsp, BestSound.amount)
            if (n != BestSound.lastApplied) { BestSound.lastApplied = n; upd(n) }
        }
    }

    val amt = BestSound.amount
    val shown by animateFloatAsState(amt, label = "best")
    val status = when {
        amt <= 0f -> "OFF"
        BestSound.manual -> "PAUSED"
        else -> "ACTIVE"
    }
    AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { collapsed = !collapsed }) {
                    Text("Best Sound Master", color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("ปุ่มเดียวคุมทั้งระบบ • 0 = เสียงอ้างอิง (Flat) · 100 = ดีที่สุด", color = tokens.textSecondary, fontSize = 11.sp)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (status == "ACTIVE") tokens.accent else tokens.hairline)
                        .clickable {
                            if (amt > 0f && !BestSound.manual) setAmount(0f)
                            else if (amt > 0f) setAmount(amt)
                            else setAmount(BestSound.lastOn)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text(status, color = if (status == "ACTIVE") tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
            if (!collapsed) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ราบเรียบ", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    Canvas(
                        Modifier.size(132.dp).pointerInput(Unit) {
                            fun pos(p: Offset) {
                                val c = Offset(size.width / 2f, size.height / 2f)
                                var deg = Math.toDegrees(atan2((p.x - c.x).toDouble(), (c.y - p.y).toDouble())).toFloat()
                                deg = deg.coerceIn(-135f, 135f)
                                setAmount((deg + 135f) / 270f * 100f)
                            }
                            detectDragGestures(onDragStart = { pos(it) }) { ch, _ -> ch.consume(); pos(ch.position) }
                        }
                    ) {
                        val c = center; val r = size.minDimension / 2f
                        for (i in 0..20) {
                            val ang = Math.toRadians((-135.0 + 13.5 * i))
                            val big = i % 5 == 0
                            val p1 = Offset(c.x + (r * 0.96f * sin(ang)).toFloat(), c.y - (r * 0.96f * cos(ang)).toFloat())
                            val p2 = Offset(c.x + (r * (if (big) 0.82f else 0.89f) * sin(ang)).toFloat(), c.y - (r * (if (big) 0.82f else 0.89f) * cos(ang)).toFloat())
                            drawLine(tokens.textMuted.copy(alpha = if (big) 0.9f else 0.45f), p1, p2, if (big) 3f else 2f, StrokeCap.Round)
                        }
                        val arcR = r * 0.74f
                        val tl = Offset(c.x - arcR, c.y - arcR); val sz = Size(arcR * 2, arcR * 2)
                        drawArc(tokens.hairline, 135f, 270f, false, tl, sz, style = Stroke(7f, cap = StrokeCap.Round))
                        drawArc(tokens.accent, 135f, 270f * shown / 100f, false, tl, sz, style = Stroke(7f, cap = StrokeCap.Round))
                        drawCircle(tokens.elevated, r * 0.58f, c)
                        drawCircle(tokens.strong, r * 0.58f, c, style = Stroke(1.5f))
                        val ia = Math.toRadians(-135.0 + 270.0 * shown / 100.0)
                        drawLine(tokens.accent, Offset(c.x + (r * 0.34f * sin(ia)).toFloat(), c.y - (r * 0.34f * cos(ia)).toFloat()),
                            Offset(c.x + (r * 0.5f * sin(ia)).toFloat(), c.y - (r * 0.5f * cos(ia)).toFloat()), 6f, StrokeCap.Round)
                    }
                    Text("ดีที่สุด", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
                Text("${shown.roundToInt()}%", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 22.sp, fontWeight = FontWeight.Light,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0f to "ปิด", 50f to "50%", 75f to "75%", 100f to "ดีที่สุด").forEach { (v, lbl) ->
                        val sel = amt == v
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                                .background(if (sel) tokens.accent else tokens.elevated)
                                .border(1.dp, tokens.hairline, RoundedCornerShape(9.dp))
                                .clickable { setAmount(v) }.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) { Text(lbl, color = if (sel) tokens.accentFg else tokens.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tokens.elevated).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Adaptive (ปรับตามเพลง)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (BestSound.manual) "คุณปรับเอง — หมุนปุ่มเพื่อให้ Master คุมต่อ"
                            else "ชดเชยเสียงแหลม/ทึบ ไดนามิก และความกว้างตามสัญญาณจริง",
                            color = tokens.textSecondary, fontSize = 10.sp
                        )
                    }
                    Switch(checked = BestSound.adapt, onCheckedChange = { BestSound.adapt = it; if (!it) BestSound.resetAdapt(); if (BestSound.amount > 0f) apply() })
                }
            }
        }
    }
}
