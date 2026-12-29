package com.hanacx.aura.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

object AuraPresetStorage {
    private const val PREFS_NAME = "aura_hanacx_prefs"
    private const val KEY_USER_PRESETS = "user_presets_v1"

    fun loadUserPresets(context: Context): List<AuraPreset> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    val desc = obj.optString("desc", "Custom Tuning Preset")
                    val dsp = decodeDspConfig(obj.getJSONObject("dsp"))
                    add(AuraPreset(name = name, cat = "user", badge = "USER · SAVED", desc = desc, dsp = dsp))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveUserPreset(context: Context, name: String, desc: String, dsp: DspConfig): List<AuraPreset> {
        val cleanName = name.trim().take(28)
        val current = loadUserPresets(context).filterNot { it.name.equals(cleanName, ignoreCase = true) }
        val next = listOf(AuraPreset(cleanName, "user", "USER · SAVED", desc.ifBlank { "Custom PEQ & DSP Preset" }, dsp)) + current
        val arr = JSONArray()
        next.forEach { p ->
            arr.put(JSONObject().apply {
                put("name", p.name)
                put("desc", p.desc)
                put("dsp", encodeDspConfig(p.dsp))
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_USER_PRESETS, arr.toString()).apply()
        return next
    }

    /** Last-used tuning: restored on launch so a process kill / reinstall of the UI never resets the user's settings. */
    fun saveSession(context: Context, dsp: DspConfig, presetName: String) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString("session_dsp_v1", encodeDspConfig(dsp).toString())
                .putString("session_preset_v1", presetName).apply()
        }
    }

    fun loadSession(context: Context): Pair<DspConfig, String>? = runCatching {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString("session_dsp_v1", null) ?: return null
        decodeDspConfig(JSONObject(raw)) to (sp.getString("session_preset_v1", "Studio Reference") ?: "Studio Reference")
    }.getOrNull()

    fun deleteUserPreset(context: Context, name: String): List<AuraPreset> {
        val next = loadUserPresets(context).filterNot { it.name == name }
        val arr = JSONArray()
        next.forEach { p ->
            arr.put(JSONObject().apply {
                put("name", p.name)
                put("desc", p.desc)
                put("dsp", encodeDspConfig(p.dsp))
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_USER_PRESETS, arr.toString()).apply()
        return next
    }

    fun parseAutoEqText(text: String, base: DspConfig): Pair<DspConfig, Int> {
        val filterRegex = Regex(
            """Filter\s*\d+:\s*(ON|OFF)\s+(PK|LS|HS|LP|HP|PEAKING|LOWSHELF|HIGHSHELF)\s+Fc\s+([\d.]+)\s*Hz\s+Gain\s+(-?[\d.]+)\s*dB(?:\s+Q\s+([\d.]+))?""",
            RegexOption.IGNORE_CASE
        )
        val bands = mutableListOf<PeqBand>()
        filterRegex.findAll(text).forEach { m ->
            if (bands.size < 32) {
                val enabled = m.groupValues[1].equals("ON", ignoreCase = true)
                val typeCode = when (m.groupValues[2].uppercase()) {
                    "LS", "LOWSHELF" -> 1
                    "HS", "HIGHSHELF" -> 2
                    "LP" -> 3
                    "HP" -> 4
                    else -> 0
                }
                val fc = (m.groupValues[3].toFloatOrNull() ?: 1000f).coerceIn(20f, 20000f)
                val gain = (m.groupValues[4].toFloatOrNull() ?: 0f).coerceIn(-15f, 15f)
                val q = (m.groupValues[5].toFloatOrNull() ?: 1.41f).coerceIn(0.2f, 12f)
                bands += PeqBand(enabled = enabled, type = typeCode, fc = fc, gainDb = (gain * 10f).roundToInt() / 10f, q = q)
            }
        }
        if (bands.isEmpty()) return base to 0

        val preampMatch = Regex("""Preamp:\s*(-?[\d.]+)\s*dB""", RegexOption.IGNORE_CASE).find(text)
        val newMonitor = if (!base.autoPreampOn && preampMatch != null) {
            (preampMatch.groupValues[1].toFloatOrNull() ?: base.monitorGainDb).coerceIn(-12f, 6f)
        } else base.monitorGainDb

        return base.copy(peqBands = bands, monitorGainDb = newMonitor) to bands.size
    }

    fun exportAutoEqText(dsp: DspConfig, preAmpDb: Float): String {
        val sb = StringBuilder()
        val pre = if (dsp.autoPreampOn) preAmpDb else dsp.monitorGainDb
        sb.appendLine("Preamp: ${"%.1f".format(pre)} dB")
        dsp.peqBands.forEachIndexed { i, b ->
            val t = when (b.type) {
                1 -> "LS"
                2 -> "HS"
                3 -> "LP"
                4 -> "HP"
                else -> "PK"
            }
            sb.appendLine(
                "Filter ${i + 1}: ${if (b.enabled) "ON" else "OFF"} $t Fc ${b.fc.roundToInt()} Hz Gain ${"%.1f".format(b.gainDb)} dB Q ${"%.2f".format(b.q)}"
            )
        }
        return sb.toString().trim()
    }

    private fun encodeDspConfig(d: DspConfig): JSONObject = JSONObject().apply {
        put("bypass", d.bypass)
        put("autoPreampOn", d.autoPreampOn)
        put("autoPreampBalanced", d.autoPreampBalanced)
        put("manualTrimDb", d.manualTrimDb.toDouble())
        put("bassDb", d.bassDb.toDouble())
        put("bassFreq", d.bassFreq.toDouble())
        put("midDb", d.midDb.toDouble())
        put("trebleDb", d.trebleDb.toDouble())
        put("mudCutDb", d.mudCutDb.toDouble())
        put("clarityDb", d.clarityDb.toDouble())
        put("deEsserOn", d.deEsserOn)
        put("deEsserThreshDb", d.deEsserThreshDb.toDouble())
        put("transientKeepPct", d.transientKeepPct.toDouble())
        put("sibilanceGuard", d.sibilanceGuard)
        put("deEsserDepthDb", d.deEsserDepthDb.toDouble())
        put("bassEnhancePct", d.bassEnhancePct.toDouble())
        put("monitorGainDb", d.monitorGainDb.toDouble())
        put("loudnessMatchOn", d.loudnessMatchOn)
        put("limiterOn", d.limiterOn)
        put("advLookahead", d.advLookahead)
        put("truePeakOn", d.truePeakOn)
        put("limiterCeilDb", d.limiterCeilDb.toDouble())
        put("advReleaseMs", d.advReleaseMs.toDouble())
        put("limAdaptive", d.limAdaptive)
        put("limClipPct", d.limClipPct.toDouble())
        put("exciterPct", d.exciterPct.toDouble())
        put("exciterFreq", d.exciterFreq.toDouble())
        put("exciterWarmthPct", d.exciterWarmthPct.toDouble())
        put("airPct", d.airPct.toDouble())
        put("vbassPct", d.vbassPct.toDouble())
        put("vbassFreq", d.vbassFreq.toDouble())
        put("vbassWarmthPct", d.vbassWarmthPct.toDouble())
        put("gluePct", d.gluePct.toDouble())
        put("glueAttackMs", d.glueAttackMs.toDouble())
        put("glueReleaseMs", d.glueReleaseMs.toDouble())
        put("glueMixPct", d.glueMixPct.toDouble())
        put("glueScHz", d.glueScHz.toDouble())
        put("glueMakeupDb", d.glueMakeupDb.toDouble())
        put("mbPct", d.mbPct.toDouble())
        put("mbX1Hz", d.mbX1Hz.toDouble())
        put("mbX2Hz", d.mbX2Hz.toDouble())
        put("mbThreshShift", d.mbThreshShift.toDouble())
        put("mbLowDb", d.mbLowDb.toDouble())
        put("mbMidDb", d.mbMidDb.toDouble())
        put("mbHighDb", d.mbHighDb.toDouble())
        put("widthPct", d.widthPct.toDouble())
        put("stagePct", d.stagePct.toDouble())
        put("depthPct", d.depthPct.toDouble())
        put("heightPct", d.heightPct.toDouble())
        put("roomMixPct", d.roomMixPct.toDouble())
        put("roomSizePct", d.roomSizePct.toDouble())
        put("roomDampingPct", d.roomDampingPct.toDouble())
        put("earlyRefPct", d.earlyRefPct.toDouble())
        put("lateRefPct", d.lateRefPct.toDouble())
        put("roomBleedPct", d.roomBleedPct.toDouble())
        put("roomLowCutHz", d.roomLowCutHz.toDouble()); put("subFocusPct", d.subFocusPct.toDouble()); put("subFocusHz", d.subFocusHz.toDouble())
        put("ensMixPct", d.ensMixPct.toDouble()); put("ensVoices", d.ensVoices.toDouble()); put("ensPitchCents", d.ensPitchCents.toDouble()); put("ensTimeMs", d.ensTimeMs.toDouble()); put("ensWidthPct", d.ensWidthPct.toDouble()); put("tapeDrivePct", d.tapeDrivePct.toDouble()); put("tapeToneHz", d.tapeToneHz.toDouble()); put("tapeBumpDb", d.tapeBumpDb.toDouble()); put("tapeMixPct", d.tapeMixPct.toDouble()); put("msWidthPct", d.msWidthPct.toDouble()); put("msMonoHz", d.msMonoHz.toDouble()); put("ensTimbrePct", d.ensTimbrePct.toDouble()); put("tapeWarmPct", d.tapeWarmPct.toDouble()); put("msEnhancePct", d.msEnhancePct.toDouble()); put("rackOn", d.rackOn); put("rackLevelMatch", d.rackLevelMatch); put("voxExcPct", d.voxExcPct.toDouble()); put("loudPct", d.loudPct.toDouble()); put("loudPhon", d.loudPhon.toDouble())
        put("crossfeedOn", d.crossfeedOn)
        put("crossfeedLevelDb", d.crossfeedLevelDb.toDouble())
        put("crossfeedFc", d.crossfeedFc.toDouble())
        put("crossfeedDelayUs", d.crossfeedDelayUs.toDouble())
        put("speakerGuardHz", d.speakerGuardHz.toDouble())
        put("deqMasterOn", d.deqMasterOn)
        put("deqRelOn", d.deqRelOn)
        put("loudAutoOn", d.loudAutoOn)
        put("loudTargetLufs", d.loudTargetLufs.toDouble())
        put("loudMaxBoostDb", d.loudMaxBoostDb.toDouble())
        put("peqBands", JSONArray().apply {
            d.peqBands.forEach { b ->
                put(JSONObject().apply {
                    put("enabled", b.enabled); put("type", b.type); put("fc", b.fc.toDouble())
                    put("gainDb", b.gainDb.toDouble()); put("q", b.q.toDouble())
                })
            }
        })
        put("dynBands", JSONArray().apply {
            d.dynBands.forEach { db ->
                put(JSONObject().apply {
                    put("enabled", db.enabled); put("modeBelow", db.modeBelow); put("fc", db.fc.toDouble())
                    put("q", db.q.toDouble()); put("rangeDb", db.rangeDb.toDouble())
                    put("threshDb", db.threshDb.toDouble()); put("attackMs", db.attackMs.toDouble())
                    put("releaseMs", db.releaseMs.toDouble())
                })
            }
        })
        put("ditherMode", d.ditherMode); put("kick", org.json.JSONObject().apply { put("on", d.kickOn); put("sens", d.kickSensPct.toDouble()); put("pass", d.kickPassMs.toDouble()); put("x1", d.kickX1Hz.toDouble()); put("x2", d.kickX2Hz.toDouble()); put("bands", org.json.JSONArray().apply { d.kickBands.forEach { kb -> put(org.json.JSONObject().put("d", kb.depthDb.toDouble()).put("a", kb.atkMs.toDouble()).put("h", kb.holdMs.toDouble()).put("r", kb.relMs.toDouble())) } }) }); put("resoOn", d.resoOn); put("resoDepthDb", d.resoDepthDb.toDouble()); put("resoSensPct", d.resoSensPct.toDouble()); put("capLat", d.captureLatencyMode); put("stemLoHz", d.stemLoHz.toDouble()); put("stemHiHz", d.stemHiHz.toDouble())
        put("stems", JSONArray().apply {
            d.stems.forEach { st ->
                put(JSONObject().apply {
                    put("label", st.label); put("gainDb", st.gainDb.toDouble())
                    put("mute", st.mute); put("solo", st.solo)
                })
            }
        })
    }

    private fun decodeDspConfig(o: JSONObject): DspConfig {
        val def = DspConfig()
        val peqArr = o.optJSONArray("peqBands")
        val peq = if (peqArr != null && peqArr.length() > 0) {
            buildList {
                for (i in 0 until peqArr.length().coerceAtMost(32)) {
                    val b = peqArr.getJSONObject(i)
                    add(PeqBand(
                        enabled = b.optBoolean("enabled", true),
                        type = b.optInt("type", 0),
                        fc = b.optDouble("fc", 1000.0).toFloat(),
                        gainDb = b.optDouble("gainDb", 0.0).toFloat(),
                        q = b.optDouble("q", 1.41).toFloat()
                    ))
                }
            }
        } else def.peqBands

        val dynArr = o.optJSONArray("dynBands")
        val dyn = if (dynArr != null && dynArr.length() == 4) {
            buildList {
                for (i in 0 until 4) {
                    val db = dynArr.getJSONObject(i)
                    add(DynEqBand(
                        enabled = db.optBoolean("enabled", false),
                        modeBelow = db.optBoolean("modeBelow", false),
                        fc = db.optDouble("fc", 1000.0).toFloat(),
                        q = db.optDouble("q", 1.2).toFloat(),
                        rangeDb = db.optDouble("rangeDb", 0.0).toFloat(),
                        threshDb = db.optDouble("threshDb", -20.0).toFloat(),
                        attackMs = db.optDouble("attackMs", 12.0).toFloat(),
                        releaseMs = db.optDouble("releaseMs", 140.0).toFloat()
                    ))
                }
            }
        } else def.dynBands

        val stemArr = o.optJSONArray("stems")
        val stems = if (stemArr != null && stemArr.length() == 4) {
            buildList {
                for (i in 0 until 4) {
                    val st = stemArr.getJSONObject(i)
                    add(StemChannel(
                        label = st.optString("label", def.stems[i].label),
                        gainDb = st.optDouble("gainDb", 0.0).toFloat(),
                        mute = st.optBoolean("mute", false),
                        solo = st.optBoolean("solo", false)
                    ))
                }
            }
        } else def.stems

        return DspConfig(
            bypass = false,
            autoPreampOn = o.optBoolean("autoPreampOn", def.autoPreampOn),
            autoPreampBalanced = o.optBoolean("autoPreampBalanced", def.autoPreampBalanced),
            manualTrimDb = o.optDouble("manualTrimDb", def.manualTrimDb.toDouble()).toFloat(),
            bassDb = o.optDouble("bassDb", def.bassDb.toDouble()).toFloat(),
            bassFreq = o.optDouble("bassFreq", def.bassFreq.toDouble()).toFloat(),
            midDb = o.optDouble("midDb", def.midDb.toDouble()).toFloat(),
            trebleDb = o.optDouble("trebleDb", def.trebleDb.toDouble()).toFloat(),
            mudCutDb = o.optDouble("mudCutDb", def.mudCutDb.toDouble()).toFloat(),
            clarityDb = o.optDouble("clarityDb", def.clarityDb.toDouble()).toFloat(),
            deEsserOn = o.optBoolean("deEsserOn", def.deEsserOn),
            deEsserThreshDb = o.optDouble("deEsserThreshDb", def.deEsserThreshDb.toDouble()).toFloat(),
            transientKeepPct = o.optDouble("transientKeepPct", def.transientKeepPct.toDouble()).toFloat(),
            sibilanceGuard = o.optBoolean("sibilanceGuard", def.sibilanceGuard),
            deEsserDepthDb = o.optDouble("deEsserDepthDb", def.deEsserDepthDb.toDouble()).toFloat(),
            bassEnhancePct = o.optDouble("bassEnhancePct", def.bassEnhancePct.toDouble()).toFloat(),
            monitorGainDb = o.optDouble("monitorGainDb", def.monitorGainDb.toDouble()).toFloat(),
            loudnessMatchOn = o.optBoolean("loudnessMatchOn", def.loudnessMatchOn),
            limiterOn = o.optBoolean("limiterOn", def.limiterOn),
            advLookahead = o.optBoolean("advLookahead", def.advLookahead),
            truePeakOn = o.optBoolean("truePeakOn", def.truePeakOn),
            limiterCeilDb = o.optDouble("limiterCeilDb", def.limiterCeilDb.toDouble()).toFloat(),
            advReleaseMs = o.optDouble("advReleaseMs", def.advReleaseMs.toDouble()).toFloat(),
            limAdaptive = o.optBoolean("limAdaptive", def.limAdaptive),
            limClipPct = o.optDouble("limClipPct", def.limClipPct.toDouble()).toFloat(),
            exciterPct = o.optDouble("exciterPct", def.exciterPct.toDouble()).toFloat(),
            exciterFreq = o.optDouble("exciterFreq", def.exciterFreq.toDouble()).toFloat(),
            exciterWarmthPct = o.optDouble("exciterWarmthPct", def.exciterWarmthPct.toDouble()).toFloat(),
            airPct = o.optDouble("airPct", def.airPct.toDouble()).toFloat(),
            vbassPct = o.optDouble("vbassPct", def.vbassPct.toDouble()).toFloat(),
            vbassFreq = o.optDouble("vbassFreq", def.vbassFreq.toDouble()).toFloat(),
            vbassWarmthPct = o.optDouble("vbassWarmthPct", def.vbassWarmthPct.toDouble()).toFloat(),
            gluePct = o.optDouble("gluePct", def.gluePct.toDouble()).toFloat(),
            glueAttackMs = o.optDouble("glueAttackMs", def.glueAttackMs.toDouble()).toFloat(),
            glueReleaseMs = o.optDouble("glueReleaseMs", def.glueReleaseMs.toDouble()).toFloat(),
            glueMixPct = o.optDouble("glueMixPct", def.glueMixPct.toDouble()).toFloat(),
            glueScHz = o.optDouble("glueScHz", def.glueScHz.toDouble()).toFloat(),
            glueMakeupDb = o.optDouble("glueMakeupDb", def.glueMakeupDb.toDouble()).toFloat(),
            mbPct = o.optDouble("mbPct", def.mbPct.toDouble()).toFloat(),
            mbX1Hz = o.optDouble("mbX1Hz", def.mbX1Hz.toDouble()).toFloat(),
            mbX2Hz = o.optDouble("mbX2Hz", def.mbX2Hz.toDouble()).toFloat(),
            mbThreshShift = o.optDouble("mbThreshShift", def.mbThreshShift.toDouble()).toFloat(),
            mbLowDb = o.optDouble("mbLowDb", def.mbLowDb.toDouble()).toFloat(),
            mbMidDb = o.optDouble("mbMidDb", def.mbMidDb.toDouble()).toFloat(),
            mbHighDb = o.optDouble("mbHighDb", def.mbHighDb.toDouble()).toFloat(),
            widthPct = o.optDouble("widthPct", def.widthPct.toDouble()).toFloat(),
            stagePct = o.optDouble("stagePct", def.stagePct.toDouble()).toFloat(),
            depthPct = o.optDouble("depthPct", def.depthPct.toDouble()).toFloat(),
            heightPct = o.optDouble("heightPct", def.heightPct.toDouble()).toFloat(),
            roomMixPct = o.optDouble("roomMixPct", def.roomMixPct.toDouble()).toFloat(),
            roomSizePct = o.optDouble("roomSizePct", def.roomSizePct.toDouble()).toFloat(),
            roomDampingPct = o.optDouble("roomDampingPct", def.roomDampingPct.toDouble()).toFloat(),
            earlyRefPct = o.optDouble("earlyRefPct", def.earlyRefPct.toDouble()).toFloat(),
            lateRefPct = o.optDouble("lateRefPct", def.lateRefPct.toDouble()).toFloat(),
            roomBleedPct = o.optDouble("roomBleedPct", def.roomBleedPct.toDouble()).toFloat(),
            roomLowCutHz = o.optDouble("roomLowCutHz", def.roomLowCutHz.toDouble()).toFloat(),
            subFocusPct = o.optDouble("subFocusPct", def.subFocusPct.toDouble()).toFloat(),
            subFocusHz = o.optDouble("subFocusHz", def.subFocusHz.toDouble()).toFloat(),
            ensMixPct = o.optDouble("ensMixPct", def.ensMixPct.toDouble()).toFloat(),
            ensVoices = o.optDouble("ensVoices", def.ensVoices.toDouble()).toFloat(),
            ensPitchCents = o.optDouble("ensPitchCents", def.ensPitchCents.toDouble()).toFloat(),
            ensTimeMs = o.optDouble("ensTimeMs", def.ensTimeMs.toDouble()).toFloat(),
            ensWidthPct = o.optDouble("ensWidthPct", def.ensWidthPct.toDouble()).toFloat(),
            tapeDrivePct = o.optDouble("tapeDrivePct", def.tapeDrivePct.toDouble()).toFloat(),
            tapeToneHz = o.optDouble("tapeToneHz", def.tapeToneHz.toDouble()).toFloat(),
            tapeBumpDb = o.optDouble("tapeBumpDb", def.tapeBumpDb.toDouble()).toFloat(),
            tapeMixPct = o.optDouble("tapeMixPct", def.tapeMixPct.toDouble()).toFloat(),
            msWidthPct = o.optDouble("msWidthPct", def.msWidthPct.toDouble()).toFloat(),
            msMonoHz = o.optDouble("msMonoHz", def.msMonoHz.toDouble()).toFloat(),
            ensTimbrePct = o.optDouble("ensTimbrePct", def.ensTimbrePct.toDouble()).toFloat(),
            tapeWarmPct = o.optDouble("tapeWarmPct", def.tapeWarmPct.toDouble()).toFloat(),
            msEnhancePct = o.optDouble("msEnhancePct", def.msEnhancePct.toDouble()).toFloat(),
            rackOn = o.optBoolean("rackOn", def.rackOn),
            rackLevelMatch = o.optBoolean("rackLevelMatch", def.rackLevelMatch),
            voxExcPct = o.optDouble("voxExcPct", def.voxExcPct.toDouble()).toFloat(),
            loudPct = o.optDouble("loudPct", def.loudPct.toDouble()).toFloat(),
            loudPhon = o.optDouble("loudPhon", def.loudPhon.toDouble()).toFloat(),
            crossfeedOn = o.optBoolean("crossfeedOn", def.crossfeedOn),
            crossfeedLevelDb = o.optDouble("crossfeedLevelDb", def.crossfeedLevelDb.toDouble()).toFloat(),
            crossfeedFc = o.optDouble("crossfeedFc", def.crossfeedFc.toDouble()).toFloat(),
            crossfeedDelayUs = o.optDouble("crossfeedDelayUs", def.crossfeedDelayUs.toDouble()).toFloat(),
            speakerGuardHz = o.optDouble("speakerGuardHz", def.speakerGuardHz.toDouble()).toFloat(),
            deqMasterOn = o.optBoolean("deqMasterOn", def.deqMasterOn),
            deqRelOn = o.optBoolean("deqRelOn", def.deqRelOn),
            loudAutoOn = o.optBoolean("loudAutoOn", def.loudAutoOn),
            loudTargetLufs = o.optDouble("loudTargetLufs", def.loudTargetLufs.toDouble()).toFloat(),
            loudMaxBoostDb = o.optDouble("loudMaxBoostDb", def.loudMaxBoostDb.toDouble()).toFloat(),
            peqBands = peq,
            dynBands = dyn,
            stems = stems,
            ditherMode = o.optInt("ditherMode", def.ditherMode).coerceIn(0, 2),
            resoOn = o.optBoolean("resoOn", def.resoOn),
            kickOn = o.optJSONObject("kick")?.optBoolean("on", false) ?: def.kickOn,
            kickSensPct = (o.optJSONObject("kick")?.optDouble("sens", def.kickSensPct.toDouble()) ?: def.kickSensPct.toDouble()).toFloat().coerceIn(0f, 100f),
            kickPassMs = (o.optJSONObject("kick")?.optDouble("pass", def.kickPassMs.toDouble()) ?: def.kickPassMs.toDouble()).toFloat().coerceIn(0f, 25f),
            kickX1Hz = (o.optJSONObject("kick")?.optDouble("x1", def.kickX1Hz.toDouble()) ?: def.kickX1Hz.toDouble()).toFloat().coerceIn(60f, 400f),
            kickX2Hz = (o.optJSONObject("kick")?.optDouble("x2", def.kickX2Hz.toDouble()) ?: def.kickX2Hz.toDouble()).toFloat().coerceIn(500f, 9000f),
            kickBands = o.optJSONObject("kick")?.optJSONArray("bands")?.let { arr ->
                (0 until minOf(3, arr.length())).map { i ->
                    val b = arr.getJSONObject(i); val d0 = def.kickBands[i]
                    KickBand(b.optDouble("d", d0.depthDb.toDouble()).toFloat().coerceIn(-24f, 0f), b.optDouble("a", d0.atkMs.toDouble()).toFloat().coerceIn(0.3f, 100f),
                        b.optDouble("h", d0.holdMs.toDouble()).toFloat().coerceIn(0f, 400f), b.optDouble("r", d0.relMs.toDouble()).toFloat().coerceIn(10f, 1500f))
                }.let { l -> if (l.size == 3) l else def.kickBands }
            } ?: def.kickBands,
            resoDepthDb = o.optDouble("resoDepthDb", def.resoDepthDb.toDouble()).toFloat().coerceIn(0f, 12f),
            resoSensPct = o.optDouble("resoSensPct", def.resoSensPct.toDouble()).toFloat().coerceIn(0f, 100f),
            captureLatencyMode = o.optInt("capLat", def.captureLatencyMode).coerceIn(0, 2),
            stemLoHz = o.optDouble("stemLoHz", def.stemLoHz.toDouble()).toFloat(),
            stemHiHz = o.optDouble("stemHiHz", def.stemHiHz.toDouble()).toFloat()
        )
    }
}
