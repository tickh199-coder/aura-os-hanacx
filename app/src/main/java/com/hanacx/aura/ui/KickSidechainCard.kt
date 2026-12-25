package com.hanacx.aura.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.model.AuraThemeTokens
import com.hanacx.aura.model.DspConfig
import com.hanacx.aura.model.EngineTelemetry
import com.hanacx.aura.model.KickBand
import kotlin.math.roundToInt

private data class KickPreset(val name: String, val sens: Float, val pass: Float, val x1: Float, val x2: Float, val bands: List<KickBand>)

private val kickPresets = listOf(
    KickPreset("EDM Pump", 60f, 4f, 140f, 2500f, listOf(KickBand(-12f, 1.0f, 60f, 220f), KickBand(-5f, 1.5f, 40f, 160f), KickBand(-2f, 2f, 25f, 120f))),
    KickPreset("Tight Punch", 55f, 8f, 150f, 2500f, listOf(KickBand(-8f, 1.0f, 35f, 120f), KickBand(-2f, 2f, 20f, 80f), KickBand(0f, 2f, 20f, 80f))),
    KickPreset("Groove", 50f, 6f, 150f, 2500f, listOf(KickBand(-5f, 2f, 40f, 200f), KickBand(-2f, 3f, 30f, 140f), KickBand(-1f, 4f, 20f, 100f))),
    KickPreset("Bass Only", 55f, 10f, 160f, 2500f, listOf(KickBand(-14f, 1.0f, 80f, 180f), KickBand(0f, 2f, 20f, 80f), KickBand(0f, 2f, 20f, 80f)))
)

/**
 * Kick-triggered sidechain ducking, per band. The kick is detected inside the mix (no extra input needed); each band has its own
 * depth / attack / hold / release, and "Pass-through" lets the click of the kick through before ducking starts.
 */
@Composable
fun KickSidechainCard(dsp: DspConfig, telemetry: EngineTelemetry, tokens: AuraThemeTokens, alpha: Float, onUpdateDsp: (DspConfig) -> Unit) {
    ProCard("Kick Sidechain · 3 ย่าน", "ตรวจจับคิกในเพลงเอง แล้วหลบแต่ละย่านตามจังหวะ (EDM pump) ตั้งความลึก/Attack/Hold/Release แยกกันได้", tokens, alpha) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val hit = if (dsp.kickOn) telemetry.kickHit.coerceIn(0f, 1f) else 0f
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFFFF5470).copy(alpha = 0.18f + 0.82f * hit)))
                Text("เปิด Kick Sidechain", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Switch(checked = dsp.kickOn, onCheckedChange = { onUpdateDsp(dsp.copy(kickOn = it)) })
        }
        if (!dsp.kickOn) return@ProCard

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kickPresets.forEach { pr ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(tokens.elevated)
                        .border(1.dp, tokens.hairline, RoundedCornerShape(8.dp))
                        .clickable { onUpdateDsp(dsp.copy(kickSensPct = pr.sens, kickPassMs = pr.pass, kickX1Hz = pr.x1, kickX2Hz = pr.x2, kickBands = pr.bands)) }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(pr.name, color = tokens.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
        DspSliderRow("Kick Sensitivity (ไวแค่ไหน)", dsp.kickSensPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(kickSensPct = (it / 5f).roundToInt() * 5f)) }
        DspSliderRow("Pass-through (ปล่อยเสียงคลิกคิกผ่านก่อน)", dsp.kickPassMs, 0f, 20f, " ms", tokens) { onUpdateDsp(dsp.copy(kickPassMs = (it * 2f).roundToInt() / 2f)) }
        DspSliderRow("Crossover Low | Mid", dsp.kickX1Hz, 80f, 300f, " Hz", tokens) { onUpdateDsp(dsp.copy(kickX1Hz = it.roundToInt().toFloat())) }
        DspSliderRow("Crossover Mid | High", dsp.kickX2Hz, 1000f, 6000f, " Hz", tokens) { onUpdateDsp(dsp.copy(kickX2Hz = (it / 50f).roundToInt() * 50f)) }

        val names = listOf("LOW  < ${dsp.kickX1Hz.roundToInt()} Hz", "MID  ${dsp.kickX1Hz.roundToInt()} – ${dsp.kickX2Hz.roundToInt()} Hz", "HIGH  > ${dsp.kickX2Hz.roundToInt()} Hz")
        val grs = floatArrayOf(telemetry.kickGr0, telemetry.kickGr1, telemetry.kickGr2)
        val colors = listOf(Color(0xFFFF5470), Color(0xFFF59E0B), Color(0xFF38BDF8))
        for (b in 0 until 3) {
            val kb = dsp.kickBands.getOrElse(b) { KickBand(0f, 2f, 20f, 80f) }
            fun set(n: KickBand) { onUpdateDsp(dsp.copy(kickBands = dsp.kickBands.toMutableList().also { l -> while (l.size < 3) l.add(KickBand(0f, 2f, 20f, 80f)); l[b] = n })) }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(names[b], color = colors[b], fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(tokens.strong.copy(alpha = 0.5f))) {
                    Box(Modifier.fillMaxWidth((-grs[b] / 24f).coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(colors[b]))
                }
                Text("${"%.1f".format(grs[b])} dB", color = colors[b], fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            DspSliderRow("Depth", kb.depthDb, -24f, 0f, " dB", tokens) { set(kb.copy(depthDb = (it * 2f).roundToInt() / 2f)) }
            DspSliderRow("Attack", kb.atkMs, 0.3f, 30f, " ms", tokens) { set(kb.copy(atkMs = (it * 10f).roundToInt() / 10f)) }
            DspSliderRow("Hold", kb.holdMs, 0f, 200f, " ms", tokens) { set(kb.copy(holdMs = it.roundToInt().toFloat())) }
            DspSliderRow("Release", kb.relMs, 20f, 800f, " ms", tokens) { set(kb.copy(relMs = (it / 5f).roundToInt() * 5f)) }
        }
        Text(
            "คิดแบบนี้: คิกถูกตรวจจากย่าน 30–140 Hz ของเพลงเอง ถ้าตั้ง Depth ที่ย่าน LOW ลึก ให้เพิ่ม Pass-through 6–10 ms เพื่อให้หัวคิกยังชัดและกดแค่ส่วนท้าย/เบสใต้มัน",
            color = tokens.textMuted, fontSize = 10.sp, lineHeight = 14.sp
        )
    }
}
