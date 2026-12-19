package com.hanacx.aura.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hanacx.aura.audio.SystemEffectHost
import com.hanacx.aura.model.AuraThemeTokens

@Composable
fun SystemEffectCard(tokens: AuraThemeTokens, alpha: Float, onToggle: (Boolean) -> Unit) {
    val on by SystemEffectHost.enabled
    val status by SystemEffectHost.status
    ProCard(
        "System Effect Mode (ทดลอง)",
        "ปรับเสียงแอปอื่นที่ต้นทาง ไม่มีเสียงซ้อนและไม่มีดีเลย์ — ใช้แทนการจับเสียงแอป",
        tokens, alpha
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("เปิดโหมดเอฟเฟกต์ระบบ", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(status, color = if (on) tokens.accent else tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
            }
            Switch(checked = on, onCheckedChange = { onToggle(it) })
        }
        if (on) SystemEffectHost.sessions.forEach {
            Text("• $it", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        Text(
            "ใช้ได้กับแอปเพลงที่รองรับมาตรฐานอีควอไลเซอร์ของ Android เช่น Spotify, YouTube Music, Poweramp, VLC (เปิดสวิตช์นี้ก่อน แล้วค่อยกดเล่นเพลงในแอปนั้น)\n" +
                "ปรับได้: Bass/Mid/Treble/Mud/Clarity และ PEQ (แบบ 32 ช่วงโดยประมาณ), Preamp, Limiter\n" +
                "ปรับไม่ได้: รีเวิร์บ, Stereo Width, Exciter, Crossfeed — ต้องใช้โหมดจับเสียงแอปแทน\n" +
                "เบราว์เซอร์และบางแอปวิดีโอไม่ส่งสัญญาณนี้ จึงใช้ไม่ได้",
            color = tokens.textMuted, fontSize = 10.sp, lineHeight = 14.sp
        )
    }
}
