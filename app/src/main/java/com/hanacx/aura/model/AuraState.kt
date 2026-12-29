package com.hanacx.aura.model

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color

enum class AuraTab(val label: String) { HOME("หน้าหลัก"), EXPLORE("สำรวจ"), DSP("ปรับแต่งเสียง"), SETTINGS("ตั้งค่า") }
enum class ExploreSubTab(val label: String) { LIBRARY("คลังเพลง"), RADIO("วิทยุ"), CAPTURE("จับเสียงแอป") }
enum class ExternalCaptureMode(val label: String) {
    APP_AUDIO("เสียงแอปอื่น (ระบบ)"),
    MIC_LINE("ไมโครโฟน / Line-In")
}
enum class LabMode(val label: String) {
    QUICK("Quick Lab"), TONE("Tone & EQ"), VOCAL("Vocal & Clarity"),
    DYNAMICS("Bass & Dynamics"), SPATIAL("Spatial & Room"), RACK("Plugin Rack"), NEURAL("Neural & Monitor")
}
enum class AnalyzerViewMode(val label: String) {
    RTA_PEQ("64-Band RTA + PEQ"),
    SCOPE_XY("Vectorscope + Phase")
}
enum class PeqFilterType(val code: Int, val shortLabel: String) {
    PEAKING(0, "PK Peak"),
    LOW_SHELF(1, "LS Low"),
    HIGH_SHELF(2, "HS High"),
    LOW_PASS(3, "LP Cut"),
    HIGH_PASS(4, "HP Cut")
}

data class EngineTelemetry(
    val preRmsDb: Float = -60f,
    val postRmsDb: Float = -60f,
    val limGrDb: Float = 0f,
    val deessGrDb: Float = 0f,
    val glueGrDb: Float = 0f,
    val lufsM: Float = -60f,
    val lufsS: Float = -60f,
    val lufsI: Float = -60f,
    val corr: Float = 1f,
    val lDb: Float = -60f,
    val rDb: Float = -60f,
    val bassE: Float = 0f,
    val midE: Float = 0f,
    val highE: Float = 0f,
    val preAmpDb: Float = 0f,
    val faultBypass: Boolean = false,
    val truePeakDb: Float = -60f,
    val crestFactorDb: Float = 0f,
    val lufsSrcS: Float = -60f,
    val mbGrLow: Float = 0f,
    val mbGrMid: Float = 0f,
    val mbGrHigh: Float = 0f,
    val deqDg0: Float = 0f,
    val deqDg1: Float = 0f,
    val deqDg2: Float = 0f,
    val deqDg3: Float = 0f,
    val autoNormDb: Float = 0f,
    val resoCutDb: Float = 0f,
    /** Kick sidechain gain reduction per band (dB, <= 0) and the kick-hit flash (1 on a hit, decays in ~80 ms). */
    val kickGr0: Float = 0f, val kickGr1: Float = 0f, val kickGr2: Float = 0f, val kickHit: Float = 0f
) {
    val abLoudnessDeltaDb: Float
        get() = if (lufsS > -65f && lufsSrcS > -65f) (lufsS - lufsSrcS).coerceIn(-12f, 12f) else 0f

    companion object {
        fun fromArray(t: FloatArray): EngineTelemetry {
            if (t.size < 123) return EngineTelemetry()
            return EngineTelemetry(
                preRmsDb = t[0], postRmsDb = t[1], limGrDb = t[2], deessGrDb = t[3], glueGrDb = t[4],
                lufsM = t[5], lufsS = t[6], lufsI = t[7], corr = t[8], lDb = t[9], rDb = t[10],
                bassE = t[11], midE = t[12], highE = t[13], preAmpDb = t[14], faultBypass = t[15] > 0.5f,
                truePeakDb = t[112], crestFactorDb = t[113], lufsSrcS = t[114],
                mbGrLow = t[115], mbGrMid = t[116], mbGrHigh = t[117],
                deqDg0 = t[118], deqDg1 = t[119], deqDg2 = t[120], deqDg3 = t[121], autoNormDb = t[122], resoCutDb = t[123], kickGr0 = t[124], kickGr1 = t[125], kickGr2 = t[126], kickHit = t[127]
            )
        }
    }
}

enum class UiFontScale(val label: String, val scale: Float) {
    COMPACT("เล็ก 92%", 0.92f),
    STANDARD("มาตรฐาน 100%", 1.0f),
    LARGE("ใหญ่ 115%", 1.15f),
    EXTRA("ใหญ่พิเศษ 130%", 1.30f)
}

enum class AppLanguage(val code: String, val label: String) {
    TH("th", "ไทย"),
    EN("en", "English"),
    JA("ja", "日本語")
}

data class AccentSwatch(val name: String, val color: Color?)

val AURA_ACCENT_SWATCHES = listOf(
    AccentSwatch("Theme", null),
    AccentSwatch("Pure White", Color(0xFFFFFFFF)),
    AccentSwatch("Ice Cyan", Color(0xFF38BDF8)),
    AccentSwatch("Emerald", Color(0xFF34D399)),
    AccentSwatch("Tube Amber", Color(0xFFFFB020)),
    AccentSwatch("Braun Orange", Color(0xFFFF4D00)),
    AccentSwatch("Crimson", Color(0xFFFF2A2A)),
    AccentSwatch("Ultraviolet", Color(0xFFA78BFA))
)

enum class AuraThemeId(val title: String) {
    OLED("OLED Pitch Black"),
    RAMS("Braun Ceramic Bone"),
    NOTHING("Nothing Dashed Mono"),
    AMBER("Vacuum Tube Amber"),
    EINK("E-Ink Paper Mono")
}

enum class AuroraPalette(val title: String, val c0: Color, val c1: Color, val c2: Color) {
    NEUTRAL("ไม่มีสี", Color(0xFFD6DAE4), Color(0xFFA8AEBE), Color(0xFFF0F1F7)),
    NORTHERN("แสงเหนือ", Color(0xFF40FFAA), Color(0xFF28BEFF), Color(0xFFB070FF)),
    SUNSET("พระอาทิตย์ตก", Color(0xFFFF8E48), Color(0xFFFF488E), Color(0xFF965CFF)),
    OCEAN("มหาสมุทร", Color(0xFF28D6FF), Color(0xFF3E7AFF), Color(0xFF28F0C8)),
    ROSE("กุหลาบ", Color(0xFFFF6FB0), Color(0xFFD06CFF), Color(0xFFFFA58F)),
    EMBER("ถ่านไฟ", Color(0xFFFFAC2A), Color(0xFFFF543E), Color(0xFFFFD47A)),
    ACCENT("ตามสีเน้น", Color(0xFFD6DAE4), Color(0xFFA8AEBE), Color(0xFFF0F1F7)),      // colours derived from the accent at draw time
    COVER("ตามปกเพลง", Color(0xFFD6DAE4), Color(0xFFA8AEBE), Color(0xFFF0F1F7))        // colours derived from the playing cover
}

data class AuraThemeTokens(
    val chassis: Color, val surface: Color, val elevated: Color,
    val hairline: Color, val strong: Color,
    val textPrimary: Color, val textSecondary: Color, val textMuted: Color,
    val accent: Color, val accentFg: Color, val canvasBg: Color, val isLight: Boolean
)

fun themeTokens(id: AuraThemeId, customAccent: Color? = null): AuraThemeTokens {
    val base = when (id) {
        AuraThemeId.OLED -> AuraThemeTokens(
            Color(0xFF000000), Color(0xFF0A0A0D), Color(0xFF131318),
            Color(0x17FFFFFF), Color(0x3DFFFFFF),
            Color(0xFFF4F4F6), Color(0xFFA1A1AA), Color(0xFF71717A),
            Color(0xFFFFFFFF), Color(0xFF000000), Color(0xFF050507), false
        )
        AuraThemeId.RAMS -> AuraThemeTokens(
            Color(0xFFF2EFE9), Color(0xFFE6E1D6), Color(0xFFDBD5C8),
            Color(0x24161615), Color(0x4D161615),
            Color(0xFF161615), Color(0xFF484742), Color(0xFF737069),
            Color(0xFFFF4D00), Color(0xFFFFFFFF), Color(0xFF161615), true
        )
        AuraThemeId.NOTHING -> AuraThemeTokens(
            Color(0xFF08080A), Color(0xFF101014), Color(0xFF18181E),
            Color(0x24FFFFFF), Color(0x4DFFFFFF),
            Color(0xFFF5F5F7), Color(0xFF9CA3AF), Color(0xFF6B7280),
            Color(0xFFFF2A2A), Color(0xFFFFFFFF), Color(0xFF050507), false
        )
        AuraThemeId.AMBER -> AuraThemeTokens(
            Color(0xFF0D0A08), Color(0xFF16110D), Color(0xFF211913),
            Color(0x24FFB020), Color(0x52FFB020),
            Color(0xFFFBF6EE), Color(0xFFBFAE9F), Color(0xFF827366),
            Color(0xFFFFB020), Color(0xFF0D0A08), Color(0xFF080604), false
        )
        AuraThemeId.EINK -> AuraThemeTokens(
            Color(0xFFEAEAE6), Color(0xFFDEDED9), Color(0xFFD2D2CC),
            Color(0x38111111), Color(0xA6111111),
            Color(0xFF111111), Color(0xFF333333), Color(0xFF595959),
            Color(0xFF111111), Color(0xFFEAEAE6), Color(0xFF141414), true
        )
    }
    return if (customAccent != null) base.copy(accent = customAccent) else base
}

@Composable
fun rememberAnimatedThemeTokens(id: AuraThemeId, customAccent: Color? = null): AuraThemeTokens {
    val target = themeTokens(id, customAccent)
    val spec = tween<Color>(durationMillis = 360, easing = FastOutSlowInEasing)
    val chassis by animateColorAsState(target.chassis, spec, label = "chassis")
    val surface by animateColorAsState(target.surface, spec, label = "surface")
    val elevated by animateColorAsState(target.elevated, spec, label = "elevated")
    val hairline by animateColorAsState(target.hairline, spec, label = "hairline")
    val strong by animateColorAsState(target.strong, spec, label = "strong")
    val textPrimary by animateColorAsState(target.textPrimary, spec, label = "textPrimary")
    val textSecondary by animateColorAsState(target.textSecondary, spec, label = "textSecondary")
    val textMuted by animateColorAsState(target.textMuted, spec, label = "textMuted")
    val accent by animateColorAsState(target.accent, spec, label = "accent")
    val accentFg by animateColorAsState(target.accentFg, spec, label = "accentFg")
    val canvasBg by animateColorAsState(target.canvasBg, spec, label = "canvasBg")
    return AuraThemeTokens(
        chassis, surface, elevated, hairline, strong,
        textPrimary, textSecondary, textMuted, accent, accentFg, canvasBg, target.isLight
    )
}

data class PeqBand(
    val enabled: Boolean = true,
    val type: Int = 0,
    val fc: Float = 1000f,
    val gainDb: Float = 0f,
    val q: Float = 1.41f
)

data class DynEqBand(
    val enabled: Boolean = false,
    val modeBelow: Boolean = false,
    val fc: Float = 1000f,
    val q: Float = 1.2f,
    val rangeDb: Float = 0f,
    val threshDb: Float = -20f,
    val attackMs: Float = 12f,
    val releaseMs: Float = 140f
)

data class StemChannel(val label: String, val gainDb: Float = 0f, val mute: Boolean = false, val solo: Boolean = false)

data class DspConfig(
    val bypass: Boolean = false,
    val autoPreampOn: Boolean = true,
    /** false: cut by the highest boost anywhere (never clips). true: cut by the boost weighted by where music has energy (louder; the limiter catches rare overshoot). */
    val autoPreampBalanced: Boolean = false,
    val manualTrimDb: Float = 0f,
    val bassDb: Float = 0f,
    val bassFreq: Float = 85f,
    val midDb: Float = 0f,
    val trebleDb: Float = 0f,
    val mudCutDb: Float = 0f,
    val clarityDb: Float = 0f,
    val deEsserOn: Boolean = true,
    val deEsserThreshDb: Float = -18f,
    val transientKeepPct: Float = 100f,
    val sibilanceGuard: Boolean = false,
    val deEsserDepthDb: Float = 1.5f,
    val bassEnhancePct: Float = 0f,
    val monitorGainDb: Float = 0f,
    val loudnessMatchOn: Boolean = true,
    val limiterOn: Boolean = true,
    val advLookahead: Boolean = true,
    val truePeakOn: Boolean = true,
    val limiterCeilDb: Float = -0.3f,
    val advReleaseMs: Float = 80f,
    val limAdaptive: Boolean = false,
    val limClipPct: Float = 0f,
    val exciterPct: Float = 0f,
    val exciterFreq: Float = 110f,
    val exciterWarmthPct: Float = 0f,
    val airPct: Float = 0f,
    val vbassPct: Float = 0f,
    val vbassFreq: Float = 80f,
    val vbassWarmthPct: Float = 30f,
    val gluePct: Float = 0f,
    val glueAttackMs: Float = 12f,
    val glueReleaseMs: Float = 220f,
    val glueMixPct: Float = 100f,
    val glueScHz: Float = 20f,
    val glueMakeupDb: Float = 0f,
    val mbPct: Float = 0f,
    val mbX1Hz: Float = 160f,
    val mbX2Hz: Float = 3200f,
    val mbThreshShift: Float = 0f,
    val mbLowDb: Float = 0f,
    val mbMidDb: Float = 0f,
    val mbHighDb: Float = 0f,
    val widthPct: Float = 100f,
    val stagePct: Float = 50f,
    val depthPct: Float = 30f,
    val heightPct: Float = 0f,
    val roomMixPct: Float = 0f,
    val roomSizePct: Float = 100f,
    val roomDampingPct: Float = 35f,
    val earlyRefPct: Float = 20f,
    val lateRefPct: Float = 15f,
    val roomBleedPct: Float = 0f,
    /** High-pass on what feeds the reverb (Hz): higher = bass stays dry, no boomy room. 130 = original behaviour. */
    val roomLowCutHz: Float = 130f,
    /** Sub Focus: soft-saturated, tight sub weight below subFocusHz; the vocal band is untouched. */
    val subFocusPct: Float = 0f,
    val subFocusHz: Float = 70f,
    // ---- Plugin Rack: Vocal Ensemble (0 = off), Tape Warmth (mix 0 = off), Mid/Side Widener (100 = neutral)
    val ensMixPct: Float = 0f,
    val ensVoices: Float = 6f,
    val ensPitchCents: Float = 14f,
    val ensTimeMs: Float = 25f,
    val ensWidthPct: Float = 80f,
    val tapeDrivePct: Float = 35f,
    val tapeToneHz: Float = 14000f,
    val tapeBumpDb: Float = 1.5f,
    val tapeMixPct: Float = 0f,
    val msWidthPct: Float = 100f,
    val msMonoHz: Float = 0f,
    val ensTimbrePct: Float = 60f,
    val tapeWarmPct: Float = 30f,
    val msEnhancePct: Float = 0f,
    val rackOn: Boolean = true,
    val rackLevelMatch: Boolean = false,
    val voxExcPct: Float = 0f,
    val loudPct: Float = 0f,
    val loudPhon: Float = 70f,
    val crossfeedOn: Boolean = false,
    val crossfeedLevelDb: Float = 4.5f,
    val crossfeedFc: Float = 700f,
    val crossfeedDelayUs: Float = 250f,
    val speakerGuardHz: Float = 10f,
    val deqMasterOn: Boolean = false,
    val deqRelOn: Boolean = false,
    val loudAutoOn: Boolean = false,
    val loudTargetLufs: Float = -14f,
    val loudMaxBoostDb: Float = 9f,
    val vocalDrivePct: Float = 0f,
    val vocalWarmthPct: Float = 30f,
    val vocalMixPct: Float = 100f,
    val vocalLowHz: Float = 180f,
    val vocalHighHz: Float = 6000f,
    val doublerPct: Float = 0f,
    val doublerTimeMs: Float = 22f,
    val doublerDepthPct: Float = 50f,
    val doublerSpreadPct: Float = 80f,
    val peqBands: List<PeqBand> = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        .map { PeqBand(fc = it) },
    val dynBands: List<DynEqBand> = listOf(
        DynEqBand(fc = 100f, modeBelow = true, rangeDb = 4f, threshDb = -32f),
        DynEqBand(fc = 300f, modeBelow = false, rangeDb = -3f, threshDb = -18f),
        DynEqBand(fc = 3500f, modeBelow = false, rangeDb = -4f, threshDb = -20f),
        DynEqBand(fc = 9000f, modeBelow = false, rangeDb = -4f, threshDb = -24f)
    ),
    /** Output dither: 0 off, 1 TPDF @16-bit, 2 TPDF @24-bit. */
    val ditherMode: Int = 1,
    /** Resonance suppressor (Soothe-style): on, max cut dB, sensitivity 0..100 %. */
    val resoOn: Boolean = false,
    val resoDepthDb: Float = 6f,
    val resoSensPct: Float = 50f,
    /** Kick sidechain: the kick is found inside the mix and each of three bands (low / mid / high) is ducked on its own curve. */
    val kickOn: Boolean = false,
    val kickSensPct: Float = 55f,
    /** ms the kick's own click is let through before ducking starts. */
    val kickPassMs: Float = 6f,
    val kickX1Hz: Float = 150f,
    val kickX2Hz: Float = 2500f,
    val kickBands: List<KickBand> = listOf(KickBand(-9f, 1.5f, 40f, 160f), KickBand(-3f, 2f, 30f, 110f), KickBand(0f, 2f, 20f, 80f)),
    /** App-capture jitter buffer range: 0 balanced, 1 low latency, 2 stable. */
    val captureLatencyMode: Int = 0,
    val stemLoHz: Float = 220f,
    val stemHiHz: Float = 4000f,
    val stems: List<StemChannel> = listOf(
        StemChannel("Vocals"), StemChannel("Drums"), StemChannel("Bass"), StemChannel("Other")
    )
) {
    fun toNativeVector(): FloatArray {
        val out = FloatArray(62 + 32 * 5 + 4 * 8 + 4 * 3 + 7 + 17 + 3 + 11 + 3 + 5) // 312 floats exact
        var k = 0
        fun put(v: Float) { out[k++] = v }
        fun putB(b: Boolean) { out[k++] = if (b) 1f else 0f }

        putB(bypass); put(if (!autoPreampOn) 0f else if (autoPreampBalanced) 2f else 1f); put(manualTrimDb)
        put(bassDb); put(bassFreq); put(midDb); put(trebleDb); put(mudCutDb); put(clarityDb)
        // Sibilance Guard = a stronger, earlier-acting use of the real 6.5 kHz de-esser (on even if the main switch is off).
        val guard = sibilanceGuard
        putB(deEsserOn || guard); put(if (guard) deEsserThreshDb - 4f else deEsserThreshDb); put(if (guard) maxOf(deEsserDepthDb, 3f) else deEsserDepthDb)
        put(bassEnhancePct); put(monitorGainDb)
        putB(loudnessMatchOn); putB(limiterOn && advLookahead); putB(truePeakOn); put(limiterCeilDb); put(advReleaseMs)
        // Transient Preservation: below 100 % the glue compressor attacks faster and the clipper bites more; 100 % = untouched.
        val tk = (transientKeepPct / 100f).coerceIn(0f, 1f)
        putB(limAdaptive); put(limClipPct * (1f + (1f - tk) * 0.5f)); put(maxOf(exciterPct, exciterWarmthPct * 0.6f)); put(exciterFreq); put(exciterWarmthPct); put(airPct)
        put(vbassPct); put(vbassFreq); put(vbassWarmthPct)
        put(gluePct); put(glueAttackMs * (0.25f + 0.75f * tk)); put(glueReleaseMs); put(glueMixPct); put(glueScHz); put(glueMakeupDb)
        put(mbPct); put(mbX1Hz); put(mbX2Hz); put(mbThreshShift); put(mbLowDb); put(mbMidDb); put(mbHighDb)
        put(widthPct); put(stagePct); put(depthPct); put(heightPct)
        put(roomMixPct); put(roomSizePct); put(roomDampingPct); put(earlyRefPct); put(lateRefPct); put(roomBleedPct)
        putB(crossfeedOn); put(crossfeedLevelDb); put(crossfeedFc); put(crossfeedDelayUs); put(speakerGuardHz)
        putB(deqMasterOn); putB(deqRelOn); putB(loudAutoOn); put(loudTargetLufs); put(loudMaxBoostDb)
        put(peqBands.size.coerceAtMost(32).toFloat())

        for (i in 0 until 32) {
            val b = peqBands.getOrNull(i)
            if (b != null) { putB(b.enabled); put(b.type.toFloat()); put(b.fc); put(b.gainDb); put(b.q) }
            else { put(0f); put(0f); put(1000f); put(0f); put(1.41f) }
        }
        for (i in 0 until 4) {
            val d = dynBands[i]
            putB(d.enabled); putB(d.modeBelow); put(d.fc); put(d.q); put(d.rangeDb); put(d.threshDb); put(d.attackMs); put(d.releaseMs)
        }
        for (i in 0 until 4) {
            val s = stems[i]
            put(s.gainDb); putB(s.mute); putB(s.solo)
        }
        put(stemLoHz); put(stemHiHz)
        put(ditherMode.toFloat())
        putB(resoOn); put(resoDepthDb); put(9f - 0.07f * resoSensPct)
        putB(kickOn); put(kickSensPct); put(kickPassMs); put(kickX1Hz); put(kickX2Hz)
        val kb = if (kickBands.size >= 3) kickBands else kickBands + List(3 - kickBands.size) { KickBand(0f, 2f, 20f, 80f) }
        for (b in 0 until 3) put(kb[b].depthDb)
        for (b in 0 until 3) put(kb[b].atkMs)
        for (b in 0 until 3) put(kb[b].holdMs)
        for (b in 0 until 3) put(kb[b].relMs)
        put(captureLatencyMode.toFloat())
        put(roomLowCutHz); put(subFocusPct); put(subFocusHz)
        put(ensMixPct); put(ensVoices); put(ensPitchCents); put(ensTimeMs); put(ensWidthPct)
        put(tapeDrivePct); put(tapeToneHz); put(tapeBumpDb); put(tapeMixPct)
        put(msWidthPct); put(msMonoHz)
        put(ensTimbrePct); put(tapeWarmPct); put(msEnhancePct)
        putB(rackOn); putB(rackLevelMatch); put(voxExcPct); put(loudPct); put(loudPhon)
        return out
    }
}

/** One band of the kick sidechain: depth (dB, <= 0), attack, hold and release in ms. */
data class KickBand(val depthDb: Float, val atkMs: Float, val holdMs: Float, val relMs: Float)

data class AuraPreset(val name: String, val cat: String, val badge: String, val desc: String, val dsp: DspConfig)

object AuraPresets {
    var ALL: List<AuraPreset> = listOf(
        AuraPreset("Studio Reference", "ref", "FLAT · ALL FX ZERO", "ราบเรียบตรงต้นฉบับ เหลือเฉพาะ Limiter กันพีค", DspConfig(deEsserOn = false)),
        AuraPreset("Harman IEM 2026", "ref", "HARMAN IE TARGET", "เบสชั้นลึก + คุมพีค 6.5kHz + ปลายโปร่ง 11.5kHz",
            DspConfig(bassDb = 0.8f, bassFreq = 65f, trebleDb = 0.5f, mudCutDb = 1f, clarityDb = 1.2f, airPct = 12f, gluePct = 8f, crossfeedOn = true,
                peqBands = listOf(PeqBand(true, 1, 105f, 4f, 0.7f), PeqBand(true, 0, 220f, -1.5f, 2.1f), PeqBand(true, 0, 3100f, 2f, 1.3f), PeqBand(true, 0, 6500f, -2.4f, 3.8f), PeqBand(true, 2, 11500f, 2.5f, 0.71f)))),
        AuraPreset("Harman Over-Ear", "ref", "HARMAN OE TARGET", "เหมาะหูฟังครอบหู เบสนุ่ม เสียงร้องโปร่ง",
            DspConfig(bassDb = 0.8f, bassFreq = 70f, mudCutDb = 1f, clarityDb = 1f, airPct = 10f, gluePct = 8f, crossfeedOn = true,
                peqBands = listOf(PeqBand(true, 1, 100f, 1.5f, 0.7f), PeqBand(true, 0, 200f, -1.2f, 1.4f), PeqBand(true, 0, 1000f, -1.2f, 1f), PeqBand(true, 0, 2800f, 1.2f, 1.2f), PeqBand(true, 2, 10500f, 0.8f, 0.71f)))),
        AuraPreset("Natural Vocal", "vocal", "AIR + DYNAMIC DE-ESS", "เสียงร้องคมชัด ตัดขุ่น 265Hz คุม ซ/ส อัตโนมัติ",
            DspConfig(bassDb = 1f, mudCutDb = 2f, clarityDb = 3.2f, deEsserThreshDb = -22f, deEsserDepthDb = 4.5f, airPct = 14f, gluePct = 18f, roomMixPct = 12f, crossfeedOn = true)),
        AuraPreset("Anison & J-Pop", "vocal", "CRISP LEAD · SIBILANCE GUARD", "เสียงร้องพุ่งใสเหนือดนตรี ตัด 240Hz คุมแหลม 7.2kHz",
            DspConfig(bassDb = 1.8f, bassFreq = 65f, mudCutDb = 2.4f, clarityDb = 3.2f, deEsserDepthDb = 5f, airPct = 24f, gluePct = 26f, widthPct = 124f, crossfeedOn = true)),
        AuraPreset("Bass Precision", "genre", "SUB EXCITER + LR4", "ซับเบสแน่นกระชับ ไม่บวมทับเสียงร้อง",
            DspConfig(bassDb = 3f, bassFreq = 62f, mudCutDb = 3f, clarityDb = 2.2f, bassEnhancePct = 38f, exciterPct = 44f, exciterFreq = 85f, mbPct = 28f, limAdaptive = true, crossfeedOn = true)),
        AuraPreset("Full Bass · Clean Vocal", "genre", "SUB FOCUS + DRY BASS", "ซับอิ่มแน่นขึ้น เบสไม่เข้ารีเวิร์บ เสียงร้องระดับเดิม",
            DspConfig(bassDb = 1.5f, bassFreq = 62f, mudCutDb = 2f, clarityDb = 2f, subFocusPct = 60f, subFocusHz = 65f, roomLowCutHz = 320f, roomMixPct = 14f,
                mbPct = 20f, mbLowDb = 2f, limAdaptive = true, crossfeedOn = true)),
        AuraPreset("Warm Analog", "genre", "TUBE HARMONICS · GLUE", "ความอุ่นแบบปรีหลอดและเทปอนาล็อก",
            DspConfig(bassDb = 2.5f, bassFreq = 90f, trebleDb = -1f, mudCutDb = 1.4f, exciterPct = 28f, exciterWarmthPct = 65f, gluePct = 30f, roomMixPct = 16f, crossfeedOn = true)),
        AuraPreset("EDM & Dark Trap", "genre", "808 SUB IMPACT · CLUB", "แรงปะทะซับ 808 เต็มพิกัด แหลมใส ไม่ยวบ",
            DspConfig(bassDb = 3.5f, bassFreq = 58f, mudCutDb = 3.2f, clarityDb = 2.2f, exciterPct = 50f, airPct = 22f, mbPct = 34f, gluePct = 34f, limClipPct = 24f, limAdaptive = true, widthPct = 132f)),
        AuraPreset("Concert Hall (FDN)", "spatial", "8-CH HADAMARD HALL", "โถงคอนเสิร์ต True-Stereo RT60 นุ่มลึก",
            DspConfig(widthPct = 136f, stagePct = 82f, depthPct = 68f, heightPct = 40f, roomMixPct = 36f, roomSizePct = 138f, roomDampingPct = 26f, earlyRefPct = 52f, lateRefPct = 48f, airPct = 20f)),
        AuraPreset("Headphone Room", "spatial", "SPEAKER-IN-ROOM", "เสียงสะท้อนสั้นลดอาการเสียงติดในหัว",
            DspConfig(widthPct = 92f, stagePct = 58f, depthPct = 48f, earlyRefPct = 39f, lateRefPct = 18f, roomMixPct = 16f, roomSizePct = 90f, roomBleedPct = 28f)),
        AuraPreset("Phantom Bass", "util", "MISSING FUNDAMENTAL", "สร้างฮาร์โมนิกเบสให้ได้ยินชัดบนลำโพงเล็ก",
            DspConfig(mudCutDb = 1.5f, clarityDb = 1.5f, vbassPct = 85f, vbassFreq = 90f, vbassWarmthPct = 45f, limAdaptive = true)),
        AuraPreset("Late Night", "util", "ISO 226 CONTOUR · -20 LUFS", "ฟังเบาตอนกลางคืน คุมความดังสม่ำเสมอ",
            DspConfig(bassDb = 1.8f, monitorGainDb = -2f, limiterCeilDb = -2f, gluePct = 42f, mbPct = 35f, loudAutoOn = true, loudTargetLufs = -20f, limAdaptive = true)),
        AuraPreset("LAB-01 Phantom Octave", "lab", "MISSING FUNDAMENTAL · f0<35Hz", "ตัดซับ <35Hz แล้วเร่งฮาร์โมนิกเบส",
            DspConfig(bassEnhancePct = 45f, vbassPct = 45f, vbassFreq = 85f,
                peqBands = listOf(PeqBand(true, 0, 31.5f, -9f, 1.4f), PeqBand(true, 0, 63f, 4.5f, 1.4f), PeqBand(true, 0, 125f, 3f, 1.4f)))),
        AuraPreset("LAB-10 Bauer BS2B", "lab", "BINAURAL CROSSFEED · 260µs", "ป้อนข้ามช่อง LPF 700Hz + 260µs ดึงภาพออกหน้าศีรษะ",
            DspConfig(widthPct = 88f, stagePct = 65f, depthPct = 55f, crossfeedOn = true, crossfeedLevelDb = 4.5f, crossfeedFc = 700f, crossfeedDelayUs = 260f))
    )

    /** Extra presets that showcase the Plugin Rack (not in the 60 web presets). */
    private val rackShowcase: List<AuraPreset> = listOf(
        AuraPreset("Choir Stage", "vocal", "VOCAL ENSEMBLE · DRY BASS", "เสียงร้องหนาเป็นคอรัสหลายคน เวทีกว้าง เบสไม่เข้ารีเวิร์บ",
            DspConfig(bassDb = 1f, mudCutDb = 2f, clarityDb = 2.5f, deEsserDepthDb = 4f, airPct = 12f, gluePct = 16f, roomMixPct = 18f, roomLowCutHz = 300f,
                ensMixPct = 45f, ensVoices = 8f, ensPitchCents = 16f, ensTimeMs = 28f, ensWidthPct = 85f, ensTimbrePct = 70f, voxExcPct = 18f, crossfeedOn = true)),
        AuraPreset("Warm Vocal", "vocal", "TAPE + VOCAL EXCITER", "เสียงร้องอุ่นนุ่ม มีประกายเบาๆ ไม่แสบ",
            DspConfig(bassDb = 1.2f, mudCutDb = 1.5f, clarityDb = 1.8f, deEsserDepthDb = 4.5f, voxExcPct = 35f, tapeMixPct = 40f, tapeDrivePct = 25f, tapeWarmPct = 50f,
                tapeBumpDb = 1f, tapeToneHz = 13000f, gluePct = 14f, crossfeedOn = true)),
        AuraPreset("Vintage Tape", "genre", "TAPE SATURATION · HEAD BUMP", "ความอุ่นแบบเทปเต็มๆ เบสนูน แหลมนุ่ม",
            DspConfig(bassDb = 1f, trebleDb = -0.5f, tapeMixPct = 70f, tapeDrivePct = 40f, tapeWarmPct = 45f, tapeBumpDb = 2f, tapeToneHz = 11000f, gluePct = 20f, crossfeedOn = true)),
        AuraPreset("Wide Stage", "spatial", "M/S ENHANCE · BASS MONO", "เวทีกว้างด้วย Side อย่างเดียว เสียงร้องกลางนิ่ง เบสอยู่กลาง",
            DspConfig(msWidthPct = 135f, msEnhancePct = 45f, msMonoHz = 120f, stagePct = 50f, depthPct = 40f, roomMixPct = 12f, roomLowCutHz = 250f)),
        AuraPreset("Night Listening", "util", "DYNAMIC LOUDNESS · 55 PHON", "ฟังเบากลางคืนแต่ยังได้ยินเบสและแหลมครบ",
            DspConfig(bassDb = 1f, loudPct = 70f, loudPhon = 55f, subFocusPct = 25f, voxExcPct = 20f, gluePct = 30f, mbPct = 25f, monitorGainDb = -2f, limiterCeilDb = -2f, limAdaptive = true))
    )

    /**
     * The 60 web presets only know the original engine. Here each one is bound to the newer stages that suit it
     * (reverb low-cut, Sub Focus, Vocal Exciter/Ensemble, Tape, M/S Enhance, Dynamic Loudness, Kick Sidechain, Resonance suppressor).
     * Flat reference presets and the LAB experiments are left exactly as designed; a stage the preset already sets is not touched.
     */
    fun upgrade(p: AuraPreset): AuraPreset {
        val n = p.name.lowercase()
        val d = p.dsp
        val tags = mutableListOf<String>()
        var o = d
        fun has(vararg k: String) = k.any { n.contains(it) }
        val flat = has("studio reference", "neutral monitor", "mastering")
        if (n.startsWith("lab-")) {
            if (has("60-phon")) { o = o.copy(loudPct = 100f, loudPhon = 60f); tags += "DYN LOUDNESS" }
            if (has("triode")) { o = o.copy(tapeMixPct = 40f, tapeDrivePct = 30f, tapeWarmPct = 60f, tapeBumpDb = 1f); tags += "TAPE" }
        } else if (!flat) {
            val smallSpk = has("phantom", "speaker", "laptop", "phone")
            if (d.roomMixPct >= 12f && d.roomLowCutHz <= 130f) { o = o.copy(roomLowCutHz = if (d.roomMixPct >= 30f) 280f else 200f); tags += "ROOM LOW-CUT" }
            if (!smallSpk && d.subFocusPct == 0f && (d.bassDb >= 2.5f || d.bassEnhancePct >= 35f)) {
                o = o.copy(subFocusPct = (d.bassDb * 9f).coerceIn(20f, 55f), subFocusHz = d.bassFreq.coerceIn(45f, 80f)); tags += "SUB FOCUS"
            }
            if (d.voxExcPct == 0f && (p.cat == "vocal" || has("k-pop", "podcast", "r&b", "acoustic"))) {
                o = o.copy(voxExcPct = if (has("podcast")) 15f else 20f); tags += "VOCAL EXCITER"
            }
            if (d.ensMixPct == 0f && has("anison", "k-pop", "r&b")) {
                o = o.copy(ensMixPct = 18f, ensVoices = 6f, ensPitchCents = 12f, ensTimeMs = 22f, ensWidthPct = 70f); tags += "ENSEMBLE"
            }
            if (d.tapeMixPct == 0f && has("warm", "analog", "jazz", "lo-fi", "r&b")) {
                o = o.copy(tapeMixPct = if (has("lo-fi")) 60f else 42f, tapeDrivePct = 30f, tapeWarmPct = 50f, tapeBumpDb = 1.5f, tapeToneHz = if (has("lo-fi")) 8000f else 12000f); tags += "TAPE"
            }
            if (d.msEnhancePct == 0f && (p.cat == "spatial" || has("cinema", "symphonic", "cathedral", "classical", "orchestra"))) {
                o = o.copy(msEnhancePct = 25f, msMonoHz = 120f); tags += "M/S ENHANCE"
            }
            if (d.loudPct == 0f) when {
                has("late night") -> { o = o.copy(loudPct = 70f, loudPhon = 55f); tags += "DYN LOUDNESS" }
                has("loudness contour") -> { o = o.copy(loudPct = 65f, loudPhon = 60f); tags += "DYN LOUDNESS" }
                has("commute") -> { o = o.copy(loudPct = 60f, loudPhon = 65f); tags += "DYN LOUDNESS" }
                has("ear saver") -> { o = o.copy(loudPct = 50f, loudPhon = 65f); tags += "DYN LOUDNESS" }
            }
            if (!d.kickOn && has("hip-hop", "tactile kick", "clear bass", "edm", "electronic")) { o = o.copy(kickOn = true); tags += "KICK SIDECHAIN" }
            if (!d.resoOn && has("ear saver", "smooth", "stapedius", "phone", "laptop")) { o = o.copy(resoOn = true, resoDepthDb = 4f); tags += "RESONANCE" }
        }
        if (tags.isEmpty()) return p
        return p.copy(dsp = o, badge = (p.badge + " · +" + tags.joinToString(" +")).take(64))
    }

    fun load(ctx: android.content.Context) {
        val builtin = ALL
        val web = loadWebPresets(ctx)
        if (web.isEmpty()) { ALL = builtin.map(::upgrade) + rackShowcase.filter { r -> builtin.none { it.name == r.name } }; return }
        val names = web.map { it.name }.toSet()
        // built-in presets that the web set does not have (e.g. "Full Bass · Clean Vocal") must not disappear
        ALL = web.map(::upgrade) + (builtin + rackShowcase).filter { it.name !in names }.distinctBy { it.name }
    }
}
