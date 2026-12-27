package com.hanacx.aura.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Per-skin scenery: a detailed "floor"/horizon, parallax silhouettes, light shafts, reflections and a vignette.
 * Everything is cheap vector drawing (no bitmaps); [t] is the scene clock and [sub] the sub-bass energy 0..1.
 */
private fun hash(i: Int): Float { var x = i * 374761393 + 668265263; x = (x xor (x ushr 13)) * 1274126177; return ((x xor (x ushr 16)) and 0xFFFF) / 65535f }

private fun DrawScope.ridge(seed: Int, baseY: Float, amp: Float, freq: Float, col: Color, t: Float, drift: Float) {
    val p = Path()
    p.moveTo(0f, size.height)
    var x = 0f
    val step = max(6f, size.width / 90f)
    while (x <= size.width + step) {
        val u = x / size.width
        val y = baseY - amp * (0.55f * sin(u * freq * 6.28f + seed + t * drift) + 0.3f * sin(u * freq * 13.1f + seed * 2.3f) + 0.15f * sin(u * freq * 29f + seed * 5.1f))
        p.lineTo(x, y); x += step
    }
    p.lineTo(size.width, size.height); p.close()
    drawPath(p, col)
}

private fun DrawScope.shafts(c: Color, t: Float, n: Int, a: Float, fromTop: Boolean = true) {
    for (k in 0 until n) {
        val x0 = size.width * (0.08f + 0.84f * hash(k + 11)) + sin(t * 0.2f + k) * size.width * 0.03f
        val w = size.width * (0.05f + 0.08f * hash(k + 31))
        val path = Path().apply {
            moveTo(x0, 0f); lineTo(x0 + w * 0.4f, 0f); lineTo(x0 + w * 1.6f + size.width * 0.08f, size.height); lineTo(x0 - w * 0.6f + size.width * 0.08f, size.height); close()
        }
        val al = a * (0.6f + 0.4f * sin(t * 0.5f + k * 1.7f))
        drawPath(path, Brush.verticalGradient(if (fromTop) listOf(c.copy(alpha = al), Color.Transparent) else listOf(Color.Transparent, c.copy(alpha = al)), 0f, size.height * 0.9f))
    }
}

private fun DrawScope.vignette(strength: Float, c: Color = Color.Black) {
    drawRect(Brush.radialGradient(listOf(Color.Transparent, c.copy(alpha = strength)), center = Offset(size.width / 2f, size.height * 0.45f), radius = size.width * 0.85f))
}

private fun DrawScope.floorSheen(y0: Float, c: Color, a: Float) {
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = a)), y0, size.height), Offset(0f, y0), Size(size.width, size.height - y0))
}

/** Perspective grid floor (synthwave / cyber). */
private fun DrawScope.perspectiveFloor(c: Color, t: Float, u: Float, horizon: Float) {
    val h0 = size.height * horizon
    floorSheen(h0, c, 0.16f)
    drawLine(c.copy(alpha = 0.55f), Offset(0f, h0), Offset(size.width, h0), 1.2f * u)
    for (k in -10..10) {
        val xb = size.width / 2f + k * size.width * 0.14f
        drawLine(c.copy(alpha = 0.18f), Offset(size.width / 2f + k * size.width * 0.012f, h0), Offset(xb, size.height), 1f * u)
    }
    for (k in 0 until 9) {
        val f = ((k + (t * 0.35f) % 1f) / 9f)
        val y = h0 + (size.height - h0) * f * f
        drawLine(c.copy(alpha = 0.10f + 0.2f * f), Offset(0f, y), Offset(size.width, y), 1f * u)
    }
}

private fun DrawScope.stars(c: Color, t: Float, n: Int, u: Float, maxY: Float = 0.8f) {
    for (i in 0 until n) {
        val x = hash(i + 100) * size.width; val y = hash(i + 200) * size.height * maxY
        val tw = 0.3f + 0.7f * abs(sin(t * (0.6f + hash(i) * 1.2f) + i))
        drawCircle(c.copy(alpha = 0.55f * tw), (0.5f + hash(i + 300) * 1.1f) * u, Offset(x, y))
    }
}

private fun DrawScope.moon(cx: Float, cy: Float, r: Float, c: Color) {
    drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.35f), Color.Transparent), Offset(cx, cy), r * 3.2f), r * 3.2f, Offset(cx, cy))
    drawCircle(c.copy(alpha = 0.92f), r, Offset(cx, cy))
    drawCircle(Color.Black.copy(alpha = 0.07f), r * 0.22f, Offset(cx - r * 0.3f, cy - r * 0.15f))
    drawCircle(Color.Black.copy(alpha = 0.06f), r * 0.15f, Offset(cx + r * 0.25f, cy + r * 0.3f))
}

fun DrawScope.drawSkinScenery(skin: PeqSkin, t: Float, sub: Float) {
    val u = density
    val w = size.width; val h = size.height
    val a1 = skin.colA1; val a2 = skin.colA2
    when (skin.id) {
        "obsidian_gold" -> {
            // polished black stone floor with gold veins + reflected glow
            val h0 = h * 0.78f
            floorSheen(h0, a1, 0.10f + 0.06f * sub)
            for (k in 0 until 7) {
                val y = h0 + (h - h0) * (k / 7f) * (k / 7f)
                drawLine(a1.copy(alpha = 0.08f), Offset(0f, y), Offset(w, y), 1f * u)
            }
            for (k in 0 until 5) {
                val x = w * hash(k + 5)
                drawLine(a1.copy(alpha = 0.12f), Offset(x, h0), Offset(x + w * 0.1f * (hash(k) - 0.5f), h), 0.8f * u)
            }
            shafts(a2, t, 3, 0.05f)
            vignette(0.55f)
        }
        "liquid_sapphire", "bioluminescent_abyss" -> {
            // deep water: light shafts, seabed ridges, coral-like silhouettes
            val abyss = skin.id == "bioluminescent_abyss"
            shafts(a1, t, if (abyss) 3 else 5, if (abyss) 0.05f else 0.09f)
            ridge(3, h * 0.93f, h * 0.07f, 1.6f, Color.Black.copy(alpha = 0.35f), t, 0.05f)
            ridge(7, h * 0.97f, h * 0.05f, 2.4f, Color.Black.copy(alpha = 0.55f), t, 0.08f)
            if (abyss) {
                for (i in 0 until 14) { // glowing plankton on the seabed
                    val x = hash(i + 40) * w; val y = h * (0.88f + 0.1f * hash(i + 50))
                    val g = 0.4f + 0.6f * abs(sin(t * 0.9f + i))
                    drawCircle(a1.copy(alpha = 0.5f * g), 3f * u, Offset(x, y))
                    drawCircle(Brush.radialGradient(listOf(a1.copy(alpha = 0.25f * g), Color.Transparent), Offset(x, y), 14f * u), 14f * u, Offset(x, y))
                }
            }
            // surface caustic band
            drawRect(Brush.verticalGradient(listOf(a2.copy(alpha = 0.10f), Color.Transparent), 0f, h * 0.25f), size = Size(w, h * 0.25f))
            vignette(0.5f)
        }
        "titanium_silk" -> {
            // brushed metal: horizontal fine lines + soft top-light + floor reflection
            for (k in 0 until 40) drawLine(Color.White.copy(alpha = 0.10f + 0.1f * hash(k)), Offset(0f, h * k / 40f), Offset(w, h * k / 40f + hash(k + 9) * 3f), 1f * u)
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), 0f, h * 0.35f), size = Size(w, h * 0.35f))
            floorSheen(h * 0.82f, Color(0xFF94A3B8), 0.22f)
            vignette(0.12f, Color(0xFF475569))
        }
        "imperial_emerald", "ghibli_meadow" -> {
            val meadow = skin.id == "ghibli_meadow"
            if (meadow) { moon(w * 0.82f, h * 0.18f, 14f * u, Color(0xFFFEF9C3)); stars(Color.White, t, 24, u, 0.5f) }
            shafts(a1, t, 3, 0.06f)
            // forest layers, far to near
            ridge(2, h * 0.80f, h * 0.10f, 1.5f, a1.copy(alpha = 0.07f), t, 0.02f)
            ridge(5, h * 0.88f, h * 0.09f, 2.2f, Color.Black.copy(alpha = 0.30f), t, 0.03f)
            ridge(9, h * 0.95f, h * 0.06f, 3.4f, Color.Black.copy(alpha = 0.50f), t, 0.05f)
            // grass blades swaying along the floor
            val n = 70
            for (i in 0 until n) {
                val x = w * i / n + hash(i) * 6f; val bh = (10f + 18f * hash(i + 3)) * u
                val sw = sin(t * 1.4f + i * 0.7f) * 3.5f * u * (0.5f + sub)
                drawLine(a1.copy(alpha = 0.22f + 0.2f * hash(i + 7)), Offset(x, h), Offset(x + sw, h - bh), 1.2f * u)
            }
            if (meadow) for (i in 0 until 9) { // wildflowers
                val x = w * (0.05f + 0.9f * hash(i + 60)); val y = h * (0.93f + 0.05f * hash(i + 70))
                drawCircle(if (i % 2 == 0) Color(0xFFFDE68A) else Color(0xFFFBCFE8), 2.2f * u, Offset(x + sin(t + i) * 1.5f * u, y))
            }
            vignette(0.5f)
        }
        "celestial_nebula" -> {
            stars(Color.White, t, 70, u, 1f)
            for (k in 0 until 3) { // nebula clouds
                val cx = w * (0.2f + 0.3f * k) + sin(t * 0.07f + k) * w * 0.05f; val cy = h * (0.3f + 0.2f * hash(k + 1))
                drawCircle(Brush.radialGradient(listOf((if (k % 2 == 0) a1 else a2).copy(alpha = 0.16f), Color.Transparent), Offset(cx, cy), w * 0.35f), w * 0.35f, Offset(cx, cy))
            }
            // distant planet with ring
            val px = w * 0.86f; val py = h * 0.22f
            drawCircle(Brush.radialGradient(listOf(a2.copy(alpha = 0.7f), a1.copy(alpha = 0.15f)), Offset(px - 6f * u, py - 6f * u), 22f * u), 16f * u, Offset(px, py))
            drawOval(a2.copy(alpha = 0.45f), Offset(px - 28f * u, py - 4f * u), Size(56f * u, 8f * u), style = Stroke(1.2f * u))
            vignette(0.5f)
        }
        "imperial_phoenix" -> {
            // volcanic floor: lava glow, rising heat shimmer, dark crags
            val h0 = h * 0.86f
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, a1.copy(alpha = 0.30f + 0.2f * sub)), h0 - h * 0.1f, h), Offset(0f, h0 - h * 0.1f), Size(w, h - h0 + h * 0.1f))
            ridge(4, h * 0.95f, h * 0.10f, 2.0f, Color.Black.copy(alpha = 0.65f), t, 0.02f)
            for (i in 0 until 6) { // lava cracks
                val x = w * (0.1f + 0.8f * hash(i + 20)); val g = 0.5f + 0.5f * sin(t * 1.5f + i)
                drawLine(a2.copy(alpha = 0.45f * g), Offset(x, h), Offset(x + 18f * u * (hash(i) - 0.5f), h - 14f * u), 1.4f * u)
            }
            for (k in 0 until 4) { // heat shimmer columns
                val x = w * (0.15f + 0.22f * k)
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, a1.copy(alpha = 0.05f + 0.03f * sin(t + k))), 0f, h), Offset(x, 0f), Size(w * 0.08f, h))
            }
            vignette(0.55f)
        }
        "borealis_cathedral" -> {
            stars(Color.White, t, 40, u, 0.7f)
            // ice cathedral pillars + snowy ground
            for (k in 0 until 6) {
                val x = w * (0.05f + 0.18f * k); val ph = h * (0.45f + 0.25f * hash(k + 3))
                drawRect(Brush.verticalGradient(listOf(a1.copy(alpha = 0.0f), a1.copy(alpha = 0.10f)), h - ph, h), Offset(x, h - ph), Size(5f * u, ph))
            }
            ridge(6, h * 0.92f, h * 0.06f, 1.8f, Color(0xFFE0F2FE).copy(alpha = 0.10f), t, 0.0f)
            floorSheen(h * 0.88f, Color(0xFFBAE6FD), 0.12f)
            vignette(0.45f)
        }
        "stained_glass" -> {
            // leaded glass panes with coloured light
            val cols = listOf(a1, a2, Color(0xFFFBBF24), Color(0xFF34D399), Color(0xFFA78BFA))
            val gx = 6; val gy = 4
            for (ix in 0 until gx) for (iy in 0 until gy) {
                val c = cols[(ix * 3 + iy * 2) % cols.size]
                val al = 0.05f + 0.05f * (0.5f + 0.5f * sin(t * 0.6f + ix + iy * 1.3f))
                drawRect(c.copy(alpha = al), Offset(w * ix / gx, h * iy / gy), Size(w / gx, h / gy))
            }
            for (ix in 0..gx) drawLine(Color.Black.copy(alpha = 0.35f), Offset(w * ix / gx, 0f), Offset(w * ix / gx, h), 2f * u)
            for (iy in 0..gy) drawLine(Color.Black.copy(alpha = 0.35f), Offset(0f, h * iy / gy), Offset(w, h * iy / gy), 2f * u)
            shafts(Color.White, t, 2, 0.06f)
            vignette(0.5f)
        }
        "sakura_moonlight" -> {
            moon(w * 0.8f, h * 0.2f, 18f * u, Color(0xFFFEF3C7))
            stars(Color.White, t, 26, u, 0.5f)
            // far mountains, torii silhouette, branches
            ridge(8, h * 0.78f, h * 0.12f, 1.2f, Color(0xFF2A1840).copy(alpha = 0.7f), t, 0.0f)
            ridge(1, h * 0.90f, h * 0.07f, 2.0f, Color.Black.copy(alpha = 0.4f), t, 0.0f)
            val tx = w * 0.14f; val tb = h * 0.93f; val th = h * 0.34f
            val torii = Color(0xFF7F1D1D).copy(alpha = 0.55f)
            drawLine(torii, Offset(tx - 16f * u, tb), Offset(tx - 16f * u, tb - th), 3f * u)
            drawLine(torii, Offset(tx + 16f * u, tb), Offset(tx + 16f * u, tb - th), 3f * u)
            drawLine(torii, Offset(tx - 24f * u, tb - th), Offset(tx + 24f * u, tb - th), 3.4f * u)
            drawLine(torii, Offset(tx - 19f * u, tb - th * 0.72f), Offset(tx + 19f * u, tb - th * 0.72f), 2.2f * u)
            // blossom branch top-right
            val br = Color(0xFF3B1F2B).copy(alpha = 0.8f)
            drawLine(br, Offset(w, h * 0.06f), Offset(w * 0.72f, h * 0.15f), 3f * u)
            for (i in 0 until 10) {
                val f = i / 10f; val x = w - w * 0.28f * f; val y = h * 0.06f + h * 0.09f * f
                drawCircle(Color(0xFFF9A8D4).copy(alpha = 0.55f), (3f + 2f * hash(i)) * u, Offset(x, y + sin(t + i) * 1.2f * u))
            }
            floorSheen(h * 0.9f, Color(0xFFF9A8D4), 0.08f) // fallen petals sheen
            vignette(0.5f)
        }
        "sumie_zen" -> {
            // rice paper: fibres, ink-wash mountains, red seal, raked sand
            for (i in 0 until 60) {
                val x = hash(i + 1) * w; val y = hash(i + 2) * h
                drawLine(Color(0xFF7C6F57).copy(alpha = 0.06f), Offset(x, y), Offset(x + 10f * u * hash(i + 3), y + 3f * u * (hash(i + 4) - 0.5f)), 0.8f * u)
            }
            ridge(12, h * 0.70f, h * 0.14f, 1.1f, Color(0xFF1E293B).copy(alpha = 0.10f), t, 0f)
            ridge(14, h * 0.82f, h * 0.10f, 1.6f, Color(0xFF1E293B).copy(alpha = 0.16f), t, 0f)
            for (k in 0 until 8) { // raked sand lines
                val y = h * (0.9f + 0.012f * k)
                drawLine(Color(0xFF1E293B).copy(alpha = 0.06f), Offset(0f, y), Offset(w, y + sin(k.toFloat()) * 3f * u), 1f * u)
            }
            drawCircle(Color(0xFFB91C1C).copy(alpha = 0.75f), 11f * u, Offset(w * 0.9f, h * 0.14f))
            drawCircle(Color(0xFFECEAE4).copy(alpha = 0.5f), 4f * u, Offset(w * 0.9f, h * 0.14f))
            vignette(0.14f, Color(0xFF7C6F57))
        }
        "holographic_opal" -> {
            // iridescent diffraction bands + faceted shards
            for (k in 0 until 5) {
                val y = h * (0.15f + 0.18f * k) + sin(t * 0.3f + k) * h * 0.03f
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, (if (k % 2 == 0) a1 else a2).copy(alpha = 0.07f), Color.Transparent)), Offset(0f, y), Size(w, h * 0.10f))
            }
            for (i in 0 until 7) {
                val cx = w * hash(i + 80); val cy = h * hash(i + 90); val r = (18f + 28f * hash(i + 95)) * u
                val p = Path().apply { moveTo(cx, cy - r); lineTo(cx + r * 0.7f, cy + r * 0.5f); lineTo(cx - r * 0.7f, cy + r * 0.5f); close() }
                drawPath(p, Color.White.copy(alpha = 0.03f + 0.03f * abs(sin(t * 0.5f + i))))
                drawPath(p, a2.copy(alpha = 0.10f), style = Stroke(0.8f * u))
            }
            vignette(0.4f)
        }
        "cyber_katana" -> {
            // neon city skyline + perspective grid floor + wet reflection
            val h0 = h * 0.66f
            val bl = Color(0xFF0A0614)
            var x = 0f; var i = 0
            while (x < w) {
                val bw = (16f + 30f * hash(i + 400)) * u; val bh = h * (0.12f + 0.38f * hash(i + 410))
                drawRect(bl.copy(alpha = 0.85f), Offset(x, h0 - bh), Size(bw, bh))
                for (r in 0 until (bh / (9f * u)).toInt()) for (c in 0 until (bw / (7f * u)).toInt()) {
                    if (hash(i * 97 + r * 13 + c) > 0.62f) {
                        val blink = if (hash(i + r + c) > 0.97f) abs(sin(t * 3f + i)) else 1f
                        drawRect((if (hash(r + c) > 0.5f) a1 else a2).copy(alpha = 0.55f * blink), Offset(x + 2f * u + c * 7f * u, h0 - bh + 3f * u + r * 9f * u), Size(3f * u, 4f * u))
                    }
                }
                x += bw + 2f * u; i++
            }
            perspectiveFloor(a1, t, u, 0.66f)
            drawLine(a2.copy(alpha = 0.35f), Offset(0f, h0), Offset(w, h0), 2.5f * u)
            vignette(0.5f)
        }
        "kyoto_lofi" -> {
            // night street: rooftops, lantern glow, wet pavement reflections
            val h0 = h * 0.8f
            ridge(21, h * 0.62f, h * 0.05f, 4f, Color(0xFF0B0F16).copy(alpha = 0.8f), t, 0f)
            for (k in 0 until 4) { // lit windows
                val x = w * (0.1f + 0.22f * k); val y = h * 0.5f + hash(k) * h * 0.1f
                drawRect(a2.copy(alpha = 0.22f + 0.1f * sin(t * 0.4f + k)), Offset(x, y), Size(14f * u, 18f * u))
                drawCircle(Brush.radialGradient(listOf(a2.copy(alpha = 0.18f), Color.Transparent), Offset(x + 7f * u, y + 9f * u), 40f * u), 40f * u, Offset(x + 7f * u, y + 9f * u))
            }
            floorSheen(h0, a1, 0.12f)
            for (k in 0 until 5) { // puddle reflections
                val x = w * (0.1f + 0.2f * k); val y = h * (0.88f + 0.02f * (k % 2))
                drawOval(a2.copy(alpha = 0.10f), Offset(x, y), Size(60f * u, 6f * u))
                drawOval(a1.copy(alpha = 0.10f + 0.05f * sin(t * 2f + k)), Offset(x + 10f * u, y + 1f * u), Size(30f * u, 3f * u), style = Stroke(0.8f * u))
            }
            vignette(0.5f)
        }
        "warm_tube" -> {
            // wood grain + warm tube glow from below + cloth grille
            for (k in 0 until 18) {
                val y = h * k / 18f
                drawLine(Color(0xFF3B2314).copy(alpha = 0.18f), Offset(0f, y), Offset(w, y + sin(k.toFloat() * 2.1f) * 4f * u), (1f + hash(k)) * u)
            }
            val g = 0.55f + 0.25f * sin(t * 1.3f) + 0.4f * sub
            for (k in 0 until 3) {
                val cx = w * (0.2f + 0.3f * k)
                drawCircle(Brush.radialGradient(listOf(a1.copy(alpha = 0.22f * g), Color.Transparent), Offset(cx, h * 1.02f), w * 0.3f), w * 0.3f, Offset(cx, h * 1.02f))
                drawLine(a2.copy(alpha = 0.18f * g), Offset(cx, h), Offset(cx, h * 0.86f), 3f * u)
            }
            vignette(0.6f, Color(0xFF1A0E06))
        }
        else -> vignette(0.4f)
    }
    // universal fine film grain / dust sparkle for depth
    if (!skin.light) for (i in 0 until 14) {
        val x = (hash(i + 700) + t * 0.004f * (1 + hash(i))) % 1f
        drawCircle(Color.White.copy(alpha = 0.05f * abs(sin(t * 0.7f + i))), 0.9f * u, Offset(x * w, hash(i + 710) * h))
    }
    @Suppress("UNUSED_VARIABLE") val unused = PI.toFloat() + cos(0f)
}
