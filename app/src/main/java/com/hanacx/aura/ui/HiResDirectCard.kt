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
    ProCard(
        "Hi-Res Direct (Bit-Perfect)",
        "ส่งเสียงตรงถึง DAC ไม่ผ่านการปรับแต่งใดๆ ที่เรทเดียวกับไฟล์",
        tokens, alpha
    ) {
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
        val usbOn by com.hanacx.aura.audio.UsbDirect.enabled
        val usbStatus by com.hanacx.aura.audio.UsbDirect.status
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("USB Audio Direct (ไดรเวอร์ในแอป · ทดลอง)", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    usbStatus + "\nใช้ร่วมกับ Hi-Res Direct: ส่งเสียงเข้า DAC เองผ่าน USB โดยไม่ผ่านมิกเซอร์ Android (แอปอื่นจะไม่มีเสียงจาก DAC ระหว่างนี้) ครั้งแรกระบบจะถามสิทธิ์ USB",
                    color = if (usbOn) tokens.accent else tokens.textSecondary, fontSize = 11.sp, lineHeight = 15.sp
                )
            }
            Switch(checked = usbOn, onCheckedChange = { com.hanacx.aura.audio.UsbDirect.setEnabled(it) })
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
            "เมื่อเปิด: ข้าม EQ, Limiter, Reverb, Dither และทุกเอฟเฟกต์ (ปุ่ม BYPASS บนหัวจอจะติดไว้) เปิดสตรีมที่เรทตามไฟล์ และแอปเลือก Exclusive ให้ถ้า DAC รองรับ\n" +
                "ต่อ USB DAC บน Android 14+: ขอให้ระบบใช้ Bit-Perfect ด้วย เพื่อไม่ให้ Android ผสมหรือรีแซมเปิลซ้ำ\n" +
                "ไม่มี USB DAC: ยังข้าม DSP ได้ แต่ระบบอาจรีแซมเปิลก่อนถึงลำโพง/หูฟัง (ดูบรรทัดสถานะด้านบน)\n" +
                "ตัวจับเสียงแอปอื่นจะไม่มี EQ ระหว่างเปิดโหมดนี้ และเปลี่ยนเรทอัตโนมัติเมื่อเพลงถัดไปมีเรทต่างกัน (อาจมีช่วงเงียบสั้นๆ)",
            color = tokens.textMuted, fontSize = 10.sp, lineHeight = 14.sp
        )
    }
}
