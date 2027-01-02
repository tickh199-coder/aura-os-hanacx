package com.hanacx.aura.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hanacx.aura.audio.HiResDirect
import com.hanacx.aura.model.AuraThemeTokens

/** Settings card for Hi-Res Direct: no DSP, file-rate output, bit-perfect on a USB DAC (Android 14+). */
@Composable
fun HiResDirectCard(tokens: AuraThemeTokens, alpha: Float) {
    val on by HiResDirect.enabled
    val status by HiResDirect.status
    val bp by HiResDirect.bitPerfect
    val auto by HiResDirect.autoMode
    val badge by HiResDirect.badge
    val reason by HiResDirect.badgeReason
    ProCard(
        "Hi-Res Direct (Bit-Perfect)",
        "ส่งเสียงตรงถึง DAC ไม่ผ่านการปรับแต่งใดๆ ที่เรทเดียวกับไฟล์",
        tokens, alpha
    ) {
        Text(
            "เส้นทางเสียง: $badge",
            color = if (badge == "BIT-PERFECT" || badge == "DIRECT") tokens.accent else tokens.textPrimary,
            fontSize = 12.sp, fontWeight = FontWeight.Bold
        )
        if (reason.isNotEmpty()) Text(reason, color = tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("อัตโนมัติ (แนะนำ)", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "เสียบ USB DAC → เปิด Direct เอง (ข้าม EQ/เอฟเฟกต์) ถอด DAC หรือใช้ลำโพง/บลูทูธ → กลับมาใช้ EQ ตามปกติ ถ้าต้องการใช้ EQ กับ DAC ให้ปิดสวิตช์นี้แล้วปิด Direct",
                    color = tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp
                )
            }
            Switch(checked = auto, onCheckedChange = { HiResDirect.setAutoMode(it) })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("เปิดโหมด Hi-Res Direct", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    status,
                    color = if (on && bp) tokens.accent else tokens.textSecondary,
                    fontSize = 11.sp, lineHeight = 15.sp
                )
            }
            Switch(checked = on, onCheckedChange = { HiResDirect.setEnabled(it) })
        }
        if (on) {
            val usb = com.hanacx.aura.audio.UsbDirect
            val active by usb.active
            val phone by usb.phoneVolume
            val app by usb.appVolume
            if (active) {
                DspSliderRow("ระดับเสียง USB Direct (คูณกับปุ่มเสียงมือถือ)", app * 100f, 0f, 100f, "%", tokens) { usb.setAppVolume(it / 100f) }
                Text(
                    "ปุ่มเสียงมือถือ ${(phone * 100f).toInt()}% • รวมแล้ว ${if (usb.gain() >= 0.999f) "0.0" else "%.1f".format(20f * kotlin.math.log10(usb.gain().coerceAtLeast(1e-4f)))} dB" +
                        " • ที่ระดับสูงสุดทั้งคู่ = Bit-Perfect ไม่แตะตัวอย่างเสียงเลย",
                    color = tokens.textMuted, fontSize = 10.sp, lineHeight = 14.sp
                )
            }
        }
        val match by HiResDirect.matchUsbRate
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("USB DAC: ใช้เรทตามไฟล์ (โหมดปกติ)", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "เมื่อเสียบ DAC และไม่ได้เปิด Direct: เปิดเอาต์พุตที่เรทของไฟล์ไม่เกิน 96 kHz (176.4→88.2, 192→96) แทนที่จะถูกบังคับที่ 48 kHz",
                    color = tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp
                )
            }
            Switch(checked = match, onCheckedChange = { HiResDirect.setMatchUsbRate(it) })
        }
        Text(
            "เมื่อเสียบ USB DAC: แอปใช้ไดรเวอร์ USB ของตัวเองอัตโนมัติ (ส่งเสียงเข้า DAC โดยไม่ผ่านมิกเซอร์ Android, แอปอื่นจะไม่มีเสียงจาก DAC ระหว่างนี้, ครั้งแรกระบบถามสิทธิ์ USB) ถ้าเปิดไม่ได้จะถอยไปใช้ Bit-Perfect ของ Android เอง\n" +
                "เมื่อเปิด: ข้าม EQ, Limiter, Reverb, Dither และทุกเอฟเฟกต์ (ปุ่ม BYPASS บนหัวจอจะติดไว้) เปิดสตรีมที่เรทตามไฟล์ และแอปเลือก Exclusive ให้ถ้า DAC รองรับ\n" +
                "ต่อ USB DAC บน Android 14+: ขอให้ระบบใช้ Bit-Perfect ด้วย เพื่อไม่ให้ Android ผสมหรือรีแซมเปิลซ้ำ\n" +
                "ไม่มี USB DAC: ยังข้าม DSP ได้ แต่ระบบอาจรีแซมเปิลก่อนถึงลำโพง/หูฟัง (ดูบรรทัดสถานะด้านบน)\n" +
                "ตัวจับเสียงแอปอื่นจะไม่มี EQ ระหว่างเปิดโหมดนี้ และเปลี่ยนเรทอัตโนมัติเมื่อเพลงถัดไปมีเรทต่างกัน (อาจมีช่วงเงียบสั้นๆ)",
            color = tokens.textMuted, fontSize = 10.sp, lineHeight = 14.sp
        )
    }
}
