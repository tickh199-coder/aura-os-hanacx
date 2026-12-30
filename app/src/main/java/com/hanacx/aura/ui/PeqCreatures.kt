package com.hanacx.aura.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import com.hanacx.aura.creatures.drawJapaneseCreature
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Vector creatures for the True PEQ stage. Long bodies (koi, whale, dragon) are built from the live spine: a tapered body polygon with
 * dorsal/ventral shading, fins that follow the swim wave, scales and a lit eye. Everything else is drawn in a local design space
 * (about +-24 units) with gradients, rim light and layered translucent parts instead of flat blobs.
 */

private val Ink = Color(0xFF0B0A10)
private val Cream = Color(0xFFFFF6E8)

private fun mix(a: Color, b: Color, f: Float) = lerp(a, b, f.coerceIn(0f, 1f))

/** Chaikin corner cutting: turns a coarse polygon into a smooth outline. */
private fun smooth(p: List<Offset>, rounds: Int = 2): List<Offset> {
    var q = p
    repeat(rounds) {
        val o = ArrayList<Offset>(q.size * 2 + 2)
        o.add(q.first())
        for (i in 0 until q.size - 1) { o.add(q[i] * 0.75f + q[i + 1] * 0.25f); o.add(q[i] * 0.25f + q[i + 1] * 0.75f) }
        o.add(q.last()); q = o
    }
    return q
}

private fun poly(p: List<Offset>, close: Boolean = true) = Path().apply {
    moveTo(p[0].x, p[0].y); for (i in 1 until p.size) lineTo(p[i].x, p[i].y); if (close) close()
}

private class BodyGeo(val up: List<Offset>, val dn: List<Offset>, val c: List<Offset>, val nUp: List<Offset>)

/** Edges of a tapered body along the spine (index 0 = head). "Up" is always the screen-upper side so shading stays dorsal. */
private fun buildBody(sx: FloatArray, sy: FloatArray, n: Int, wf: (Float) -> Float): BodyGeo {
    val up = ArrayList<Offset>(n); val dn = ArrayList<Offset>(n); val c = ArrayList<Offset>(n); val nu = ArrayList<Offset>(n)
    for (i in 0 until n) {
        val a = max(0, i - 1); val b = min(n - 1, i + 1)
        var tx = sx[a] - sx[b]; var ty = sy[a] - sy[b]
        val d = max(0.0001f, hypot(tx, ty)); tx /= d; ty /= d
        var nx = -ty; var ny = tx
        if (ny > 0f) { nx = -nx; ny = -ny }
        val w = wf(i / (n - 1f))
        up.add(Offset(sx[i] + nx * w, sy[i] + ny * w)); dn.add(Offset(sx[i] - nx * w, sy[i] - ny * w))
        c.add(Offset(sx[i], sy[i])); nu.add(Offset(nx, ny))
    }
    return BodyGeo(up, dn, c, nu)
}

private fun DrawScope.eye(p: Offset, r: Float, iris: Color, lookX: Float = 0.25f) {
    drawCircle(Ink.copy(alpha = 0.85f), r * 1.25f, p)
    drawCircle(Brush.radialGradient(listOf(mix(iris, Color.White, 0.35f), iris), p, r), r, p)
    drawCircle(Ink, r * 0.55f, p + Offset(r * lookX, 0f))
    drawCircle(Color.White.copy(alpha = 0.95f), r * 0.3f, p + Offset(r * 0.35f, -r * 0.38f))
    drawCircle(Color.White.copy(alpha = 0.55f), r * 0.14f, p + Offset(-r * 0.3f, r * 0.3f))
}

// ======================================================================================================== fish

private fun DrawScope.drawFish(sx: FloatArray, sy: FloatArray, whale: Boolean, c1: Color, c2: Color, t: Float, sub: Float) {
    val n = 18
    val k = max(0.5f, hypot(sx[0] - sx[1], sy[0] - sy[1]) / 9f)    // everything below was designed for a 9 px segment
    val big = if (whale) 1.3f else 1f
    val wf: (Float) -> Float = if (whale) {
        { f -> k * big * (1.5f + 15f * max(0f, sin(PI.toFloat() * min(1f, (f + 0.02f)).pow(0.7f))).pow(0.8f) * (1f - 0.78f * f.pow(1.6f))) }
    } else {
        { f -> k * (1.2f + 17f * max(0f, sin(PI.toFloat() * min(1f, (f + 0.03f)).pow(0.62f))).pow(0.85f) * (1f - 0.6f * f.pow(1.4f))) }
    }
    val g = buildBody(sx, sy, n, wf)
    val head = Offset(sx[0] + (sx[0] - sx[1]) * (if (whale) 1.2f else 1f), sy[0] + (sy[0] - sy[1]) * (if (whale) 1.2f else 1f))
    val back = if (whale) mix(c1, Ink, 0.5f) else c1
    val belly = if (whale) mix(c1, Color.White, 0.6f) else mix(Cream, c1, 0.08f)
    val finC = if (whale) mix(c1, Color.White, 0.25f) else c2

    // soft glow under the body
    drawPath(poly(smooth(listOf(head) + g.up) + smooth(g.dn.reversed() + head)), Brush.radialGradient(listOf(back.copy(alpha = 0.22f), Color.Transparent), g.c[5], 150f * k), alpha = 1f)

    // tail: koi = two fanned lobes with rays, whale = broad crescent flukes
    val tx = sx[n - 1]; val ty = sy[n - 1]
    var dx = sx[n - 1] - sx[n - 4]; var dy = sy[n - 1] - sy[n - 4]
    val dl = max(0.001f, hypot(dx, dy)); dx /= dl; dy /= dl
    val base = atan2(dy, dx); val swing = sin(t * 5f - 17f * 0.55f) * 0.35f
    val lobe = (if (whale) 46f else 34f) * k
    for (s in intArrayOf(1, -1)) {
        val a0 = base + s * (if (whale) 0.62f else 0.42f) + swing
        val tip = Offset(tx + cos(a0) * lobe, ty + sin(a0) * lobe)
        val mid = Offset(tx + cos(a0 - s * 0.35f) * lobe * 0.65f + dx * 10f * k, ty + sin(a0 - s * 0.35f) * lobe * 0.65f + dy * 10f * k)
        val rear = Offset(tx + cos(a0 + s * 0.2f) * lobe * 0.78f + dx * 4f * k, ty + sin(a0 + s * 0.2f) * lobe * 0.78f + dy * 4f * k)
        val outline = smooth(listOf(Offset(tx, ty), mid, tip, rear, Offset(tx + dx * 8f * k, ty + dy * 8f * k)))
        drawPath(poly(outline), Brush.linearGradient(listOf(finC.copy(alpha = 0.78f), finC.copy(alpha = 0.18f)), Offset(tx, ty), tip))
        for (r in -2..2) {
            val aa = a0 + s * r * 0.075f
            drawLine(Color.White.copy(alpha = 0.3f), Offset(tx, ty), Offset(tx + cos(aa) * lobe * 0.92f, ty + sin(aa) * lobe * 0.92f), 0.9f)
        }
    }
    // dorsal fin
    val dor = ArrayList<Offset>(); dor.add(g.c[4])
    for (i in 4..10) {
        val h = (if (whale) 4f else 9f) * k * sin(PI.toFloat() * (i - 4) / 7f) + k
        dor.add(g.up[i] + g.nUp[i] * h)
    }
    dor.add(g.c[10])
    drawPath(poly(smooth(dor)), Brush.verticalGradient(listOf(finC.copy(alpha = 0.7f), finC.copy(alpha = 0.12f)), dor[3].y - 10f * k, g.c[7].y + 4f * k))

    // body: belly first, then the darker back over the upper half
    val outline = smooth(listOf(head) + g.up) + smooth(g.dn.reversed() + head)
    drawPath(poly(outline), belly)
    drawPath(poly(smooth(listOf(head) + g.up) + g.c.reversed()), back.copy(alpha = 0.94f))
    // specular streak along the back + lateral line
    drawPath(poly(smooth(g.up.subList(1, 13), 2), close = false), Color.White.copy(alpha = 0.28f), style = Stroke(1.6f * k, cap = StrokeCap.Round))
    drawPath(poly(smooth(g.c.subList(1, 15), 2), close = false), Color.White.copy(alpha = 0.14f), style = Stroke(0.8f * k))

    if (whale) {
        for (i in 3..11) {   // ventral pleats
            val p0 = g.dn[i]; val p1 = g.dn[i] + (g.c[i] - g.dn[i]) * 0.55f
            drawLine(back.copy(alpha = 0.22f), p0, p1, 0.9f * k)
        }
        for (j in 0 until 14) {   // star speckles on the back
            val i = 1 + (j * 5) % 14
            val tw = 0.5f + 0.5f * sin(t * 2f + j * 1.7f)
            val p = mix2(g.up[i], g.c[i], 0.25f + (j % 3) * 0.12f)
            drawCircle(Color.White.copy(alpha = 0.25f + 0.55f * tw), (0.8f + (j % 2)) * k, p)
        }
    } else {
        // koi patches (sit across the back) and scales
        val patch = listOf(Triple(0.30f, 8f, Cream), Triple(0.50f, 7f, Ink), Triple(0.68f, 5f, Cream))
        for ((f, r, col) in patch) {
            val i = (f * (n - 1)).toInt()
            drawCircle(col.copy(alpha = 0.72f), r * k, mix2(g.up[i], g.c[i], 0.4f))
        }
        var i = 3
        while (i < 15) {
            for (off in floatArrayOf(0.35f, -0.3f)) {
                val p = g.c[i] + (g.up[i] - g.c[i]) * off
                drawArc(Color.White.copy(alpha = 0.26f), 100f, 160f, false, Offset(p.x - 3.4f * k, p.y - 3.4f * k), Size(6.8f * k, 6.8f * k), style = Stroke(0.8f * k))
            }
            i += 2
        }
    }
    // pectoral fin
    val pp = g.dn[4]; val fl = sin(t * 6f) * 5f * k
    drawPath(poly(smooth(listOf(pp, pp + Offset(-10f * k, -9f * k + fl), pp + Offset(-22f * k, -6f * k + fl), pp + Offset(-8f * k, 1f * k)))), finC.copy(alpha = 0.55f))
    // gill, eye, barbels
    drawArc(Ink.copy(alpha = 0.35f), 100f, 160f, false, Offset(g.c[3].x - 6f * k, g.c[3].y - 11f * k), Size(12f * k, 22f * k), style = Stroke(1f * k))
    val ep = mix2(g.up[1], g.c[1], 0.45f)
    eye(ep, (if (whale) 2.2f else 3.1f) * k, Color(0xFFF6D77A))
    if (!whale) {
        val m = Offset(head.x, head.y)
        drawLine(c2.copy(alpha = 0.8f), m, m + Offset(-(sx[1] - sx[0]) / 9f * 8f, 5f * k + sin(t * 4f) * 2f * k), 0.9f * k, StrokeCap.Round)
    }
    if (sub > 0.5f && !whale) drawCircle(c1.copy(alpha = 0.10f * sub), 40f * k, g.c[6])
}

private fun mix2(a: Offset, b: Offset, f: Float) = a + (b - a) * f

// ======================================================================================================== dragon

private fun DrawScope.drawDragon(sx: FloatArray, sy: FloatArray, a: Float, c1: Color, c2: Color, t: Float, sub: Float) {
    val n = 18
    val k = max(0.5f, hypot(sx[0] - sx[1], sy[0] - sy[1]) / 9f)
    val wf: (Float) -> Float = { f -> k * (1.2f + 6.4f * sin(PI.toFloat() * min(1f, f * 0.96f + 0.1f).pow(0.9f)) * (1f - 0.8f * f.pow(1.3f))) }
    val g = buildBody(sx, sy, n, wf)
    val scl = mix(c1, Ink, 0.25f); val bellyC = mix(c1, Cream, 0.7f)

    // aura
    for (i in intArrayOf(2, 6, 10, 14)) drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = 0.14f), Color.Transparent), g.c[i], 26f * k), 26f * k, g.c[i])
    // mane / dorsal spines
    for (i in 1..13) {
        val h = (5.5f - i * 0.25f) * k * (1f + 0.25f * sin(t * 3f - i * 0.7f))
        val p0 = g.up[i]; val p1 = g.up[i + 1]
        val tip = (p0 + p1) * 0.5f + g.nUp[i] * h - Offset(0f, 0f)
        drawPath(poly(listOf(p0, tip + Offset(-(sx[i + 1] - sx[i]) * 0.2f, 0f), p1)), c2.copy(alpha = 0.85f))
    }
    // legs (two pairs) with claws
    for (i in intArrayOf(4, 11)) {
        val sw = sin(t * 4f + i) * 2.5f * k
        val root = g.dn[i]
        val knee = root + Offset(-3f * k + sw, 6f * k)
        val foot = knee + Offset(2f * k - sw * 0.6f, 5f * k)
        drawPath(Path().apply { moveTo(root.x, root.y); lineTo(knee.x, knee.y); lineTo(foot.x, foot.y) }, scl, style = Stroke(2f * k, cap = StrokeCap.Round))
        for (c in -1..1) drawLine(Cream.copy(alpha = 0.9f), foot, foot + Offset(c * 1.8f * k, 2.4f * k), 0.8f * k, StrokeCap.Round)
    }
    // body + belly plates
    val head = Offset(sx[0] + (sx[0] - sx[1]) * 1.6f, sy[0] + (sy[0] - sy[1]) * 1.6f)
    val outline = smooth(listOf(head) + g.up) + smooth(g.dn.reversed() + head)
    drawPath(poly(outline), bellyC)
    drawPath(poly(smooth(listOf(head) + g.up) + g.c.reversed()), Brush.linearGradient(listOf(scl, c1), g.c[0], g.c[n - 1]), alpha = 0.97f)
    // scales
    for (i in 1 until n - 1) {
        for (j in 0..1) {
            val p = mix2(g.c[i], g.up[i], 0.2f + j * 0.5f)
            drawArc(Color.White.copy(alpha = 0.22f), 20f, 140f, false, Offset(p.x - 2.6f * k, p.y - 2.6f * k), Size(5.2f * k, 5.2f * k), style = Stroke(0.7f * k))
        }
    }
    for (i in 1 until n - 1) drawLine(Cream.copy(alpha = 0.25f), g.dn[i], mix2(g.dn[i], g.c[i], 0.5f), 0.7f * k)
    // tail tuft
    val tx = sx[n - 1]; val ty = sy[n - 1]; val ta = atan2(sy[n - 1] - sy[n - 3], sx[n - 1] - sx[n - 3])
    for (j in -2..2) {
        val aa = ta + j * 0.28f + sin(t * 3f + j) * 0.12f
        val p = Path().apply { moveTo(tx, ty); quadraticTo(tx + cos(aa) * 10f * k, ty + sin(aa) * 10f * k, tx + cos(aa + 0.25f) * 22f * k, ty + sin(aa + 0.25f) * 22f * k) }
        drawPath(p, c2.copy(alpha = 0.7f), style = Stroke(1.6f * k, cap = StrokeCap.Round))
    }
    // head: snout, jaw, horns, whiskers, eye
    withTransform({ translate(sx[0], sy[0]); rotate(a * 180f / PI.toFloat(), Offset.Zero); scale(k, k, Offset.Zero) }) {
        val flipUp = if (cos(a) < 0f) -1f else 1f   // keep the head upright when swimming left
        scale(1f, flipUp, Offset.Zero) {
            drawPath(poly(smooth(listOf(Offset(-5f, -5f), Offset(3f, -6.5f), Offset(11f, -3.5f), Offset(15f, -1f), Offset(11f, 2.5f), Offset(3f, 4.5f), Offset(-5f, 5.5f)))),
                Brush.linearGradient(listOf(c1, scl), Offset(-5f, -6f), Offset(14f, 4f)))
            drawPath(poly(smooth(listOf(Offset(2f, 3.5f), Offset(10f, 2.5f), Offset(14f, 0.5f), Offset(10f, 4.8f), Offset(2f, 6f)))), bellyC.copy(alpha = 0.9f))
            for (s in intArrayOf(-1, 1)) {   // antlers
                val q = Path().apply { moveTo(-1f, s * -5f); quadraticTo(-6f, s * -10f, -11f, s * -9f); moveTo(-6f, s * -9f); lineTo(-8f, s * -13f) }
                if (s == -1) drawPath(q, c2, style = Stroke(1.5f, cap = StrokeCap.Round))
            }
            val wv = sin(t * 3.2f) * 3f
            for (s in intArrayOf(-1, 1)) {   // whiskers
                val q = Path().apply { moveTo(13f, s * 0.5f); cubicTo(18f, s * 4f + wv, 24f, s * 2f - wv, 30f, s * 8f + wv) }
                drawPath(q, Cream.copy(alpha = 0.85f), style = Stroke(0.9f, cap = StrokeCap.Round))
            }
            drawCircle(Ink, 0.9f, Offset(14f, -0.5f)); drawCircle(Ink, 0.9f, Offset(14f, 1f))
            eye(Offset(5.2f, -2.1f), 2.1f, Color(0xFFFFD25A), 0.4f)
        }
    }
    // pearl
    val pr0 = (4.2f + sub * 2f) * k; val pyy = sin(t * 4f) * 5f * k
    val pc = head + Offset(cos(a) * 22f * k, sin(a) * 22f * k + pyy)
    drawCircle(Brush.radialGradient(listOf(c2.copy(alpha = 0.5f), Color.Transparent), pc, pr0 * 3.2f), pr0 * 3.2f, pc)
    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFFFF0C8), c2), pc - Offset(pr0 * 0.3f, pr0 * 0.3f), pr0 * 1.4f), pr0, pc)
}

// ======================================================================================================== birds & butterfly

private fun DrawScope.drawWingFan(root: Offset, ang: Float, len: Float, wid: Float, c: Color, feathers: Int, alpha: Float) {
    // layered feathers fanned from the root: long outer ones first so the short covert feathers sit on top
    for (f in 0 until feathers) {
        val fr = f / (feathers - 1f)
        val a = ang + (fr - 0.5f) * 0.9f
        val l = len * (1f - 0.35f * abs(fr - 0.35f))
        val tip = root + Offset(cos(a) * l, sin(a) * l)
        val nrm = Offset(-sin(a), cos(a)) * wid
        val p = Path().apply { moveTo(root.x, root.y); quadraticTo((root.x + tip.x) / 2f + nrm.x, (root.y + tip.y) / 2f + nrm.y, tip.x, tip.y); quadraticTo((root.x + tip.x) / 2f - nrm.x * 0.5f, (root.y + tip.y) / 2f - nrm.y * 0.5f, root.x, root.y) }
        drawPath(p, mix(c, Color.White, fr * 0.25f).copy(alpha = alpha))
    }
}

private fun DrawScope.drawHummingbird(c1: Color, c2: Color, t: Float) {
    val flap = sin(t * 30f)
    // wing-beat blur: three ghost positions
    for (g in 0..2) {
        val fl = sin(t * 30f - g * 0.5f)
        for (s in intArrayOf(-1, 1)) {
            withTransform({ translate(-1f, -3f); rotate(s * (-35f + fl * 40f), Offset.Zero) }) {
                drawWingFan(Offset.Zero, -PI.toFloat() / 2f * s.toFloat() - 0.2f * s, 22f, 4.5f, c1, 7, 0.16f + 0.1f * (2 - g))
            }
        }
    }
    // tail
    for (i in -2..2) {
        val a = PI.toFloat() + i * 0.14f
        drawPath(Path().apply { moveTo(-8f, 1f); lineTo(-8f + cos(a) * 17f, 1f + sin(a) * 17f); lineTo(-8f + cos(a + 0.12f) * 15f, 1f + sin(a + 0.12f) * 15f); close() }, mix(c1, Ink, 0.45f).copy(alpha = 0.9f))
    }
    // body
    drawOval(Brush.linearGradient(listOf(mix(c1, Color.White, 0.2f), mix(c1, Ink, 0.5f)), Offset(0f, -6f), Offset(0f, 7f)), Offset(-11f, -5.2f), Size(21f, 10.5f))
    drawOval(Brush.radialGradient(listOf(c2, c2.copy(alpha = 0.2f)), Offset(6f, 1.5f), 6f), Offset(2.5f, -1f), Size(8f, 6f))   // throat gorget
    drawCircle(Brush.radialGradient(listOf(mix(c1, Color.White, 0.3f), mix(c1, Ink, 0.4f)), Offset(10.5f, -1f), 5f), 4.6f, Offset(11f, -1f))
    drawLine(Ink.copy(alpha = 0.9f), Offset(14.5f, -0.5f), Offset(30f, 0.5f), 1.1f, StrokeCap.Round)   // beak
    eye(Offset(12.5f, -2.2f), 1.3f, Ink)
    drawCircle(Color.White.copy(alpha = 0.7f), 0.5f, Offset(12.9f, -2.7f))
}

private fun DrawScope.drawButterfly(c1: Color, c2: Color, t: Float, sub: Float) {
    val flap = 0.28f + 0.72f * abs(sin(t * 6f))
    for (s in intArrayOf(1, -1)) {
        scale(s.toFloat(), 1f, Offset.Zero) {
            withTransform({ scale(flap, 1f, Offset.Zero) }) {
                val up = Path().apply { moveTo(0f, -1f); cubicTo(6f, -26f, 30f, -28f, 27f, -8f); cubicTo(25f, -2f, 12f, 0f, 0f, 0f); close() }
                val lo = Path().apply { moveTo(0f, 1f); cubicTo(14f, 3f, 26f, 8f, 20f, 21f); cubicTo(14f, 27f, 4f, 18f, 0f, 3f); close() }
                drawPath(lo, Brush.radialGradient(listOf(c2, mix(c2, Ink, 0.45f)), Offset(8f, 10f), 20f), alpha = 0.92f)
                drawPath(up, Brush.radialGradient(listOf(mix(c1, Color.White, 0.25f), mix(c1, Ink, 0.5f)), Offset(10f, -10f), 28f), alpha = 0.94f)
                drawPath(up, Ink.copy(alpha = 0.7f), style = Stroke(1f)); drawPath(lo, Ink.copy(alpha = 0.7f), style = Stroke(1f))
                for (v in 0..3) drawLine(Ink.copy(alpha = 0.22f), Offset(1f, -1f), Offset(26f * cos(-0.2f - v * 0.28f), 24f * sin(-0.2f - v * 0.28f) - 1f), 0.6f)
                drawCircle(Cream.copy(alpha = 0.9f), 2.6f, Offset(21f, -12f)); drawCircle(Cream.copy(alpha = 0.8f), 1.7f, Offset(15f, -19f))
                drawCircle(Cream.copy(alpha = 0.85f), 2f, Offset(15f, 14f))
            }
        }
    }
    drawRoundRect(Brush.verticalGradient(listOf(Ink, mix(c1, Ink, 0.6f))), Offset(-1.6f, -9f), Size(3.2f, 20f), CornerRadius(1.6f))
    drawCircle(Ink, 2.6f, Offset(0f, -10f))
    for (s in intArrayOf(-1, 1)) {
        drawPath(Path().apply { moveTo(s * 0.8f, -11f); quadraticTo(s * 6f, -20f + sin(t * 4f) * 1.5f, s * 10f, -22f) }, Ink, style = Stroke(0.8f, cap = StrokeCap.Round))
        drawCircle(Ink, 1f, Offset(s * 10f, -22f))
    }
    if (sub > 0.4f) drawCircle(c1.copy(alpha = 0.08f * sub), 30f, Offset(0f, 0f))
}

private fun DrawScope.drawPhoenix(sx: FloatArray, sy: FloatArray, c1: Color, c2: Color, t: Float, sub: Float, k: Float) {
    // flowing tail plumes follow the trail
    for (j in 0 until 5) {
        val p = Path().apply {
            moveTo(sx[1], sy[1])
            for (i in 2 until 18) {
                val ph = sin(t * 3f - i * 0.5f + j) * (1.2f + j * 0.5f) * k
                lineTo(sx[i] + ph * 0.6f, sy[i] + ph + (j - 2) * 2.2f * k * (i / 17f))
            }
        }
        drawPath(p, (if (j % 2 == 0) c1 else c2).copy(alpha = 0.5f - j * 0.05f), style = Stroke((3.2f - j * 0.4f) * k, cap = StrokeCap.Round))
    }
    withTransform({ translate(sx[0], sy[0]) }) {
        scale(1.15f, 1.15f, Offset.Zero) {
            val flap = sin(t * 8f)
            for (s in intArrayOf(-1, 1)) {
                withTransform({ rotate(s * (-20f + flap * 34f), Offset.Zero) }) {
                    drawWingFan(Offset(-2f, 0f), -PI.toFloat() / 2f * s, 30f, 6.5f, c1, 9, 0.62f)
                    drawWingFan(Offset(-2f, 0f), -PI.toFloat() / 2f * s, 20f, 5f, c2, 7, 0.7f)
                }
            }
            drawOval(Brush.horizontalGradient(listOf(c2, mix(c1, Ink, 0.2f)), -12f, 12f), Offset(-12f, -5.8f), Size(24f, 11.6f))
            drawCircle(Brush.radialGradient(listOf(mix(c2, Color.White, 0.3f), c1), Offset(12f, -1f), 6f), 5.2f, Offset(12f, -1f))
            for (i in 0..2) drawPath(Path().apply { moveTo(10f - i * 2f, -5.5f); quadraticTo(6f - i * 4f, -15f - i * 2f, 1f - i * 4f, -13f - i * 3f) }, c2, style = Stroke(1.6f, cap = StrokeCap.Round))   // crest
            drawPath(poly(listOf(Offset(16.5f, -2f), Offset(23f, 0f), Offset(16.5f, 1.6f))), Color(0xFFFFC857))
            eye(Offset(13.5f, -2.4f), 1.3f, Color(0xFFFFE08A))
        }
    }
    drawCircle(Brush.radialGradient(listOf(c2.copy(alpha = 0.22f + 0.12f * sub), Color.Transparent), Offset(sx[0], sy[0]), 46f * k), 46f * k, Offset(sx[0], sy[0]))
}

// ======================================================================================================== land & sea

private fun DrawScope.drawFox(c1: Color, c2: Color, t: Float) {
    val fur = Color(0xFFE8751A).let { mix(it, c1, 0.25f) }
    val white = Cream; val dark = Color(0xFF2A1A12)
    // nine tails, fanned and swaying; each is a tapered plume with a pale tip
    for (kk in 0 until 9) {
        val ang = -2.55f + (kk / 8f) * 1.75f + sin(t * 2.2f + kk * 0.6f) * 0.12f
        val cx = cos(ang); val cy = sin(ang); val nx = -cy; val ny = cx
        val L = 34f - abs(kk - 4f) * 1.6f
        val base = Offset(-5f, 2f)
        val tip = base + Offset(cx * L, cy * L)
        val mid1 = base + Offset(cx * L * 0.45f + nx * 5.5f, cy * L * 0.45f + ny * 5.5f)
        val mid2 = base + Offset(cx * L * 0.45f - nx * 5.5f, cy * L * 0.45f - ny * 5.5f)
        val p = Path().apply { moveTo(base.x, base.y); quadraticTo(mid1.x, mid1.y, tip.x, tip.y); quadraticTo(mid2.x, mid2.y, base.x, base.y) }
        drawPath(p, Brush.linearGradient(listOf(mix(fur, Ink, 0.15f), fur, white), base, tip), alpha = 0.95f)
        drawPath(p, Ink.copy(alpha = 0.18f), style = Stroke(0.6f))
    }
    // legs (trotting)
    val gait = sin(t * 7f)
    for ((lx, ph, shade) in listOf(Triple(-6f, 0f, 0.35f), Triple(4f, 1.6f, 0.2f), Triple(-3f, 3.1f, 0f), Triple(7f, 4.7f, 0f))) {
        val sw = sin(t * 7f + ph) * 3.2f
        drawPath(Path().apply { moveTo(lx, 7f); lineTo(lx + sw * 0.4f, 13f); lineTo(lx + sw, 17.5f) }, mix(dark, fur, shade), style = Stroke(2.6f, cap = StrokeCap.Round))
    }
    // body
    drawOval(Brush.verticalGradient(listOf(mix(fur, Color.White, 0.12f), fur, mix(white, fur, 0.3f)), -7f, 9f), Offset(-12f, -7f), Size(25f, 15f))
    drawOval(white.copy(alpha = 0.9f), Offset(2f, 1f), Size(11f, 6.5f))   // chest
    // head
    withTransform({ translate(12f, -4f + gait * 0.4f) }) {
        drawPath(poly(smooth(listOf(Offset(-5f, -5f), Offset(2f, -6f), Offset(9f, -1.5f), Offset(14f, 1.5f), Offset(8f, 4.5f), Offset(-1f, 6f), Offset(-6f, 3f)))), Brush.linearGradient(listOf(fur, mix(fur, Color.White, 0.18f)), Offset(-5f, -6f), Offset(12f, 5f)))
        drawPath(poly(smooth(listOf(Offset(1f, 3f), Offset(8f, 2f), Offset(13f, 2f), Offset(8f, 5.5f), Offset(0f, 5.5f)))), white)
        drawCircle(Ink, 1.5f, Offset(13.6f, 1.2f))
        for (s in intArrayOf(0, 1)) {
            val ox = -2f + s * 4.6f
            drawPath(poly(listOf(Offset(ox, -4.5f), Offset(ox + 1.2f, -14f), Offset(ox + 5.2f, -5f))), fur)
            drawPath(poly(listOf(Offset(ox + 0.9f, -5.2f), Offset(ox + 1.4f, -11f), Offset(ox + 3.8f, -5.4f))), Color(0xFFFFB3A0).copy(alpha = 0.8f))
            drawPath(poly(listOf(Offset(ox + 0.9f, -9.5f), Offset(ox + 1.2f, -14f), Offset(ox + 2.8f, -9.5f))), dark)
        }
        eye(Offset(6.8f, -1.4f), 1.35f, Color(0xFFFFB347), 0.5f)
    }
}

private fun DrawScope.drawCat(c1: Color, c2: Color, t: Float) {
    val fur = mix(c1, Color(0xFF8A8F9C), 0.35f); val dark = mix(fur, Ink, 0.5f)
    val blink = if (((t * 0.9f) % 5f) > 4.8f) 0.15f else 1f
    // headphone band + cups behind the ears
    drawArc(c2, 192f, 156f, false, Offset(-15f, -17f), Size(30f, 30f), style = Stroke(2.8f, cap = StrokeCap.Round))
    drawArc(Color.White.copy(alpha = 0.35f), 200f, 60f, false, Offset(-15f, -17f), Size(30f, 30f), style = Stroke(0.9f, cap = StrokeCap.Round))
    // ears
    for (s in intArrayOf(-1, 1)) {
        drawPath(poly(smooth(listOf(Offset(s * 4f, -9f), Offset(s * 8.5f, -17.5f), Offset(s * 11.5f, -6f)), 1)), Brush.verticalGradient(listOf(fur, dark), -18f, -6f))
        drawPath(poly(smooth(listOf(Offset(s * 5.6f, -9f), Offset(s * 8.5f, -14.5f), Offset(s * 9.6f, -7f)), 1)), Color(0xFFFFB3C1).copy(alpha = 0.85f))
    }
    // head
    drawOval(Brush.radialGradient(listOf(mix(fur, Color.White, 0.22f), fur, dark), Offset(-3f, -4f), 17f), Offset(-12f, -10.5f), Size(24f, 20.5f))
    // fur tufts / cheek highlights
    for (s in intArrayOf(-1, 1)) for (j in 0..1) drawLine(Color.White.copy(alpha = 0.22f), Offset(s * 11f, 1f + j * 2f), Offset(s * 14.5f, 2.2f + j * 2.6f), 0.9f, StrokeCap.Round)
    // eyes: almond with iris + slit pupil
    for (s in intArrayOf(-1, 1)) {
        val ex = s * 5.2f; val ey = -1.8f
        drawOval(Cream, Offset(ex - 3.3f, ey - 2.3f * blink), Size(6.6f, 4.6f * blink))
        if (blink > 0.5f) {
            drawOval(Brush.radialGradient(listOf(Color(0xFFD7F36B), Color(0xFF3C8B2B)), Offset(ex, ey), 2.8f), Offset(ex - 2.1f, ey - 2.1f), Size(4.2f, 4.2f))
            drawOval(Ink, Offset(ex - 0.55f, ey - 2f), Size(1.1f, 4f))
            drawCircle(Color.White.copy(alpha = 0.9f), 0.7f, Offset(ex + 0.9f, ey - 1f))
        }
    }
    drawPath(poly(listOf(Offset(-1.2f, 2f), Offset(1.2f, 2f), Offset(0f, 3.3f))), Color(0xFFFF8FA3))
    drawPath(Path().apply { moveTo(0f, 3.3f); quadraticTo(-1.6f, 5.4f, -3.4f, 4.4f); moveTo(0f, 3.3f); quadraticTo(1.6f, 5.4f, 3.4f, 4.4f) }, Ink.copy(alpha = 0.7f), style = Stroke(0.7f, cap = StrokeCap.Round))
    for (s in intArrayOf(-1, 1)) for (j in -1..1) drawLine(Color.White.copy(alpha = 0.7f), Offset(s * 5f, 3.2f + j * 0.7f), Offset(s * 17f, 2.5f + j * 3f + sin(t * 3f + j) * 0.5f), 0.55f)   // whiskers
    // ear cups in front of the ears
    for (s in intArrayOf(-1, 1)) {
        drawRoundRect(Brush.verticalGradient(listOf(mix(c2, Color.White, 0.25f), mix(c2, Ink, 0.4f)), -7f, 4f), Offset(s * 13.4f - 2.6f, -6f), Size(5.2f, 10f), CornerRadius(2.4f))
        drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(s * 13.4f - 1.8f, -5.4f), Size(1.2f, 7f), CornerRadius(0.6f))
    }
}

private fun DrawScope.drawJellyfish(c1: Color, c2: Color, t: Float) {
    val pulse = 1f + sin(t * 3.2f) * 0.13f
    val sq = 1f - (pulse - 1f) * 0.6f
    // frilly oral arms + long tentacles first (behind the bell)
    for (i in -4..4) {
        val p = Path().apply {
            moveTo(i * 2.6f * pulse, 1f)
            var px = i * 2.6f * pulse
            for (s in 1..9) {
                val y = 1f + s * (if (abs(i) <= 1) 3.4f else 3.0f)
                px = i * 2.6f * pulse + sin(t * 3f - s * 0.7f + i) * (1.2f + s * 0.45f)
                lineTo(px, y)
            }
        }
        drawPath(p, c2.copy(alpha = if (abs(i) <= 1) 0.55f else 0.38f), style = Stroke(if (abs(i) <= 1) 2.2f else 0.9f, cap = StrokeCap.Round))
    }
    for (i in -1..1) {   // ruffled oral arms
        val p = Path().apply {
            moveTo(i * 3f, 2f)
            for (s in 1..8) lineTo(i * 3f + sin(t * 2.4f - s * 0.9f + i * 2f) * (1.5f + s * 0.5f), 2f + s * 2.6f)
        }
        drawPath(p, Cream.copy(alpha = 0.4f), style = Stroke(3.4f, cap = StrokeCap.Round))
    }
    // bell
    withTransform({ scale(pulse, sq, Offset(0f, 0f)) }) {
        val bell = Path().apply { moveTo(-15f, 1f); cubicTo(-15f, -22f, 15f, -22f, 15f, 1f); quadraticTo(10f, 4.5f, 6f, 1.6f); quadraticTo(2f, 4.5f, -2f, 1.6f); quadraticTo(-6f, 4.5f, -10f, 1.6f); quadraticTo(-13f, 3.4f, -15f, 1f); close() }
        drawPath(bell, Brush.radialGradient(listOf(mix(c1, Color.White, 0.55f).copy(alpha = 0.85f), c1.copy(alpha = 0.55f), c1.copy(alpha = 0.22f)), Offset(0f, -4f), 19f))
        drawPath(bell, mix(c1, Color.White, 0.6f).copy(alpha = 0.55f), style = Stroke(0.9f))
        for (i in -3..3) drawLine(Color.White.copy(alpha = 0.18f), Offset(0f, -4f), Offset(i * 3.8f, 0.5f), 0.6f)   // radial canals
        drawOval(Brush.radialGradient(listOf(c2.copy(alpha = 0.7f), Color.Transparent), Offset(0f, -6f), 7f), Offset(-6f, -10f), Size(12f, 9f))   // gonads glow
        drawPath(Path().apply { moveTo(-9f, -9f); quadraticTo(-5f, -15f, 2f, -16f) }, Color.White.copy(alpha = 0.55f), style = Stroke(1.3f, cap = StrokeCap.Round))   // highlight
    }
    drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = 0.18f), Color.Transparent), Offset(0f, 6f), 34f), 34f, Offset(0f, 6f))
}

private fun DrawScope.drawTurtle(c1: Color, c2: Color, t: Float) {
    val shell = mix(c1, Color(0xFF4B6B3A), 0.4f); val skin = mix(shell, Color(0xFFB5C98A), 0.5f)
    val stroke = sin(t * 2.4f)
    // flippers (top view): front pair large, rear pair small
    for (s in intArrayOf(-1, 1)) {
        val fr = Path().apply { moveTo(7f, s * 8f); quadraticTo(14f, s * (17f + stroke * 4f), 4f, s * (22f + stroke * 5f)); quadraticTo(5f, s * 14f, 2f, s * 9f); close() }
        drawPath(fr, skin)
        val rr = Path().apply { moveTo(-9f, s * 7f); quadraticTo(-16f, s * (11f - stroke * 2f), -12f, s * (15f - stroke * 2f)); quadraticTo(-8f, s * 11f, -5f, s * 8f); close() }
        drawPath(rr, skin)
    }
    drawPath(Path().apply { moveTo(-14f, 0f); lineTo(-19f, 1.2f); lineTo(-14f, 2f); close() }, skin)   // tail
    // head
    drawOval(Brush.radialGradient(listOf(mix(skin, Color.White, 0.2f), skin), Offset(20f, -1f), 8f), Offset(12f, -4.6f), Size(14f, 9.2f))
    eye(Offset(23f, -2.4f), 1.1f, Color(0xFF3A2A10)); eye(Offset(23f, 2.4f), 1.1f, Color(0xFF3A2A10))
    // shell with scutes
    val shellP = Path().apply { moveTo(-16f, 0f); cubicTo(-16f, -13f, 2f, -15f, 12f, -7f); cubicTo(15f, -3f, 15f, 3f, 12f, 7f); cubicTo(2f, 15f, -16f, 13f, -16f, 0f); close() }
    drawPath(shellP, Brush.radialGradient(listOf(mix(shell, Color.White, 0.3f), shell, mix(shell, Ink, 0.5f)), Offset(-2f, -4f), 22f))
    val hexes = listOf(Offset(-1f, 0f) to 6f, Offset(-9.5f, 0f) to 4.6f, Offset(7f, 0f) to 4.6f, Offset(-4f, -7.2f) to 4.4f, Offset(-4f, 7.2f) to 4.4f, Offset(3.5f, -6f) to 3.6f, Offset(3.5f, 6f) to 3.6f)
    for ((c, r) in hexes) {
        val h = Path().apply { for (i in 0 until 6) { val a = PI.toFloat() / 3f * i; val px = c.x + cos(a) * r; val py = c.y + sin(a) * r; if (i == 0) moveTo(px, py) else lineTo(px, py) } ; close() }
        drawPath(h, mix(shell, c2, 0.18f).copy(alpha = 0.55f)); drawPath(h, mix(shell, Ink, 0.55f).copy(alpha = 0.7f), style = Stroke(0.7f))
    }
    drawPath(shellP, mix(shell, Ink, 0.6f), style = Stroke(1.3f))
    drawPath(Path().apply { moveTo(-8f, -9f); quadraticTo(-2f, -12.5f, 5f, -10f) }, Color.White.copy(alpha = 0.35f), style = Stroke(1.2f, cap = StrokeCap.Round))
}

private fun DrawScope.drawOwl(c1: Color, c2: Color, t: Float) {
    val body = mix(c1, Color(0xFF6B4E32), 0.45f); val dark = mix(body, Ink, 0.5f); val light = mix(body, Cream, 0.55f)
    val blink = if (((t * 0.7f) % 6f) > 5.85f) 0.1f else 1f
    drawOval(Brush.verticalGradient(listOf(mix(body, Color.White, 0.1f), body, dark), -14f, 14f), Offset(-11f, -13f), Size(22f, 27f))
    // breast feather scallops
    for (r in 0..3) for (cI in -2..2) {
        val x = cI * 3.6f + (if (r % 2 == 0) 0f else 1.8f); val y = 2f + r * 3.4f
        if (abs(x) < 8f - r) drawArc(light.copy(alpha = 0.75f), 20f, 140f, false, Offset(x - 1.9f, y - 1.9f), Size(3.8f, 3.8f), style = Stroke(0.8f))
    }
    for (s in intArrayOf(-1, 1)) {   // folded wings
        val w = Path().apply { moveTo(s * 10f, -4f); quadraticTo(s * 15f, 5f, s * 8f, 15f); quadraticTo(s * 8.5f, 4f, s * 7f, -3f); close() }
        drawPath(w, dark.copy(alpha = 0.9f))
    }
    // ear tufts
    for (s in intArrayOf(-1, 1)) drawPath(poly(listOf(Offset(s * 4f, -11f), Offset(s * 9.5f, -17f), Offset(s * 8f, -8.5f))), dark)
    // facial disc and eyes
    for (s in intArrayOf(-1, 1)) drawCircle(Brush.radialGradient(listOf(Cream, light), Offset(s * 4.6f, -5.5f), 6.2f), 6.2f, Offset(s * 4.6f, -5.5f))
    for (s in intArrayOf(-1, 1)) {
        val c = Offset(s * 4.6f, -5.5f)
        drawCircle(Ink.copy(alpha = 0.6f), 4.4f, c)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF2A8), Color(0xFFF2A21A), Color(0xFFB96A0C)), c, 4f), 3.9f * blink.coerceAtLeast(0.2f), c)
        if (blink > 0.5f) { drawCircle(Ink, 1.9f, c); drawCircle(Color.White.copy(alpha = 0.95f), 0.8f, c + Offset(1.1f, -1.2f)) }
        drawArc(dark, 200f, 140f, false, Offset(c.x - 5f, c.y - 6f), Size(10f, 8f), style = Stroke(1.1f))   // brow
    }
    drawPath(poly(listOf(Offset(-1.4f, -3f), Offset(1.4f, -3f), Offset(0f, 0.6f))), Color(0xFFE0A23A))
    drawLine(dark, Offset(-6f, 15f), Offset(6f, 15f), 2f, StrokeCap.Round)   // perch
}

private fun DrawScope.drawLantern(c1: Color, c2: Color, t: Float, sub: Float) {
    val flick = 0.82f + 0.18f * sin(t * 9f) * sin(t * 5.3f) + 0.1f * sub
    drawCircle(Brush.radialGradient(listOf(c2.copy(alpha = 0.55f * flick), c2.copy(alpha = 0.14f), Color.Transparent), Offset(0f, 0f), 34f), 34f, Offset(0f, 0f))
    val lamp = Path().apply { moveTo(-9f, -9f); cubicTo(-15f, -4f, -15f, 6f, -9f, 11f); lineTo(9f, 11f); cubicTo(15f, 6f, 15f, -4f, 9f, -9f); close() }
    drawPath(lamp, Brush.radialGradient(listOf(mix(Color(0xFFFFF3C4), c2, 0.2f).copy(alpha = flick.coerceAtMost(1f)), c1, mix(c1, Ink, 0.45f)), Offset(0f, 0f), 17f))
    for (i in -2..2) drawPath(Path().apply { moveTo(i * 1.4f, -9f); quadraticTo(i * 5.2f, 0f, i * 1.8f, 11f) }, mix(c1, Ink, 0.55f).copy(alpha = 0.55f), style = Stroke(0.7f))
    drawPath(lamp, mix(c1, Ink, 0.5f).copy(alpha = 0.6f), style = Stroke(0.9f))
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFE8C16B), Color(0xFF8C5E1E))), Offset(-9.5f, -12f), Size(19f, 3.6f), CornerRadius(1.4f))
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFE8C16B), Color(0xFF8C5E1E))), Offset(-9.5f, 10.6f), Size(19f, 3.4f), CornerRadius(1.4f))
    for (i in -1..1) drawLine(c2.copy(alpha = 0.9f), Offset(i * 3.4f, 14f), Offset(i * 3.4f + sin(t * 3f + i) * 1.5f, 22f + abs(i) * 2f), 0.9f, StrokeCap.Round)   // tassel
    drawCircle(Color(0xFFFFF8DC).copy(alpha = 0.9f * flick.coerceAtMost(1f)), 2.8f + sub * 1.2f, Offset(0f, 1f))
}

// ======================================================================================================== entry point

/**
 * @param sx,sy spine of the agent, index 0 = head
 * @param seg   current spine segment length in px (used to size spine creatures)
 */
internal fun jpTypeOf(id: String): com.hanacx.aura.creatures.CreatureType? = when (id) {
    "dragon" -> com.hanacx.aura.creatures.CreatureType.DRAGON
    "hummingbird" -> com.hanacx.aura.creatures.CreatureType.HUMMINGBIRD
    "fox" -> com.hanacx.aura.creatures.CreatureType.KITSUNE
    "whale" -> com.hanacx.aura.creatures.CreatureType.WHALE
    "jellyfish" -> com.hanacx.aura.creatures.CreatureType.JELLYFISH
    "koi" -> com.hanacx.aura.creatures.CreatureType.KOI
    "phoenix" -> com.hanacx.aura.creatures.CreatureType.PHOENIX
    "cat" -> com.hanacx.aura.creatures.CreatureType.CAT
    "butterfly" -> com.hanacx.aura.creatures.CreatureType.BUTTERFLY
    "owl" -> com.hanacx.aura.creatures.CreatureType.OWL
    "turtle" -> com.hanacx.aura.creatures.CreatureType.TURTLE
    "lantern" -> com.hanacx.aura.creatures.CreatureType.LANTERNS
    else -> null
}

internal fun jpStyleOf(i: Int) = when (i) {
    1 -> com.hanacx.aura.creatures.CreatureSurfaceStyle.SUMI_E_INK
    2 -> com.hanacx.aura.creatures.CreatureSurfaceStyle.MAKI_E_GOLD
    else -> com.hanacx.aura.creatures.CreatureSurfaceStyle.WASHI_MINIMAL
}

/** Draws the rig-based Japanese creature at (x, y), turning smoothly to face its direction of travel. */
internal fun DrawScope.drawJpCreature(
    id: String, rig: com.hanacx.aura.creatures.CreatureRigState, x: Float, y: Float, angle: Float,
    c1: Color, c2: Color, t: Float, sub: Float, u: Float, lightSkin: Boolean = true
) {
    drawLifeAura(id, x, y, c1, c2, t, sub, u)
    val cs = cos(angle)
    val symmetric = id == "jellyfish" || id == "lantern"
    val flip = if (symmetric) 1f else kotlin.math.tanh(cs * 3.2f)
    val pitch = atan2(sin(angle), abs(cs)) * 180f / PI.toFloat()
    val rot = when (id) { "dragon", "koi", "whale", "phoenix" -> pitch * 0.45f; "hummingbird", "butterfly" -> pitch * 0.25f; else -> 0f } * (if (flip < 0f) -1f else 1f)
    val r = u * 58f
    // soft contact / depth shadow under the animal
    withTransform({ translate(x + r * 0.12f, y + r * 0.82f); scale(1f, 0.26f, Offset.Zero) }) {
        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = if (lightSkin) 0.20f else 0.30f), Color.Transparent), center = Offset.Zero, radius = r * 0.85f), r * 0.85f, Offset.Zero)
    }
    // true yaw turn: the body never collapses to a flat line - it rotates to at most ~68 deg, with perspective, then swings round
    val yawM = androidx.compose.ui.graphics.Matrix()
    val mag = abs(flip).coerceIn(0f, 1f)
    val theta = (Math.toDegrees(kotlin.math.acos(mag).toDouble()).toFloat()).coerceAtMost(68f)
    val sgn = if (flip < 0f) -1f else 1f
    if (!symmetric) {
        yawM[3, 0] = 0.0016f * sgn * (theta / 68f) / u.coerceAtLeast(0.5f) * 3f
        yawM.rotateY(theta * sgn)
        yawM.scale(sgn, 1f, 1f)
    }
    drawIntoCanvas { cv ->
        cv.saveLayer(androidx.compose.ui.geometry.Rect(x - r * 1.5f, y - r * 1.3f, x + r * 1.5f, y + r * 1.3f), androidx.compose.ui.graphics.Paint())
    }
    withTransform({
        translate(x, y)
        if (!symmetric) transform(yawM)
    }) {
        drawJapaneseCreature(rig, Offset.Zero, u * 0.62f, rot)
    }
    // volume lighting clipped to the silhouette (SrcAtop): key light top-left, shade bottom-right, cool rim
    drawCircle(
        Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.26f), 0.45f to Color.Transparent, 0.85f to Color.Black.copy(alpha = 0.16f), 1f to Color.Black.copy(alpha = 0.30f),
            center = Offset(x - r * 0.35f, y - r * 0.42f), radius = r * 1.35f
        ),
        r * 1.5f, Offset(x, y), blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop
    )
    drawIntoCanvas { it.restore() }
    drawLifeSparkles(id, x, y, c1, c2, t, sub, u)
}

internal fun DrawScope.drawCreature(
    type: String, x: Float, y: Float, angle: Float, sx: FloatArray, sy: FloatArray,
    c1: Color, c2: Color, t: Float, sub: Float, u: Float
) {
    drawLifeAura(type, x, y, c1, c2, t, sub, u)
    drawLifeTrail(type, sx, sy, c1, c2, t, sub, u)
    when (type) {
        "koi" -> drawFish(sx, sy, false, c1, c2, t, sub)
        "whale" -> drawFish(sx, sy, true, c1, c2, t, sub)
        "dragon" -> drawDragon(sx, sy, angle, c1, c2, t, sub)
        "phoenix" -> drawPhoenix(sx, sy, c1, c2, t, sub, max(0.5f, hypot(sx[0] - sx[1], sy[0] - sy[1]) / 9f))
        else -> {
            val s = u * 1.9f
            val cs = cos(angle)
            // smooth "turn around": squash the x axis through zero instead of snapping to the mirrored pose
            val flipX = when (type) { "hummingbird", "butterfly", "fox", "cat" -> kotlin.math.tanh(cs * 3.2f); else -> 1f }
            val heading = angle * 180f / PI.toFloat()
            val pitch = atan2(sin(angle), abs(cs)) * 180f / PI.toFloat()
            val tilt = when (type) {
                "hummingbird" -> pitch * 0.35f * (if (flipX < 0f) -1f else 1f)
                "butterfly" -> pitch * 0.2f * (if (flipX < 0f) -1f else 1f)
                "fox", "cat" -> pitch * 0.12f * (if (flipX < 0f) -1f else 1f)
                "turtle" -> heading
                else -> 0f
            }
            val bob = when (type) {
                "cat" -> sin(t * 5f) * (2f + sub * 3f); "jellyfish" -> sin(t * 1.7f) * 3f; "lantern" -> sin(t * 1.4f) * 3f; "owl" -> sin(t * 2f) * 1.5f
                "hummingbird" -> sin(t * 9f) * 0.8f + sin(t * 2.3f) * 2.2f      // hover jitter + slow drift
                "butterfly" -> sin(t * 3.4f) * 3.5f                               // fluttery rise and fall
                "fox" -> sin(t * 4f) * (1f + sub * 2f)
                else -> 0f
            }
            val breathe = 1f + 0.018f * sin(t * 2.2f) + 0.03f * sub               // chest/body breathing, swells on bass
            val jelly = if (type == "jellyfish") 1f + 0.07f * sin(t * 3.4f) else 1f
            withTransform({
                translate(x, y + bob * u); rotate(tilt, Offset.Zero)
                scale(s * flipX * breathe * (2f - jelly), s * breathe * jelly, Offset.Zero)
            }) {
                when (type) {
                    "hummingbird" -> drawHummingbird(c1, c2, t * (1f + 0.25f * sub))
                    "butterfly" -> drawButterfly(c1, c2, t, sub)
                    "fox" -> drawFox(c1, c2, t)
                    "cat" -> drawCat(c1, c2, t)
                    "jellyfish" -> drawJellyfish(c1, c2, t)
                    "turtle" -> drawTurtle(c1, c2, t)
                    "owl" -> drawOwl(c1, c2, t)
                    else -> drawLantern(c1, c2, t, sub)
                }
            }
        }
    }
    drawLifeSparkles(type, x, y, c1, c2, t, sub, u)
}

private fun lhash(i: Int): Float { var h = i * 374761393 + 668265263; h = (h xor (h ushr 13)) * 1274126177; return ((h xor (h ushr 16)) and 0xFFFF) / 65535f }

/** Soft light pool around the animal: gives it presence and pulses with the kick drum. */
private fun DrawScope.drawLifeAura(type: String, x: Float, y: Float, c1: Color, c2: Color, t: Float, sub: Float, u: Float) {
    val r = (when (type) { "whale" -> 70f; "dragon" -> 58f; "koi", "phoenix" -> 46f; else -> 34f }) * u * (1f + 0.25f * sub + 0.05f * sin(t * 1.7f))
    drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = 0.16f + 0.14f * sub), c2.copy(alpha = 0.05f), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
}

/** Particles shed along the path: bubbles for swimmers, embers for fire, glitter for fliers, spirit-fire for the fox, etc. */
private fun DrawScope.drawLifeTrail(type: String, sx: FloatArray, sy: FloatArray, c1: Color, c2: Color, t: Float, sub: Float, u: Float) {
    val n = 14
    for (i in 2 until n) {
        val f = i / n.toFloat()
        val fade = (1f - f)
        val ph = lhash(i * 31 + type.length) * 6.28f
        val jx = sin(t * 1.9f + ph) * 5f * u * f
        val jy = cos(t * 1.3f + ph) * 5f * u * f
        val px = sx[i] + jx; val py = sy[i] + jy
        when (type) {
            "koi", "whale", "jellyfish", "turtle" -> {
                val rise = ((t * 0.5f + lhash(i) * 3f) % 1f) * 14f * u
                if (i % 2 == 0) drawCircle(Color.White.copy(alpha = 0.28f * fade), (1.2f + 2.2f * lhash(i + 5)) * u, Offset(px, py - rise), style = Stroke(0.8f * u))
            }
            "phoenix" -> {
                val rise = ((t * 0.9f + lhash(i) * 3f) % 1f) * 18f * u
                drawCircle(mix(c2, c1, f).copy(alpha = 0.6f * fade), (1.6f - f) * 1.8f * u, Offset(px, py - rise))
            }
            "dragon" -> if (i % 3 == 0) drawCircle(c2.copy(alpha = 0.4f * fade), 1.4f * u, Offset(px, py + ((t * 0.7f + lhash(i)) % 1f) * 10f * u))
            "butterfly", "hummingbird", "lantern" -> {
                val tw = abs(sin(t * 4f + ph))
                drawCircle(mix(c1, Color.White, 0.5f).copy(alpha = 0.5f * fade * tw), 1.5f * u, Offset(px, py))
                drawCircle(c2.copy(alpha = 0.12f * fade * tw), 4.5f * u, Offset(px, py))
            }
            "fox" -> if (i % 2 == 1) { // spirit-fire wisps
                val fl = 0.5f + 0.5f * sin(t * 6f + ph)
                drawCircle(c2.copy(alpha = 0.55f * fade * fl), 2.2f * u * (1f - 0.5f * f), Offset(px, py - 3f * u * fl))
                drawCircle(c1.copy(alpha = 0.18f * fade), 6f * u * (1f - 0.5f * f), Offset(px, py))
            }
            else -> if (i % 3 == 0) drawCircle(c1.copy(alpha = 0.35f * fade), 1.3f * u, Offset(px, py))   // cat / owl: faint dust
        }
    }
}

/** Foreground twinkles that orbit the head so the animal never looks static. */
private fun DrawScope.drawLifeSparkles(type: String, x: Float, y: Float, c1: Color, c2: Color, t: Float, sub: Float, u: Float) {
    val r = (when (type) { "whale" -> 40f; "dragon" -> 34f; else -> 20f }) * u
    for (k in 0 until 3) {
        val a = t * (0.8f + 0.3f * k) + k * 2.1f
        val tw = 0.3f + 0.7f * abs(sin(t * 2.5f + k * 1.7f))
        val px = x + cos(a) * r * (1f + 0.3f * sub); val py = y + sin(a) * r * 0.7f
        drawCircle(Color.White.copy(alpha = 0.7f * tw), 0.9f * u, Offset(px, py))
        drawLine(c2.copy(alpha = 0.35f * tw), Offset(px - 2.4f * u, py), Offset(px + 2.4f * u, py), 0.6f * u)
        drawLine(c2.copy(alpha = 0.35f * tw), Offset(px, py - 2.4f * u), Offset(px, py + 2.4f * u), 0.6f * u)
    }
}
