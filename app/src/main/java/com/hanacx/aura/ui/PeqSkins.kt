package com.hanacx.aura.ui

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One True PEQ graphic skin (colours + default curve style, creatures and atmosphere). */
class PeqSkin(
    val id: String, val name: String, val mood: String,
    val bg: Long, val bg2: Long, val a1: Long, val a2: Long, val light: Boolean,
    val curve: String, val c1: String, val c2: String, val atmos: List<String>
) {
    val colA1 get() = Color(a1)
    val colA2 get() = Color(a2)
    val colBg get() = Color(bg)
    val colBg2 get() = Color(bg2)
}

object PeqSkins {
    val all = listOf(
        PeqSkin("obsidian_gold", "Obsidian Gold", "พรีเมียม", 0xFF070709, 0xFF121015, 0xFFE8C47A, 0xFFF6E3B4, false, "neon_dual", "dragon", "lantern", listOf("gold_dust", "aurora")),
        PeqSkin("liquid_sapphire", "Liquid Sapphire", "พรีเมียม", 0xFF040812, 0xFF0A172E, 0xFF38BDF8, 0xFF818CF8, false, "liquid_water", "whale", "jellyfish", listOf("bubbles", "stardust")),
        PeqSkin("titanium_silk", "Titanium Silk", "พรีเมียม", 0xFFEEF1F6, 0xFFE2E7EF, 0xFF2563EB, 0xFFEA580C, true, "clean_glass", "hummingbird", "butterfly", listOf("mist")),
        PeqSkin("imperial_emerald", "Imperial Emerald", "พรีเมียม", 0xFF04100D, 0xFF0A241D, 0xFF34D399, 0xFFFBBF24, false, "botanical_vine", "fox", "butterfly", listOf("fireflies", "leaves")),
        PeqSkin("celestial_nebula", "Celestial Nebula", "อลังการ", 0xFF050311, 0xFF13092B, 0xFFC084FC, 0xFF38BDF8, false, "dna_helix", "whale", "turtle", listOf("stardust", "shooting_stars")),
        PeqSkin("imperial_phoenix", "Imperial Phoenix", "อลังการ", 0xFF110504, 0xFF260B07, 0xFFF97316, 0xFFFDE047, false, "electric_plasma", "phoenix", "lantern", listOf("embers")),
        PeqSkin("borealis_cathedral", "Borealis Cathedral", "อลังการ", 0xFF030B14, 0xFF091E2E, 0xFF2DD4BF, 0xFFA78BFA, false, "aurora_ribbon", "dragon", "owl", listOf("aurora", "snow")),
        PeqSkin("bioluminescent_abyss", "Bioluminescent Abyss", "อลังการ", 0xFF02060F, 0xFF061529, 0xFF00F5D4, 0xFF00BBF9, false, "liquid_water", "jellyfish", "koi", listOf("bubbles", "stardust")),
        PeqSkin("stained_glass", "Stained Glass Prism", "อลังการ", 0xFF090712, 0xFF17112B, 0xFFF472B6, 0xFF60A5FA, false, "prism_refract", "butterfly", "hummingbird", listOf("stardust", "gold_dust")),
        PeqSkin("sakura_moonlight", "Sakura Moonlight", "แฟนตาซี", 0xFF0E0814, 0xFF1F1229, 0xFFF9A8D4, 0xFFFDE68A, false, "silk_wave", "fox", "lantern", listOf("sakura", "fireflies")),
        PeqSkin("sumie_zen", "Sumi-e Zen", "แฟนตาซี", 0xFFECEAE4, 0xFFDDD9CE, 0xFF1E293B, 0xFFB91C1C, true, "sumie_ink", "koi", "dragon", listOf("mist", "leaves")),
        PeqSkin("holographic_opal", "Holographic Opal", "แฟนตาซี", 0xFF090B14, 0xFF14182B, 0xFFA5F3FC, 0xFFF5D0FE, false, "opal_iridescent", "butterfly", "jellyfish", listOf("stardust")),
        PeqSkin("cyber_katana", "Cyber Katana", "แฟนตาซี", 0xFF06040D, 0xFF150726, 0xFF00F0FF, 0xFFFF2A85, false, "synth_3d", "hummingbird", "owl", listOf("rain")),
        PeqSkin("kyoto_lofi", "Kyoto Rainy Lo-Fi", "สบายๆ", 0xFF0D1117, 0xFF18202C, 0xFF93C5FD, 0xFFFCD34D, false, "liquid_water", "cat", "lantern", listOf("rain", "mist")),
        PeqSkin("ghibli_meadow", "Ghibli Meadow", "สบายๆ", 0xFF0B1712, 0xFF152B21, 0xFF86EFAC, 0xFFFEF08A, false, "botanical_vine", "cat", "butterfly", listOf("leaves", "fireflies")),
        PeqSkin("warm_tube", "Warm Analog Tube", "สบายๆ", 0xFF0D0907, 0xFF1D140F, 0xFFF59E0B, 0xFFFB923C, false, "crt_phosphor", "owl", "cat", listOf("gold_dust", "embers"))
    )
    fun byId(id: String): PeqSkin? = all.firstOrNull { it.id == id }

    val creatures = listOf(
        "dragon" to "🐉 มังกรฟ้า", "hummingbird" to "🐦 ฮัมมิงเบิร์ด", "fox" to "🦊 จิ้งจอกเก้าหาง", "whale" to "🐋 วาฬแสงดาว",
        "jellyfish" to "🪼 แมงกะพรุน", "koi" to "🐟 ปลาคราฟ", "phoenix" to "🔥 ฟีนิกซ์", "cat" to "🐱 แมวหูฟัง",
        "butterfly" to "🦋 ผีเสื้อ", "owl" to "🦉 นกฮูก", "turtle" to "🐢 เต่าทะเล", "lantern" to "🏮 โคมลอย"
    )
    val curves = listOf(
        "liquid_water" to "💧 Liquid Water", "neon_dual" to "✨ Dual Neon", "clean_glass" to "🪟 Clean Glass", "botanical_vine" to "🌿 เถาวัลย์",
        "electric_plasma" to "⚡ พลาสมา", "aurora_ribbon" to "🌌 ออโรร่า", "dna_helix" to "🧬 DNA Helix", "prism_refract" to "💎 ปริซึม",
        "silk_wave" to "🎀 ผ้าไหม", "sumie_ink" to "🖌️ หมึกจีน", "opal_iridescent" to "🌈 โอปอล", "synth_3d" to "🏔️ Synth 3D",
        "crt_phosphor" to "📺 หลอด CRT", "minimal_pro" to "📐 Pro Minimal"
    )
    val atmosList = listOf(
        "sakura" to "🌸 ซากุระ", "leaves" to "🍃 ใบไม้", "rain" to "🌧️ ฝน", "snow" to "❄️ หิมะ", "fireflies" to "✨ หิ่งห้อย", "embers" to "🔥 สะเก็ดไฟ",
        "bubbles" to "🫧 ฟอง", "stardust" to "⭐ ฝุ่นดาว", "gold_dust" to "🪙 ละอองทอง", "aurora" to "🌌 ออโรร่า", "mist" to "🌫️ หมอก", "shooting_stars" to "☄️ ดาวตก"
    )

    fun effCurve(s: PeqSkin) = PeqLook.curveStyle.ifEmpty { s.curve }
    fun effC1(s: PeqSkin) = PeqLook.c1.ifEmpty { s.c1 }
    fun effC2(s: PeqSkin) = PeqLook.c2.ifEmpty { s.c2 }
    fun effAtmos(s: PeqSkin): List<String> = when (PeqLook.atmos) {
        "" -> s.atmos
        "none" -> emptyList()
        else -> PeqLook.atmos.split(",").filter { a -> atmosList.any { it.first == a } }
    }
}

private class Agent(val primary: Boolean, var type: String) {
    var x = 0f; var y = 0f; var vx = 30f; var vy = 10f; var angle = 0f
    var actTimer = 4f
    val sx = FloatArray(18); val sy = FloatArray(18)
    var init = false
}

/** Mutable animation state shared by the backdrop, atmosphere and creatures (advanced once per frame, not per draw). */
class PeqScene {
    private val N = 48
    private val px = FloatArray(N); private val py = FloatArray(N)
    private val pvx = FloatArray(N); private val pvy = FloatArray(N)
    private val pr = FloatArray(N); private val pph = FloatArray(N)
    private val a1 = Agent(true, "dragon"); private val a2 = Agent(false, "lantern")
    var time = 0f
    var sub = 0.25f
    var w = 1f; var h = 1f
    var curveY: (Float) -> Float = { h * 0.5f }
    private var shootT = -1f; private var shootCool = 4f; private var shootY = 0.1f

    init {
        val rnd = java.util.Random(7)
        for (i in 0 until N) {
            px[i] = rnd.nextFloat(); py[i] = rnd.nextFloat()
            pvx[i] = (rnd.nextFloat() - 0.5f); pvy[i] = 0.4f + rnd.nextFloat() * 0.8f
            pr[i] = 1.2f + rnd.nextFloat() * 2.4f; pph[i] = rnd.nextFloat() * 6.28f
        }
    }

    fun step(dt: Float, speed: Float, kinds: List<String>, c1: String, c2: String, companion: Boolean) {
        time += dt
        for (i in 0 until N) {
            val k = if (kinds.isEmpty()) "" else kinds[i % kinds.size]
            val fall = when (k) {
                "rain" -> 0.85f; "snow" -> 0.05f; "sakura" -> 0.06f; "leaves" -> 0.07f
                "embers" -> -0.07f; "bubbles" -> -0.08f; "fireflies", "mist" -> 0f; else -> 0.012f
            }
            val sway = if (k == "rain") 0f else sin(time * 0.8f + pph[i]) * 0.02f
            px[i] += (pvx[i] * 0.015f + sway) * dt
            py[i] += fall * pvy[i] * dt
            if (k == "fireflies" || k == "mist" || k == "stardust" || k == "gold_dust") py[i] += sin(time * 0.6f + pph[i]) * 0.01f * dt
            if (py[i] > 1.05f) { py[i] = -0.04f }
            if (py[i] < -0.05f) { py[i] = 1.04f }
            if (px[i] < -0.05f) px[i] = 1.04f
            if (px[i] > 1.05f) px[i] = -0.04f
        }
        if ("shooting_stars" in kinds) {
            if (shootT < 0f) { shootCool -= dt; if (shootCool <= 0f) { shootT = 0f; shootY = 0.05f + (time * 7.3f % 0.35f) } }
            else { shootT += dt * 1.3f; if (shootT > 1f) { shootT = -1f; shootCool = 4f + (time * 3.1f % 5f) } }
        } else shootT = -1f

        if (a1.type != c1) { a1.type = c1; a1.init = false }
        if (a2.type != c2) { a2.type = c2; a2.init = false }
        stepAgent(a1, dt, speed)
        if (companion) stepAgent(a2, dt, speed)
    }

    private fun stepAgent(a: Agent, dt: Float, speed: Float) {
        if (!a.init) {
            a.x = w * (if (a.primary) 0.42f else 0.72f); a.y = h * 0.4f
            for (i in 0 until 18) { a.sx[i] = a.x - i * 7f; a.sy[i] = a.y }
            a.init = true
        }
        val tx = w * 0.5f + cos(time * 0.55f * speed + (if (a.primary) 0f else 2.2f)) * (w * 0.32f)
        val ty = curveY(tx) - if (a.primary) 26f else -24f
        a.vx += ((tx - a.x) * 1.6f - a.vx * 1.8f) * dt * speed
        a.vy += ((ty - a.y) * 1.6f - a.vy * 1.8f) * dt * speed
        a.x = a.x.coerceIn(24f, max(25f, w - 24f)) + a.vx * dt
        a.y = a.y.coerceIn(24f, max(25f, h - 24f)) + a.vy * dt
        val target = atan2(a.vy, a.vx)
        var diff = ((target - a.angle + PI.toFloat() * 3f) % (PI.toFloat() * 2f)) - PI.toFloat()
        if (diff.isNaN()) diff = 0f
        a.angle += diff * min(1f, dt * 6f)
        a.sx[0] = a.x; a.sy[0] = a.y
        val seg = if (a.type == "dragon") 7.5f else 6.2f
        for (i in 1 until 18) {
            val dx = a.sx[i] - a.sx[i - 1]; val dy = a.sy[i] - a.sy[i - 1]
            val d = max(0.001f, hypot(dx, dy))
            a.sx[i] = a.sx[i - 1] + dx / d * seg
            a.sy[i] = a.sy[i - 1] + dy / d * seg
        }
    }

    // ---------------------------------------------------------------- drawing

    fun DrawScope.drawAtmosphere(skin: PeqSkin, kinds: List<String>) {
        val u = density
        val c1 = skin.colA1; val c2 = skin.colA2
        if ("aurora" in kinds) {
            for (k in 0 until 3) {
                val ph = time * 0.25f + k * 2.1f
                val cx = size.width * (0.25f + 0.25f * k) + sin(ph) * size.width * 0.12f
                drawRect(
                    Brush.verticalGradient(
                        listOf((if (k % 2 == 0) c1 else c2).copy(alpha = 0.16f + 0.08f * sub), Color.Transparent),
                        startY = 0f, endY = size.height * 0.75f
                    ),
                    topLeft = Offset(cx - size.width * 0.18f, 0f), size = Size(size.width * 0.36f, size.height * 0.75f)
                )
            }
        }
        if ("mist" in kinds) {
            for (i in 0 until 4) {
                val x = ((px[i] + time * 0.01f * (i + 1)) % 1.2f) * size.width
                drawCircle(
                    Brush.radialGradient(listOf((if (skin.light) c1 else Color.White).copy(alpha = 0.07f), Color.Transparent), center = Offset(x, size.height * (0.3f + 0.15f * i)), radius = size.width * 0.28f),
                    radius = size.width * 0.28f, center = Offset(x, size.height * (0.3f + 0.15f * i))
                )
            }
        }
        for (i in 0 until N) {
            val k = if (kinds.isEmpty()) continue else kinds[i % kinds.size]
            if (k == "aurora" || k == "mist" || k == "shooting_stars") continue
            val x = px[i] * size.width; val y = py[i] * size.height
            val r = pr[i] * u
            val col = if (pph[i] > 3.1f) c2 else c1
            when (k) {
                "rain" -> drawLine(col.copy(alpha = 0.40f), Offset(x, y), Offset(x - 1.5f * u, y + 11f * u), 1.1f * u)
                "snow" -> drawCircle(Color.White.copy(alpha = if (skin.light) 0.8f else 0.55f), r * 0.9f, Offset(x, y))
                "bubbles" -> drawCircle(col.copy(alpha = 0.45f), r * 1.5f, Offset(x, y), style = Stroke(1f * u))
                "embers" -> { drawCircle(col.copy(alpha = 0.25f), r * 2.4f, Offset(x, y)); drawCircle(col.copy(alpha = 0.9f), r * 0.6f, Offset(x, y)) }
                "fireflies" -> {
                    val blink = 0.5f + 0.5f * sin(time * 2f + pph[i] * 3f)
                    drawCircle(col.copy(alpha = 0.18f * blink), r * 4f, Offset(x, y)); drawCircle(col.copy(alpha = 0.85f * blink), r * 0.7f, Offset(x, y))
                }
                "sakura", "leaves" -> withTransform({ translate(x, y); rotate(((time * 40f + pph[i] * 57f) % 360f), Offset.Zero) }) {
                    drawOval((if (k == "sakura") Color(0xFFF9A8D4) else col).copy(alpha = 0.62f), Offset(-r * 1.4f, -r * 0.7f), Size(r * 2.8f, r * 1.4f))
                }
                "stardust" -> {
                    val tw = 0.35f + 0.65f * abs(sin(time * 1.3f + pph[i]))
                    drawCircle(col.copy(alpha = 0.7f * tw), r * 0.5f, Offset(x, y))
                }
                else -> drawCircle(col.copy(alpha = 0.5f), r * 0.55f, Offset(x, y))   // gold_dust & fallback
            }
        }
        if (shootT >= 0f) {
            val sx0 = size.width * (0.1f + shootT * 0.7f); val sy0 = size.height * (shootY + shootT * 0.5f)
            drawLine(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f * (1f - shootT)), Color.Transparent), start = Offset(sx0, sy0), end = Offset(sx0 - 70f * u, sy0 - 35f * u)), Offset(sx0, sy0), Offset(sx0 - 70f * u, sy0 - 35f * u), 1.8f * u, StrokeCap.Round)
        }
    }

    fun DrawScope.drawCreatures(skin: PeqSkin, companion: Boolean) {
        drawAgent(a1, skin)
        if (companion) drawAgent(a2, skin)
    }

    private fun DrawScope.drawAgent(a: Agent, skin: PeqSkin) {
        if (!a.init) return
        val u = density
        val c1 = skin.colA1; val c2 = skin.colA2
        val t = time
        val body = a.type
        if (body == "dragon" || body == "koi" || body == "whale") {
            for (i in 17 downTo 0) {
                val frac = 1f - i / 18f
                val rad = (if (body == "whale") 14f else if (body == "dragon") 8.5f else 7f) * (0.25f + 0.85f * sin(frac * PI.toFloat() * 0.85f)) * u
                drawCircle((if (i % 2 == 0) c1 else c2).copy(alpha = (0.25f + frac * 0.7f).coerceIn(0f, 1f)), max(1.5f * u, rad), Offset(a.sx[i], a.sy[i]))
            }
            withTransform({ translate(a.x, a.y); rotate(a.angle * 180f / PI.toFloat(), Offset.Zero); scale(u, u, Offset.Zero) }) {
                drawOval(c2, Offset(-6f, -6.5f), Size(20f, 13f))
                if (body == "dragon") {
                    drawLine(c2, Offset(0f, -5f), Offset(-9f, -13f), 1.6f); drawLine(c2, Offset(0f, 5f), Offset(-9f, 13f), 1.6f)
                    val pr0 = 4.2f + sub * 2f; val py0 = sin(t * 4f) * 4f
                    drawCircle(c2.copy(alpha = 0.3f), pr0 * 2.6f, Offset(24f, py0)); drawCircle(Color(0xFFFFF8DC), pr0, Offset(24f, py0))
                }
            }
        } else if (body == "hummingbird" || body == "phoenix" || body == "butterfly") {
            withTransform({ translate(a.x, a.y); rotate(a.angle * 180f / PI.toFloat() * 0.25f, Offset.Zero); scale(u, u, Offset.Zero) }) {
                val flap = sin(t * (if (body == "hummingbird") 28f else 11f)) * 0.9f
                val wy = 0.35f + abs(flap) * 0.75f
                val ww = if (body == "phoenix") 18f else 13f
                drawOval(c1.copy(alpha = 0.55f), Offset(-4f - ww, -14f - 8f * wy), Size(ww * 2f, 16f * wy))
                drawOval(c1.copy(alpha = 0.55f), Offset(-4f - ww, 14f - 8f * wy), Size(ww * 2f, 16f * wy))
                drawOval(c1, Offset(-11f, -5.5f), Size(22f, 11f))
                drawCircle(Color.White, 3.2f, Offset(1f, 0f))
                if (body == "hummingbird") drawLine(c2, Offset(10f, 0f), Offset(24f, 0f), 1.8f)
            }
        } else if (body == "fox") {
            withTransform({ translate(a.x, a.y); scale(u, u, Offset.Zero) }) {
                for (k in 0 until 9) {
                    val ang = -2.4f + (k / 8f) * 1.6f + sin(t * 2.5f + k * 0.6f) * 0.14f
                    val p = Path().apply { moveTo(-4f, 2f); quadraticTo(cos(ang) * 16f, sin(ang) * 16f, cos(ang) * 28f, sin(ang) * 28f) }
                    drawPath(p, if (k % 2 == 0) c2 else c1, style = Stroke(3.2f, cap = StrokeCap.Round))
                }
                drawOval(Color.White, Offset(-8f, -6.5f), Size(20f, 13f))
                drawPath(Path().apply { moveTo(6f, -5f); lineTo(10f, -13f); lineTo(13f, -4f); close() }, c1)
            }
        } else if (body == "cat") {
            withTransform({ translate(a.x, a.y + sin(t * 5f) * (2f + sub * 3f) * u); scale(u, u, Offset.Zero) }) {
                drawCircle(c1, 11f, Offset.Zero)
                drawPath(Path().apply { moveTo(-8f, -6f); lineTo(-10f, -16f); lineTo(-2f, -10f); close() }, c1)
                drawPath(Path().apply { moveTo(8f, -6f); lineTo(10f, -16f); lineTo(2f, -10f); close() }, c1)
                drawArc(c2, 189f, 162f, false, Offset(-13.5f, -15.5f), Size(27f, 27f), style = Stroke(3f))
                drawRect(c2, Offset(-15f, -5f), Size(4f, 9f)); drawRect(c2, Offset(11f, -5f), Size(4f, 9f))
                drawArc(Color(0xFF09090D), 180f, 180f, false, Offset(-6f, -3f), Size(4f, 4f), style = Stroke(1.6f))
                drawArc(Color(0xFF09090D), 180f, 180f, false, Offset(2f, -3f), Size(4f, 4f), style = Stroke(1.6f))
            }
        } else if (body == "jellyfish") {
            withTransform({ translate(a.x, a.y); scale(u, u, Offset.Zero) }) {
                val pulse = 1f + sin(t * 3.5f) * 0.14f
                drawArc(c1.copy(alpha = 0.72f), 180f, 180f, true, Offset(-13f * pulse, -13f * pulse), Size(26f * pulse, 26f * pulse))
                for (k in -3..3) {
                    val p = Path().apply { moveTo(k * 3.5f, 0f); quadraticTo(k * 4f + sin(t * 3f + k) * 5f, 14f, k * 3f + cos(t * 2.5f + k) * 7f, 26f) }
                    drawPath(p, c2, style = Stroke(1.4f))
                }
            }
        } else {
            // lantern / owl / turtle emblem
            withTransform({ translate(a.x, a.y); scale(u, u, Offset.Zero) }) {
                drawCircle(c2.copy(alpha = 0.22f), 20f, Offset.Zero)
                when (body) {
                    "turtle" -> {
                        drawOval(c1, Offset(-12f, -8f), Size(24f, 16f)); drawCircle(c2.copy(alpha = 0.8f), 3f + sub * 2f, Offset(0f, 0f))
                        drawCircle(c1, 3.5f, Offset(14f, 0f))
                    }
                    "owl" -> {
                        drawOval(c1, Offset(-10f, -12f), Size(20f, 24f)); drawCircle(Color(0xFFFFFBEB), 4.4f, Offset(-4.5f, -4f)); drawCircle(Color(0xFFFFFBEB), 4.4f, Offset(4.5f, -4f))
                        drawCircle(Color(0xFF09090D), 1.8f, Offset(-4.5f, -4f)); drawCircle(Color(0xFF09090D), 1.8f, Offset(4.5f, -4f))
                    }
                    else -> {
                        drawRoundRect(c1, Offset(-9f, -11f), Size(18f, 22f), androidx.compose.ui.geometry.CornerRadius(7f, 7f))
                        drawCircle(Color(0xFFFFFBEB), 4.5f + sub * 2f, Offset.Zero)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ curve styles

/**
 * Draw the EQ curve in the chosen style. [xs]/[ys] are the pixel coordinates of the curve (n points); everything here
 * only adds strokes on top of the shared Path so the real response stays exactly where the DSP puts it.
 */
fun DrawScope.drawSkinCurve(style: String, xs: FloatArray, ys: FloatArray, n: Int, skin: PeqSkin, t: Float, sub: Float, tension: Float, bloom: Float, scratch: Path) {
    val u = density
    val c1 = skin.colA1; val c2 = skin.colA2
    fun line(dy: (Int) -> Float, col: Color, wdp: Float, a: Float = 1f) {
        scratch.rewind()
        for (i in 0 until n) { val y = ys[i] + dy(i); if (i == 0) scratch.moveTo(xs[i], y) else scratch.lineTo(xs[i], y) }
        drawPath(scratch, col.copy(alpha = a), style = Stroke(wdp * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    val glow = bloom.coerceIn(0f, 1f)
    val grad = Brush.horizontalGradient(listOf(c1, c2), 0f, size.width)
    fun gline(dy: (Int) -> Float, wdp: Float, a: Float = 1f) {
        scratch.rewind()
        for (i in 0 until n) { val y = ys[i] + dy(i); if (i == 0) scratch.moveTo(xs[i], y) else scratch.lineTo(xs[i], y) }
        drawPath(scratch, grad, alpha = a, style = Stroke(wdp * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    when (style) {
        "liquid_water" -> {
            val amp = (1f - tension) * 2.4f * u * (0.6f + sub * 0.6f)
            val d: (Int) -> Float = { i -> sin(xs[i] * 0.035f / u * 1.0f + t * 3.8f) * amp }
            gline(d, 9f, 0.20f * glow); gline(d, 2.8f)
        }
        "neon_dual" -> {
            line({ -2.6f * u }, c1, 5f, 0.25f * glow); line({ 2.6f * u }, c2, 5f, 0.25f * glow)
            line({ -2.6f * u }, c1, 1.8f); line({ 2.6f * u }, c2, 1.8f)
        }
        "clean_glass" -> { line({ 0f }, c1, 6f, 0.18f); line({ 0f }, if (skin.light) c1 else Color.White, 1.6f, 0.95f) }
        "botanical_vine" -> {
            line({ 0f }, c1, 2.2f)
            var k = 0
            for (i in 6 until n step 9) {
                val side = if (k % 2 == 0) -1f else 1f
                drawOval(c2.copy(alpha = 0.8f), Offset(xs[i] - 3f * u, ys[i] + side * 7f * u - 2f * u), Size(6f * u, 4f * u)); k++
            }
        }
        "electric_plasma" -> {
            val seed = (t * 24f).toInt()
            val jit: (Int) -> Float = { i -> (((i * 7919 + seed * 104729) % 17) - 8) / 8f * 1.8f * u }
            line(jit, c1, 5f, 0.25f * glow); line(jit, c2, 1.4f); line({ 0f }, Color.White, 1.2f, 0.9f)
        }
        "aurora_ribbon" -> {
            for (k in 0 until 3) line({ i -> sin(xs[i] / u * 0.02f + t * (0.8f + k * 0.3f) + k * 2f) * 9f * u }, if (k % 2 == 0) c1 else c2, 5f - k, 0.32f)
            line({ 0f }, Color.White, 1.6f, 0.9f)
        }
        "dna_helix" -> {
            val a: (Int) -> Float = { i -> sin(xs[i] / u * 0.08f + t * 2f) * 7f * u }
            line(a, c1, 2f); line({ i -> -a(i) }, c2, 2f)
            for (i in 0 until n step 6) drawLine(Color.White.copy(alpha = 0.22f), Offset(xs[i], ys[i] + a(i)), Offset(xs[i], ys[i] - a(i)), 1f * u)
        }
        "prism_refract" -> {
            line({ -2.4f * u }, Color(0xFFFF5C8A), 1.8f, 0.7f); line({ 2.4f * u }, Color(0xFF5CB6FF), 1.8f, 0.7f); line({ 0f }, c2, 1.8f, 0.9f); line({ 0f }, Color.White, 1f, 0.9f)
        }
        "silk_wave" -> {
            for (k in 0 until 3) line({ i -> sin(xs[i] / u * 0.02f + t * 1.2f + k) * 3f * u * k }, if (k == 1) c2 else c1, 2.4f, 0.5f - k * 0.12f)
            line({ 0f }, c1, 2f)
        }
        "sumie_ink" -> { line({ 0f }, c1, 5.5f, 0.88f); line({ 1.5f * u }, c2, 1.2f, 0.8f) }
        "opal_iridescent" -> {
            for (i in 1 until n) {
                val f = (sin(xs[i] / u * 0.012f + t * 1.1f) + 1f) / 2f
                drawLine(lerp(c1, c2, f), Offset(xs[i - 1], ys[i - 1]), Offset(xs[i], ys[i]), 3f * u, StrokeCap.Round)
            }
        }
        "synth_3d" -> {
            for (k in 4 downTo 1) line({ k * 5f * u }, c2, 1.4f, 0.14f * (5 - k))
            line({ 0f }, c1, 2.2f); line({ 0f }, Color.White, 0.9f, 0.7f)
        }
        "crt_phosphor" -> {
            line({ 0f }, c1, 6f, 0.2f * glow); line({ 0f }, c1, 2f)
            var y = 0f
            while (y < size.height) { drawLine(Color.Black.copy(alpha = 0.10f), Offset(0f, y), Offset(size.width, y), 1f * u); y += 4f * u }
        }
        else -> line({ 0f }, c1, 1.7f)   // minimal_pro
    }
}

// ------------------------------------------------------------------ backdrop

private const val PEQ_AGSL = """
uniform float2 uResolution;
uniform float  uTime;
uniform float  uSubEnergy;
uniform float  uTension;
layout(color) uniform half4 uAccent;
layout(color) uniform half4 uAccent2;
layout(color) uniform half4 uBase;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float2 p = uv * 2.0 - 1.0;
    p.x *= uResolution.x / max(uResolution.y, 1.0);
    float vig = 1.0 - smoothstep(0.25, 1.45, length(p));
    float rippleAmp = mix(0.035, 0.008, clamp(uTension, 0.0, 1.0));
    float waveA = sin(uv.x * 11.0 + uTime * 1.4) * cos(uv.y * 7.5 - uTime * 0.9);
    float waveB = sin((uv.x * 18.0 - uv.y * 12.0) + uTime * 2.1);
    float caustic = pow(clamp(0.5 + 0.5 * (waveA * 0.6 + waveB * 0.4), 0.0, 1.0), 4.0);
    half3 base = uBase.rgb * half(0.65 + 0.35 * vig);
    half3 aurora = mix(uAccent.rgb, uAccent2.rgb, half(uv.x)) * half(caustic * (0.12 + uSubEnergy * 0.22) * (1.0 + rippleAmp * 8.0));
    return half4(base + aurora, 1.0);
}
"""

/** GPU "liquid glass" backdrop (Android 13+). Returned as an Any so older API levels never touch the class. */
fun createPeqShader(): Any? =
    if (Build.VERSION.SDK_INT >= 33) runCatching { android.graphics.RuntimeShader(PEQ_AGSL) }.getOrNull() else null

private val WATERY = setOf("liquid_water", "aurora_ribbon", "opal_iridescent", "silk_wave")

fun DrawScope.drawSkinBackdrop(scene: PeqScene, skin: PeqSkin, shader: Any?, oled: Boolean, atmos: List<String>, tension: Float, gpu: Boolean) {
    val bg1 = if (oled && !skin.light) Color.Black else skin.colBg
    val bg2 = if (oled && !skin.light) Color.Black else skin.colBg2
    val useShader = gpu && shader != null && !skin.light && !oled && Build.VERSION.SDK_INT >= 33 && PeqSkins.effCurve(skin) in WATERY
    if (useShader) {
        val sh = shader as android.graphics.RuntimeShader
        sh.setFloatUniform("uResolution", size.width, size.height)
        sh.setFloatUniform("uTime", scene.time)
        sh.setFloatUniform("uSubEnergy", scene.sub)
        sh.setFloatUniform("uTension", tension)
        sh.setColorUniform("uAccent", skin.colA1.toArgb())
        sh.setColorUniform("uAccent2", skin.colA2.toArgb())
        sh.setColorUniform("uBase", lerp(bg1, bg2, 0.5f).toArgb())
        drawRect(ShaderBrush(sh))
    } else {
        drawRect(Brush.verticalGradient(listOf(bg1, bg2)))
    }
    // precision grid
    val gridC = if (skin.light) Color(0x14, 0x17, 0x2A, 0x14) else Color.White.copy(alpha = 0.065f)
    for (f in listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f)) {
        val x = (kotlin.math.ln(f / 20f) / kotlin.math.ln(1000f)) * size.width
        drawLine(gridC, Offset(x, 0f), Offset(x, size.height), 1f)
    }
    with(scene) { drawAtmosphere(skin, atmos) }
}

// ------------------------------------------------------------------ clock

/** Frame clock for a skinned graph. Slows itself down when the phone runs hot (thermal status). Returns a tick to read in draw. */
@Composable
fun rememberPeqSceneClock(scene: PeqScene, active: Boolean, skin: PeqSkin?): androidx.compose.runtime.LongState {
    val ctx = LocalContext.current
    val tick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(active, skin?.id) {
        if (!active || skin == null) return@LaunchedEffect
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        var last = 0L; var n = 0
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                n++
                val every = if (Build.VERSION.SDK_INT >= 29 && pm != null) when {
                    pm.currentThermalStatus <= PowerManager.THERMAL_STATUS_LIGHT -> 1
                    pm.currentThermalStatus == PowerManager.THERMAL_STATUS_MODERATE -> 2
                    else -> 4
                } else 1
                if (n % every == 0) {
                    val dt = if (last == 0L) 0.016f else ((now - last) * 1e-9f).coerceAtMost(0.05f)
                    last = now
                    scene.step(dt, PeqLook.speed, PeqSkins.effAtmos(skin), PeqSkins.effC1(skin), PeqSkins.effC2(skin), PeqLook.companion)
                    tick.longValue = now
                }
            }
        }
    }
    return tick
}
