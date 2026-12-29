package com.hanacx.aura.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

private fun <T> JSONArray.rows(map: (JSONArray) -> T): List<T> = List(length()) { map(getJSONArray(it)) }
private fun JSONArray.n(i: Int) = getDouble(i).toFloat()

private fun config(o: JSONObject): DspConfig {
    val j = o.getJSONObject("dsp")
    val d = DspConfig()
    fun f(k: String, def: Float) = j.optDouble(k, def.toDouble()).toFloat()
    fun b(k: String, def: Boolean) = j.optBoolean(k, def)
    val peq = o.getJSONArray("peq").rows { PeqBand(it.getInt(0) == 1, it.getInt(1), it.n(2), it.n(3), it.n(4)) }
    val deq = o.getJSONArray("deq").rows {
        DynEqBand(enabled = it.getInt(0) == 1, modeBelow = it.getInt(1) == 1, fc = it.n(2), q = it.n(3),
            rangeDb = it.n(4), threshDb = it.n(5), attackMs = it.n(6), releaseMs = it.n(7))
    }
    return d.copy(
        bassDb = f("bassDb", d.bassDb),
        bassFreq = f("bassFreq", d.bassFreq),
        midDb = f("midDb", d.midDb),
        trebleDb = f("trebleDb", d.trebleDb),
        mudCutDb = f("mudCutDb", d.mudCutDb),
        clarityDb = f("clarityDb", d.clarityDb),
        deEsserOn = b("deEsserOn", d.deEsserOn),
        deEsserThreshDb = f("deEsserThreshDb", d.deEsserThreshDb),
        deEsserDepthDb = f("deEsserDepthDb", d.deEsserDepthDb),
        bassEnhancePct = f("bassEnhancePct", d.bassEnhancePct),
        monitorGainDb = f("monitorGainDb", d.monitorGainDb),
        loudnessMatchOn = b("loudnessMatchOn", d.loudnessMatchOn),
        limiterOn = b("limiterOn", d.limiterOn),
        limiterCeilDb = f("limiterCeilDb", d.limiterCeilDb),
        widthPct = f("widthPct", d.widthPct),
        stagePct = f("stagePct", d.stagePct),
        depthPct = f("depthPct", d.depthPct),
        heightPct = f("heightPct", d.heightPct),
        earlyRefPct = f("earlyRefPct", d.earlyRefPct),
        lateRefPct = f("lateRefPct", d.lateRefPct),
        roomMixPct = f("roomMixPct", d.roomMixPct),
        roomSizePct = f("roomSizePct", d.roomSizePct),
        roomDampingPct = f("roomDampingPct", d.roomDampingPct),
        loudAutoOn = b("loudAutoOn", d.loudAutoOn),
        loudTargetLufs = f("loudTargetLufs", d.loudTargetLufs),
        loudMaxBoostDb = f("loudMaxBoostDb", d.loudMaxBoostDb),
        mbX1Hz = f("mbX1Hz", d.mbX1Hz),
        mbX2Hz = f("mbX2Hz", d.mbX2Hz),
        mbThreshShift = f("mbThreshShift", d.mbThreshShift),
        mbPct = f("mbPct", d.mbPct),
        mbLowDb = f("mbLowDb", d.mbLowDb),
        mbMidDb = f("mbMidDb", d.mbMidDb),
        mbHighDb = f("mbHighDb", d.mbHighDb),
        exciterPct = f("exciterPct", d.exciterPct),
        exciterFreq = f("exciterFreq", d.exciterFreq),
        exciterWarmthPct = f("exciterWarmthPct", d.exciterWarmthPct),
        airPct = f("airPct", d.airPct),
        gluePct = f("gluePct", d.gluePct),
        glueAttackMs = f("glueAttackMs", d.glueAttackMs),
        glueReleaseMs = f("glueReleaseMs", d.glueReleaseMs),
        glueMixPct = f("glueMixPct", d.glueMixPct),
        glueScHz = f("glueScHz", d.glueScHz),
        glueMakeupDb = f("glueMakeupDb", d.glueMakeupDb),
        advReleaseMs = f("advReleaseMs", d.advReleaseMs),
        truePeakOn = b("truePeakOn", d.truePeakOn),
        limAdaptive = b("limAdaptive", d.limAdaptive),
        limClipPct = f("limClipPct", d.limClipPct),
        roomBleedPct = f("roomBleedPct", d.roomBleedPct),
        roomLowCutHz = f("roomLowCutHz", d.roomLowCutHz), subFocusPct = f("subFocusPct", d.subFocusPct), subFocusHz = f("subFocusHz", d.subFocusHz),
        ensMixPct = f("ensMixPct", d.ensMixPct), ensVoices = f("ensVoices", d.ensVoices), ensPitchCents = f("ensPitchCents", d.ensPitchCents), ensTimeMs = f("ensTimeMs", d.ensTimeMs), ensWidthPct = f("ensWidthPct", d.ensWidthPct), tapeDrivePct = f("tapeDrivePct", d.tapeDrivePct), tapeToneHz = f("tapeToneHz", d.tapeToneHz), tapeBumpDb = f("tapeBumpDb", d.tapeBumpDb), tapeMixPct = f("tapeMixPct", d.tapeMixPct), msWidthPct = f("msWidthPct", d.msWidthPct), msMonoHz = f("msMonoHz", d.msMonoHz), ensTimbrePct = f("ensTimbrePct", d.ensTimbrePct), tapeWarmPct = f("tapeWarmPct", d.tapeWarmPct), msEnhancePct = f("msEnhancePct", d.msEnhancePct), voxExcPct = f("voxExcPct", d.voxExcPct), loudPct = f("loudPct", d.loudPct), loudPhon = f("loudPhon", d.loudPhon),
        vbassPct = f("vbassPct", d.vbassPct),
        vbassFreq = f("vbassFreq", d.vbassFreq),
        vbassWarmthPct = f("vbassWarmthPct", d.vbassWarmthPct),
        crossfeedOn = b("crossfeedOn", d.crossfeedOn),
        crossfeedLevelDb = f("crossfeedLevelDb", d.crossfeedLevelDb),
        crossfeedFc = f("crossfeedFc", d.crossfeedFc),
        crossfeedDelayUs = f("crossfeedDelayUs", d.crossfeedDelayUs),
        deqMasterOn = b("deqMasterOn", d.deqMasterOn),
        deqRelOn = b("deqRelOn", d.deqRelOn),
        vocalDrivePct = f("vocalDrivePct", d.vocalDrivePct),
        vocalWarmthPct = f("vocalWarmthPct", d.vocalWarmthPct),
        vocalMixPct = f("vocalMixPct", d.vocalMixPct),
        vocalLowHz = f("vocalLowHz", d.vocalLowHz),
        vocalHighHz = f("vocalHighHz", d.vocalHighHz),
        doublerPct = f("doublerPct", d.doublerPct),
        doublerTimeMs = f("doublerTimeMs", d.doublerTimeMs),
        doublerDepthPct = f("doublerDepthPct", d.doublerDepthPct),
        doublerSpreadPct = f("doublerSpreadPct", d.doublerSpreadPct),
        peqBands = peq.ifEmpty { d.peqBands },
        dynBands = if (deq.size == 4) deq else d.dynBands
    )
}

/** 60 presets exported from the web build (assets/presets60.json). */
fun loadWebPresets(ctx: Context): List<AuraPreset> = runCatching {
    val a = JSONArray(ctx.assets.open("presets60.json").bufferedReader().use { it.readText() })
    List(a.length()) {
        val o = a.getJSONObject(it)
        AuraPreset(o.getString("name"), o.getString("cat"), o.getString("badge"), o.getString("desc"), config(o))
    }
}.getOrDefault(emptyList())
