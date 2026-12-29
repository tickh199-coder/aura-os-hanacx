package com.hanacx.aura.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.hanacx.aura.audio.AudioRouteSnapshot
import com.hanacx.aura.audio.NativeAudioBridge
import com.hanacx.aura.model.*
import com.hanacx.aura.ui.theme.*
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.sqrt

@Composable
fun SoundLabScreen(
    dsp: DspConfig,
    labMode: LabMode,
    analyzerMode: AnalyzerViewMode,
    activePreset: String,
    userPresets: List<AuraPreset>,
    graphLocked: Boolean,
    selectedPeq: Int,
    eqCurve: FloatArray,
    spectrum64: FloatArray,
    scopeXy32: FloatArray,
    telemetry: EngineTelemetry,
    routeInfo: AudioRouteSnapshot,
    abLoudnessMatch: Boolean,
    abHolding: Boolean,
    clearFxOnPreset: Boolean,
    isPlaying: Boolean,
    captureActive: Boolean,
    tokens: AuraThemeTokens,
    alpha: Float,
    onModeChange: (LabMode) -> Unit,
    onAnalyzerModeChange: (AnalyzerViewMode) -> Unit,
    onUpdateDsp: (DspConfig) -> Unit,
    onApplyPreset: (AuraPreset) -> Unit,
    onToggleClearFxOnPreset: (Boolean) -> Unit,
    onOpenSavePreset: () -> Unit,
    onDeleteUserPreset: (String) -> Unit,
    onOpenAutoEq: () -> Unit,
    onToggleLock: () -> Unit,
    onSelectPeq: (Int) -> Unit,
    onToggleAbLoudness: (Boolean) -> Unit,
    onAbHoldChange: (Boolean) -> Unit
) {
    var presetCategory by remember { mutableStateOf("all") }
    // Why the lab cannot change the sound right now (null = it can). Hi-Res Direct and Bypass skip every DSP stage.
    val directOn by com.hanacx.aura.audio.HiResDirect.enabled
    val lockReason: String? = when {
        directOn -> "Hi-Res Direct เปิดอยู่ — ข้าม DSP ทุกตัว (EQ, Plugin Rack, รีเวิร์บ ฯลฯ) จึงปรับเสียงไม่ได้"
        dsp.bypass -> "DSP ถูกบายพาสอยู่ — ค่าที่ตั้งไว้ไม่มีผลกับเสียง"
        else -> null
    }
    var selectedDynBand by remember { mutableIntStateOf(0) }
    // True response of the chain the engine actually runs (see PeqMath): smooth, log-spaced, independent of audio state.
    val liveCurve = remember(dsp, routeInfo.sampleRateHz) { PeqMath.response(dsp, 192, routeInfo.sampleRateHz.toDouble()) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // 1. Live 6-Node Signal Flow Architecture Strip (top of the page, as on the web)
        item {
            SignalFlowStripCard(
                dsp = dsp, routeInfo = routeInfo, telemetry = telemetry, isPlaying = isPlaying,
                captureActive = captureActive, tokens = tokens, alpha = alpha
            )
        }

        if (lockReason != null || telemetry.faultBypass) item {
            val warn = Color(0xFFF59E0B)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(warn.copy(alpha = 0.14f))
                    .border(1.dp, warn.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Warning, null, tint = warn, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(lockReason ?: "DSP เกิดข้อผิดพลาด ถูกข้ามอัตโนมัติเพื่อความปลอดภัย", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    if (lockReason != null) Text("การ์ดด้านล่างถูกหรี่และล็อกไว้ ปลดล็อกได้ด้วยปุ่มขวา", color = tokens.textMuted, fontSize = 10.sp)
                }
                if (lockReason != null) SmallActionPill(if (directOn) "ปิด Direct" else "เปิด DSP", warn, Color.Black, Modifier) {
                    if (directOn) com.hanacx.aura.audio.HiResDirect.setEnabled(false) else onUpdateDsp(dsp.copy(bypass = false))
                }
            }
        }

        // 2. Pro Telemetry & Hold-to-Listen A/B Bar
        

        // 3. Sound Lab 6 Compact Sub-Mode Switcher (R106 Compact Style)
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(6.dp)) {
                LabMode.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.forEach { m ->
                            val sel = m == labMode
                            val bg by animateColorAsState(if (sel) tokens.accent else tokens.elevated, tween(180), label = "lmBg")
                            val fg by animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, tween(180), label = "lmFg")
                            Box(
                                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp))
                                    .background(bg)
                                    .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                    .clickable { onModeChange(m) }
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(m.label, color = fg, fontSize = 10.5.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }

        // 4. Active Workspace Content
        item {
          Box {
            AnimatedContent(
                targetState = labMode,
                transitionSpec = {
                    (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 20 }) togetherWith fadeOut(tween(150))
                },
                modifier = Modifier.graphicsLayer { this.alpha = if (lockReason != null) 0.38f else 1f },
                label = "labModeContent"
            ) { mode ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (mode) {
                        LabMode.QUICK -> {
                            // Same order as the web build: Neural Insight, True PEQ graph, VU + A/B, Presets, 4 knobs
                            NeuralInsightCard(dsp, spectrum64, isPlaying, tokens, alpha, onUpdateDsp)

                            AnalyzerContainerCard(
                                dsp = dsp,
                                analyzerMode = analyzerMode,
                                eqCurve = liveCurve,
                                spectrum64 = spectrum64,
                                scopeXy32 = scopeXy32,
                                selectedPeq = selectedPeq,
                                graphLocked = graphLocked,
                                telemetry = telemetry,
                                tokens = tokens,
                                alpha = alpha,
                                onAnalyzerModeChange = onAnalyzerModeChange,
                                onToggleLock = onToggleLock,
                                onSelectPeq = onSelectPeq,
                                onUpdateDsp = onUpdateDsp,
                                onDragBand = { idx, fc, g ->
                                    val next = dsp.peqBands.toMutableList()
                                    if (idx in next.indices) {
                                        next[idx] = next[idx].copy(fc = fc, gainDb = g)
                                        onUpdateDsp(dsp.copy(peqBands = next))
                                    }
                                }
                            )

                            DualNeedleVuMeter(telemetry.lDb, telemetry.rDb, telemetry.corr, tokens)

                            MasterMeteringAndAbCard(
                                dsp = dsp,
                                telemetry = telemetry,
                                abLoudnessMatch = abLoudnessMatch,
                                abHolding = abHolding,
                                tokens = tokens,
                                alpha = alpha,
                                onToggleAutoLoud = { onUpdateDsp(dsp.copy(loudAutoOn = it)) },
                                onToggleAbLoudness = onToggleAbLoudness,
                                onAbHoldChange = onAbHoldChange
                            )

                            PresetBrowserCard(
                                activePreset = activePreset,
                                userPresets = userPresets,
                                selectedCat = presetCategory,
                                clearFxOnPreset = clearFxOnPreset,
                                tokens = tokens,
                                alpha = alpha,
                                onSelectCat = { presetCategory = it },
                                onApplyPreset = onApplyPreset,
                                onToggleClearFx = onToggleClearFxOnPreset,
                                onOpenSavePreset = onOpenSavePreset,
                                onDeleteUserPreset = onDeleteUserPreset,
                                onOpenAutoEq = onOpenAutoEq,
                                abLoudnessMatch = abLoudnessMatch,
                                abDeltaDb = telemetry.abLoudnessDeltaDb
                            )

                            MainKnobGrid(dsp, tokens, onUpdateDsp)
                        }

                        LabMode.TONE -> {
                            ToneAnd32PeqSection(
                                dsp = dsp,
                                eqCurve = liveCurve,
                                spectrum64 = spectrum64,
                                selectedPeq = selectedPeq,
                                graphLocked = graphLocked,
                                preAmpDb = telemetry.preAmpDb,
                                tokens = tokens,
                                alpha = alpha,
                                onUpdateDsp = onUpdateDsp,
                                onToggleLock = onToggleLock,
                                onSelectPeq = onSelectPeq,
                                onOpenAutoEq = onOpenAutoEq
                            )
                        }

                        LabMode.VOCAL -> {
                            ProCard("Vocal & Sibilance Control Chain", "จัดการความชัดเสียงร้อง 2.8 kHz และลดเสียง ซ/ส ย่าน 6.5 kHz", tokens, alpha) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Dynamic De-Esser (6.5 kHz)", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Switch(checked = dsp.deEsserOn, onCheckedChange = { onUpdateDsp(dsp.copy(deEsserOn = it)) })
                                }
                                ProGainReductionBar("LIVE SIBILANCE ATTENUATION", telemetry.deessGrDb, 8f, tokens)
                                DspSliderRow("Vocal Clarity (2.8 kHz)", dsp.clarityDb, 0f, 9f, " dB", tokens) { onUpdateDsp(dsp.copy(clarityDb = it)) }
                                DspSliderRow("De-esser Depth", dsp.deEsserDepthDb, 0f, 8f, " dB", tokens) { onUpdateDsp(dsp.copy(deEsserDepthDb = it)) }
                                DspSliderRow("De-esser Threshold", dsp.deEsserThreshDb, -36f, -6f, " dB", tokens) { onUpdateDsp(dsp.copy(deEsserThreshDb = it)) }
                                DspSliderRow("Transient Preservation", dsp.transientKeepPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(transientKeepPct = (it / 5f).roundToInt() * 5f)) }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Resonance Suppressor", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        Text("กดย่านที่แหลม/ก้องโด่งขึ้นมาเทียบกับย่านข้างเคียงอัตโนมัติ (150 Hz – 12 kHz) แบบ Soothe", color = tokens.textSecondary, fontSize = 11.sp)
                                    }
                                    Switch(checked = dsp.resoOn, onCheckedChange = { onUpdateDsp(dsp.copy(resoOn = it)) })
                                }
                                if (dsp.resoOn) {
                                    ProGainReductionBar("RESONANCE CUT (ย่านที่ถูกกดมากสุด)", telemetry.resoCutDb, 12f, tokens)
                                    DspSliderRow("Depth (กดได้สูงสุด)", dsp.resoDepthDb, 0f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(resoDepthDb = (it * 2f).roundToInt() / 2f)) }
                                    DspSliderRow("Sensitivity (ไวแค่ไหน)", dsp.resoSensPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(resoSensPct = (it / 5f).roundToInt() * 5f)) }
                                }
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tokens.elevated).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Sibilance Guard", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        Text("ล็อกเพดานเสียงแหลมจัดอัตโนมัติ", color = tokens.textSecondary, fontSize = 11.sp)
                                    }
                                    Box(
                                        Modifier.clip(RoundedCornerShape(8.dp)).background(if (dsp.sibilanceGuard) tokens.accent else tokens.hairline)
                                            .clickable { onUpdateDsp(dsp.copy(sibilanceGuard = !dsp.sibilanceGuard)) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) { Text(if (dsp.sibilanceGuard) "ACTIVE" else "OFF", color = if (dsp.sibilanceGuard) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }

                        LabMode.DYNAMICS -> {
                            BassCommandCard(dsp, telemetry, spectrum64, tokens, alpha, onUpdateDsp)
                          Box {
                           Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            DynamicsFullRackSection(
                                dsp = dsp,
                                telemetry = telemetry,
                                selectedDynBand = selectedDynBand,
                                onSelectDynBand = { selectedDynBand = it },
                                tokens = tokens,
                                alpha = alpha,
                                onUpdateDsp = onUpdateDsp
                            )
                           }
                            if (PeqLook.dynLocked) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
                          }
                        }

                        LabMode.SPATIAL -> {
                            SpatialFullRackSection(
                                dsp = dsp,
                                tokens = tokens,
                                alpha = alpha,
                                onUpdateDsp = onUpdateDsp
                            )
                        }

                        LabMode.RACK -> PluginRackSection(dsp, tokens, alpha, onUpdateDsp)

                        LabMode.NEURAL -> {
                            BestSoundMasterCard(dsp, telemetry, spectrum64, isPlaying, tokens, alpha, onUpdateDsp)
                            NeuralInsightCard(dsp, spectrum64, isPlaying, tokens, alpha, onUpdateDsp)
                            NeuralObserverCard(telemetry, spectrum64, isPlaying, tokens, alpha)
                            NeuralStemAndHardwareSection(
                                dsp = dsp,
                                telemetry = telemetry,
                                scopeXy32 = scopeXy32,
                                routeInfo = routeInfo,
                                tokens = tokens,
                                alpha = alpha,
                                onUpdateDsp = onUpdateDsp
                            )
                        }
                    }
                }
            }
            if (lockReason != null) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
          }
        }
    }
}

@Composable
private fun SignalFlowStripCard(
    dsp: DspConfig,
    routeInfo: AudioRouteSnapshot,
    telemetry: EngineTelemetry,
    isPlaying: Boolean,
    captureActive: Boolean,
    tokens: AuraThemeTokens,
    alpha: Float
) {
    val activeDsp = !dsp.bypass && !telemetry.faultBypass
    val nodes = listOf(
        Triple("01 Input", if (captureActive) "CAPTURE" else if (isPlaying) "STREAM" else "IDLE", isPlaying || captureActive),
        Triple("02 Ring", "${routeInfo.bufferFrames} fr", isPlaying || captureActive),
        Triple("03 Rust DSP", if (telemetry.faultBypass) "FAULT" else "${routeInfo.dspCpuUs} μs", activeDsp),
        Triple("04 PEQ/Dyn", "${dsp.peqBands.count { it.enabled }}B / ${if (dsp.deqMasterOn) "DYN" else "STD"}", activeDsp),
        Triple("05 Limiter", if (dsp.limiterOn) "${"%.1f".format(dsp.limiterCeilDb)}dB" else "OFF", dsp.limiterOn && activeDsp),
        Triple("06 ${routeInfo.routeKind}", "${routeInfo.sampleRateHz / 1000}kHz", routeInfo.sharingModeLabel().isNotEmpty())
    )
    AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(12.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("SIGNAL ARCHITECTURE · REALTIME", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${routeInfo.routeName} • ${"%.1f".format(routeInfo.latencyMs)} ms",
                color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        nodes.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (title, sub, active) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(if (active) tokens.elevated else tokens.canvasBg.copy(alpha = 0.6f))
                            .border(1.dp, if (active) tokens.strong else tokens.hairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(title, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                            Box(Modifier.padding(start = 4.dp).size(6.dp).clip(CircleShape).background(if (active) Color(0xFF34D399) else tokens.textMuted))
                        }
                        Text(sub, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun AudioRouteSnapshot.sharingModeLabel(): String =
    if (exclusive) "EXCLUSIVE" else "SHARED"

@Composable
private fun MasterMeteringAndAbCard(
    dsp: DspConfig,
    telemetry: EngineTelemetry,
    abLoudnessMatch: Boolean,
    abHolding: Boolean,
    tokens: AuraThemeTokens,
    alpha: Float,
    onToggleAutoLoud: (Boolean) -> Unit,
    onToggleAbLoudness: (Boolean) -> Unit,
    onAbHoldChange: (Boolean) -> Unit
) {
    AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = abHolding, paddingValues = PaddingValues(14.dp)) {
        AuraSectionTitle("LUFS · ITU-R BS.1770-4 & PEAK", null, tokens)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Preamp ${"%.1f".format(telemetry.preAmpDb)} dB · Norm ${"%+.1f".format(telemetry.autoNormDb)} dB",
                color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Auto-LUFS", color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false)
                Switch(checked = dsp.loudAutoOn, onCheckedChange = onToggleAutoLoud, modifier = Modifier.graphicsLayer { scaleX = 0.85f; scaleY = 0.85f })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatReadoutCell("MOM", telemetry.lufsM, "LUFS", tokens, Modifier.weight(1f))
            StatReadoutCell("SHORT", telemetry.lufsS, "LUFS", tokens, Modifier.weight(1f))
            StatReadoutCell("INTEG", telemetry.lufsI, "LUFS", tokens, Modifier.weight(1f))
            StatReadoutCell("TRUE", telemetry.truePeakDb, "dBTP", tokens, Modifier.weight(1f), warnAbove = -0.3f)
            StatReadoutCell("CREST", telemetry.crestFactorDb, "dB", tokens, Modifier.weight(1f), rawFloat = true)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (abHolding || dsp.bypass) Color(0xFFF59E0B) else tokens.elevated)
                    .border(1.dp, if (abHolding || dsp.bypass) Color(0xFFF59E0B) else tokens.strong, RoundedCornerShape(10.dp))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                onAbHoldChange(true)
                                tryAwaitRelease()
                                onAbHoldChange(false)
                            }
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (abHolding) "A/B: กำลังฟังต้นฉบับ (${if (abLoudnessMatch) "Match ${"%+.1f".format(telemetry.abLoudnessDeltaDb)} dB" else "Raw"})"
                    else if (dsp.bypass) "BYPASS ON · แตะค้างเพื่อเทียบ"
                    else "กดค้าง = ฟังต้นฉบับ (A/B Compare)",
                    color = if (abHolding || dsp.bypass) Color.Black else tokens.textPrimary,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (abLoudnessMatch) tokens.accent else tokens.elevated)
                    .border(1.dp, if (abLoudnessMatch) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                    .clickable { onToggleAbLoudness(!abLoudnessMatch) }
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Text(
                    if (abLoudnessMatch) "MATCH ON" else "MATCH OFF",
                    color = if (abLoudnessMatch) tokens.accentFg else tokens.textSecondary,
                    fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
                )
            }
        }
    }
}

@Composable
private fun StatReadoutCell(
    label: String,
    v: Float,
    unit: String,
    tokens: AuraThemeTokens,
    mod: Modifier,
    warnAbove: Float? = null,
    rawFloat: Boolean = false
) {
    val isWarn = warnAbove != null && v > warnAbove
    Column(mod.clip(RoundedCornerShape(9.dp)).background(tokens.elevated).border(0.5.dp, tokens.hairline, RoundedCornerShape(9.dp)).padding(horizontal = 6.dp, vertical = 7.dp)) {
        Text(label, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp, maxLines = 1, softWrap = false)
        Text(
            if (!rawFloat && v <= -100f) "−∞" else "%.1f".format(v),
            color = if (isWarn) Color(0xFFE5484D) else tokens.textPrimary,
            fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
        )
        Text(unit, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun AnalyzerContainerCard(
    dsp: DspConfig,
    analyzerMode: AnalyzerViewMode,
    eqCurve: FloatArray,
    spectrum64: FloatArray,
    scopeXy32: FloatArray,
    selectedPeq: Int,
    graphLocked: Boolean,
    telemetry: EngineTelemetry,
    tokens: AuraThemeTokens,
    alpha: Float,
    onAnalyzerModeChange: (AnalyzerViewMode) -> Unit,
    onToggleLock: () -> Unit,
    onSelectPeq: (Int) -> Unit,
    onUpdateDsp: (DspConfig) -> Unit,
    onDragBand: (Int, Float, Float) -> Unit
) {
    val peqCtx = LocalContext.current
    val showPhase = PeqLook.phaseOn
    val showDyn = PeqLook.dynOn
    val showRes = PeqLook.resOn
    val phase = remember(dsp, showPhase) { if (showPhase) PeqMath.phaseResponse(dsp) else null }
    val specNow by rememberUpdatedState(spectrum64)
    val res = remember { mutableStateListOf<Pair<Float, Float>>() }
    // Resonance hunter: a narrow peak that stays >6 dB above its neighbourhood for ~1 s is flagged (spectrum is
    // tilt-compensated and scaled x78 dB, so differences are real dB).
    LaunchedEffect(showRes) {
        // Hysteresis so the list does not flicker: a peak is flagged after ~1 s (hold >= 4) and only dropped after it has been
        // gone for ~4 s (hold back to 0); its prominence is smoothed so the numbers in the banner do not jitter either.
        val hold = IntArray(64)
        val shownBand = BooleanArray(64)
        val promSm = FloatArray(64)
        while (true) {
            kotlinx.coroutines.delay(250)
            val sp = specNow
            if (!showRes || sp.size < 64 || sp.average() < 0.04) { hold.fill(0); shownBand.fill(false); res.clear(); continue }
            for (i in 3 until 61) {
                val nb = (sp[i - 3] + sp[i - 2] + sp[i + 2] + sp[i + 3]) / 4f
                val prom = (sp[i] - nb) * 78f
                val isPeak = sp[i] >= sp[i - 1] && sp[i] >= sp[i + 1]
                hold[i] = if (isPeak && prom > 6f) minOf(hold[i] + 1, 16) else maxOf(hold[i] - 1, 0)
                if (isPeak && prom > 6f) promSm[i] += (prom - promSm[i]) * 0.3f
                if (hold[i] >= 4) shownBand[i] = true else if (hold[i] == 0) shownBand[i] = false
            }
            val found = ArrayList<Pair<Float, Float>>()
            for (i in 3 until 61) if (shownBand[i]) found.add((25.0 * Math.pow(18000.0 / 25.0, i / 63.0)).toFloat() to promSm[i])
            val top = found.sortedByDescending { it.second }.take(3)
            if (top.map { it.first } != res.map { it.first } || top.zip(res).any { (a, b) -> kotlin.math.abs(a.second - b.second) >= 1f }) {
                res.clear(); res.addAll(top)
            }
        }
    }
    AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AnalyzerViewMode.entries.forEach { m ->
                    val sel = m == analyzerMode
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (sel) tokens.accent else tokens.elevated)
                            .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(8.dp))
                            .clickable { onAnalyzerModeChange(m) }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(m.label, color = if (sel) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (analyzerMode == AnalyzerViewMode.RTA_PEQ) {
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (graphLocked) Color(0xFFF59E0B) else tokens.elevated)
                        .clickable { onToggleLock() }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        if (graphLocked) "ล็อคกราฟ" else "ปลดล็อค",
                        color = if (graphLocked) Color.Black else tokens.textSecondary,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (analyzerMode == AnalyzerViewMode.RTA_PEQ) {
            // Web-style header: title + Preamp chip, lock pill, and the GR GUARD meter driven by the real curve.
            val peak = (eqCurve.maxOrNull() ?: 0f).coerceAtLeast(0f)
            val guardDb = peak + maxOf(0f, dsp.bassDb) * 0.3f
            val amber = Color(0xFFF59E0B)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("True PEQ Response", color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(amber.copy(alpha = 0.16f)).border(1.dp, amber.copy(alpha = 0.5f), RoundedCornerShape(99.dp)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                    Text("Preamp: ${"%.1f".format(-guardDb)} dB", color = amber, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (PeqLook.grGuardOn) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("GR GUARD", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(tokens.strong.copy(alpha = 0.5f))) {
                    Box(Modifier.fillMaxWidth((guardDb / 12f).coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(amber))
                }
                Text("${"%.1f".format(-guardDb)} dB", color = amber, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("PHASE", showPhase, Color(0xFFA78BFA)),
                    Triple("DYNAMIC", showDyn, Color(0xFFF472B6)),
                    Triple("RESONANCE", showRes, Color(0xFFFF5470)),
                    Triple("GR GUARD", PeqLook.grGuardOn, Color(0xFFF59E0B))
                ).forEach { (lbl, on, c) ->
                    Box(
                        Modifier.clip(RoundedCornerShape(99.dp))
                            .background(if (on) c.copy(alpha = 0.20f) else tokens.elevated)
                            .border(1.dp, if (on) c else tokens.hairline, RoundedCornerShape(99.dp))
                            .clickable { when (lbl) { "PHASE" -> PeqLook.phaseOn = !PeqLook.phaseOn; "DYNAMIC" -> PeqLook.dynOn = !PeqLook.dynOn; "GR GUARD" -> PeqLook.grGuardOn = !PeqLook.grGuardOn; else -> PeqLook.resOn = !PeqLook.resOn }; PeqLook.save(peqCtx) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) { Text(lbl, color = if (on) c else tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                }
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            InteractivePeqCanvas(
                bands = dsp.peqBands,
                curveDb32 = eqCurve,
                spectrum64 = spectrum64,
                selectedIdx = selectedPeq.coerceIn(0, (dsp.peqBands.size - 1).coerceAtLeast(0)),
                locked = graphLocked,
                tokens = tokens,
                onSelect = onSelectPeq,
                onDragBand = onDragBand,
                dynBands = if (showDyn && dsp.deqMasterOn) dsp.dynBands else emptyList(),
                dynGainsDb = floatArrayOf(telemetry.deqDg0, telemetry.deqDg1, telemetry.deqDg2, telemetry.deqDg3),
                phaseDeg = phase,
                resonances = if (showRes) res.toList() else emptyList(),
                distill = PeqLook.distill, showReal = PeqLook.showReal, preAmpDb = telemetry.preAmpDb, distillTolDb = PeqLook.distillTol, realSpeed = PeqLook.realSpeed
            )
            if (showRes) {
                // One fixed-height slot (strongest resonance only): the card never grows or shrinks, so nothing below it jumps.
                Spacer(Modifier.height(8.dp))
                val top = res.firstOrNull()
                Box(Modifier.fillMaxWidth().height(52.dp)) {
                    if (top == null) {
                        Row(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(tokens.elevated.copy(alpha = 0.5f))
                                .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("ไม่พบเสียงก้องเด่น", color = tokens.textMuted, fontSize = 11.sp)
                        }
                    } else {
                        val (fc, prom) = top
                        val fTxt = if (fc >= 1000f) "%.1f kHz".format(fc / 1000f) else "${fc.roundToInt()} Hz"
                        val cutDb = minOf(prom * 0.6f, 8f)
                        Row(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFF5470).copy(alpha = 0.10f))
                                .border(1.dp, Color(0xFFFF5470).copy(alpha = 0.35f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("เสียงก้องเด่นที่ $fTxt  (+${prom.roundToInt()} dB)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("แนะนำตัดแคบๆ ${"%.1f".format(-cutDb)} dB", color = tokens.textSecondary, fontSize = 10.sp, maxLines = 1)
                            }
                            SmallActionPill("ตัดให้", tokens.accent, tokens.accentFg, Modifier) {
                                if (dsp.peqBands.size < 32) {
                                    val nb = PeqBand(enabled = true, type = 0, fc = fc.roundToInt().toFloat(), gainDb = -(cutDb * 10f).roundToInt() / 10f, q = 6f)
                                    val next = dsp.peqBands + nb
                                    onUpdateDsp(dsp.copy(peqBands = next))
                                    onSelectPeq(next.lastIndex)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            VectorscopeCanvas(
                scopeXy32 = scopeXy32,
                corr = telemetry.corr,
                lDb = telemetry.lDb,
                rDb = telemetry.rDb,
                tokens = tokens
            )
        }
    }
}

@Composable
private fun PresetBrowserCard(
    activePreset: String,
    userPresets: List<AuraPreset>,
    selectedCat: String,
    clearFxOnPreset: Boolean,
    tokens: AuraThemeTokens,
    alpha: Float,
    onSelectCat: (String) -> Unit,
    onApplyPreset: (AuraPreset) -> Unit,
    onToggleClearFx: (Boolean) -> Unit,
    onOpenSavePreset: () -> Unit,
    onDeleteUserPreset: (String) -> Unit,
    onOpenAutoEq: () -> Unit,
    abLoudnessMatch: Boolean,
    abDeltaDb: Float
) {
    val cats = listOf("all" to "ทั้งหมด", "user" to "ที่บันทึก", "ref" to "Reference", "vocal" to "Vocal", "genre" to "Genre", "spatial" to "Spatial", "util" to "Utility", "lab" to "Lab")
    val allList = userPresets + AuraPresets.ALL
    var search by remember { mutableStateOf("") }
    val filtered = allList.filter {
        (selectedCat == "all" || it.cat == selectedCat) && (it.name.contains(search, true) || it.badge.contains(search, true) || it.desc.contains(search, true))
    }

    AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Presets", color = tokens.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(tokens.elevated.copy(alpha = 0.6f)).border(1.dp, tokens.strong, RoundedCornerShape(12.dp))
                        .clickable { onOpenAutoEq() }.padding(horizontal = 11.dp, vertical = 9.dp)
                ) { Text("AutoEQ", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(tokens.elevated.copy(alpha = 0.6f)).border(1.dp, tokens.strong, RoundedCornerShape(12.dp))
                        .clickable { onOpenSavePreset() }.padding(horizontal = 12.dp, vertical = 9.dp)
                ) { Text("+  บันทึกค่าปัจจุบัน", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(tokens.elevated.copy(alpha = 0.45f)).border(1.dp, tokens.strong, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ล้างเอฟเฟกต์อื่นก่อนใช้ Preset", color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("เปิด: ปิด Exciter, Glue, 3-Band, Crossfeed, IR, Dynamic EQ, Auto Loudness ก่อน แล้วเปิดเฉพาะที่ Preset กำหนด · ปิด: ระบบที่ Preset ไม่ได้ตั้งจะคงเดิม",
                    color = tokens.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
            }
            AuraPillSwitch(clearFxOnPreset, tokens, onToggleClearFx)
        }

        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tokens.elevated.copy(alpha = 0.55f))
                .border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (search.isEmpty()) Text("ค้นหาพรีเซ็ต เช่น vocal, bass, เกม...", color = tokens.textMuted, fontSize = 14.sp)
            BasicTextField(
                value = search, onValueChange = { search = it }, singleLine = true,
                textStyle = TextStyle(color = tokens.textPrimary, fontSize = 14.sp), cursorBrush = SolidColor(tokens.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cats.forEach { (id, lbl) ->
                val sel = id == selectedCat
                val n = if (id == "all") allList.size else allList.count { it.cat == id }
                Row(
                    Modifier.clip(RoundedCornerShape(99.dp))
                        .background(if (sel) tokens.accent.copy(alpha = 0.12f) else tokens.elevated.copy(alpha = 0.5f))
                        .border(1.5.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(99.dp))
                        .clickable { onSelectCat(id) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(lbl, color = if (sel) tokens.accent else tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("$n", color = if (sel) tokens.accent else tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                }
            }
        }

        PresetGrid(filtered, activePreset, tokens, onApplyPreset, onDeleteUserPreset)
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "A/B ชดเชยความดัง: ${if (abLoudnessMatch) "เปิด (Δ ${"%+.1f".format(abDeltaDb)} dB)" else "ปิด"}",
                color = tokens.textSecondary, fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun ToneAnd32PeqSection(
    dsp: DspConfig,
    eqCurve: FloatArray,
    spectrum64: FloatArray,
    selectedPeq: Int,
    graphLocked: Boolean,
    preAmpDb: Float,
    tokens: AuraThemeTokens,
    alpha: Float,
    onUpdateDsp: (DspConfig) -> Unit,
    onToggleLock: () -> Unit,
    onSelectPeq: (Int) -> Unit,
    onOpenAutoEq: () -> Unit
) {
    ProCard("Core Tone & Preamp Guard", "ปรับโทนหลักและระบบลดเสียงขุ่นมัว 280 Hz", tokens, alpha) {
        DspSliderRow("Bass Gain", dsp.bassDb, -12f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(bassDb = it)) }
        DspSliderRow("Bass Freq", dsp.bassFreq, 40f, 250f, " Hz", tokens) { onUpdateDsp(dsp.copy(bassFreq = it)) }
        DspSliderRow("Mid (1 kHz)", dsp.midDb, -12f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(midDb = it)) }
        DspSliderRow("Treble (10 kHz)", dsp.trebleDb, -12f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(trebleDb = it)) }
        DspSliderRow("Mud Cut (280 Hz)", dsp.mudCutDb, 0f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(mudCutDb = it)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Auto-Preamp Clipping Guard", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("ลดเกนอัตโนมัติ: ${"%.1f".format(preAmpDb)} dB", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
            Switch(checked = dsp.autoPreampOn, onCheckedChange = { onUpdateDsp(dsp.copy(autoPreampOn = it)) })
        }
        if (dsp.autoPreampOn) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(false to "ปลอดภัย (กันแตกสุด)", true to "สมดุล (ดังขึ้น)").forEach { (bal, lbl) ->
                    val sel = dsp.autoPreampBalanced == bal
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(if (sel) tokens.accent else tokens.elevated)
                            .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(8.dp))
                            .clickable { onUpdateDsp(dsp.copy(autoPreampBalanced = bal)) }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) { Text(lbl, color = if (sel) tokens.accentFg else tokens.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            Text(
                if (dsp.autoPreampBalanced) "ลดเกนตามพลังงานเพลงจริง (ไม่ต่ำกว่ายอดสูงสุด −6 dB) ดังกว่า ลิมิตเตอร์ช่วยกันแตกถ้ามีช่วงเกิน"
                else "ลดเกนเท่ายอดการยกเสียงสูงสุดทุกความถี่ รับรองไม่แตก แต่เสียงรวมอาจเบาถ้ายกหลายจุด",
                color = tokens.textMuted, fontSize = 10.sp, lineHeight = 14.sp
            )
        }
    }

    ProCard("True 32-Band Parametric EQ", "64-bit TDF-II Biquad • ลากบนกราฟหรือปรับละเอียดรายจุดได้", tokens, alpha) {
        InteractivePeqCanvas(
            bands = dsp.peqBands,
            curveDb32 = eqCurve,
            spectrum64 = spectrum64,
            selectedIdx = selectedPeq.coerceIn(0, (dsp.peqBands.size - 1).coerceAtLeast(0)),
            locked = graphLocked,
            tokens = tokens,
            onSelect = onSelectPeq,
            onDragBand = { idx, fc, g ->
                val next = dsp.peqBands.toMutableList()
                if (idx in next.indices) {
                    next[idx] = next[idx].copy(fc = fc, gainDb = g)
                    onUpdateDsp(dsp.copy(peqBands = next))
                }
            }
        )

        val isoThird = remember { floatArrayOf(20f,25f,31.5f,40f,50f,63f,80f,100f,125f,160f,200f,250f,315f,400f,500f,630f,800f,1000f,1250f,1600f,2000f,2500f,3150f,4000f,5000f,6300f,8000f,10000f,12500f,16000f,20000f) }
        val isThird = dsp.peqBands.size == 31 && dsp.peqBands.indices.all { kotlin.math.abs(dsp.peqBands[it].fc - isoThird[it]) < 0.01f }
        var savedClassic by remember { mutableStateOf<List<PeqBand>?>(null) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallActionPill("+ เพิ่มจุด PEQ (${dsp.peqBands.size}/32)", tokens.accent, tokens.accentFg, Modifier.weight(1.2f)) {
                if (dsp.peqBands.size < 32 && !isThird) {
                    val next = dsp.peqBands + PeqBand(enabled = true, type = 0, fc = 2500f, gainDb = 0f, q = 2.0f)
                    onUpdateDsp(dsp.copy(peqBands = next))
                    onSelectPeq(next.lastIndex)
                }
            }
            SmallActionPill("1/3 Oct · 31", if (isThird) tokens.accent else tokens.elevated, if (isThird) tokens.accentFg else tokens.textPrimary, Modifier.weight(1f)) {
                if (!isThird) {
                    savedClassic = dsp.peqBands
                    onUpdateDsp(dsp.copy(peqBands = isoThird.map { PeqBand(enabled = true, type = 0, fc = it, gainDb = 0f, q = 4.32f) }))
                    onSelectPeq(0)
                }
            }
            if (isThird) SmallActionPill("จุดอิสระ", tokens.elevated, tokens.textPrimary, Modifier.weight(0.9f)) {
                onUpdateDsp(dsp.copy(peqBands = savedClassic ?: listOf(PeqBand(true, 0, 1000f, 0f, 1.41f))))
                onSelectPeq(0)
            }
            SmallActionPill("Flat", tokens.elevated, tokens.textSecondary, Modifier.weight(0.6f)) {
                onUpdateDsp(dsp.copy(peqBands = dsp.peqBands.map { it.copy(gainDb = 0f) }))
            }
            SmallActionPill("AutoEQ", tokens.elevated, tokens.accent, Modifier.weight(0.7f)) { onOpenAutoEq() }
        }

        if (!isThird) dsp.peqBands.forEachIndexed { idx, b ->
            fun upd(nb: PeqBand) { val n = dsp.peqBands.toMutableList(); n[idx] = nb; onUpdateDsp(dsp.copy(peqBands = n)) }
            val sel = idx == selectedPeq
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (sel) tokens.elevated else tokens.elevated.copy(alpha = 0.55f))
                    .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                    .clickable { onSelectPeq(idx) }
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (b.enabled) tokens.accent else tokens.hairline)
                            .clickable { upd(b.copy(enabled = !b.enabled)) },
                        contentAlignment = Alignment.Center
                    ) { Text("#${idx + 1}", color = if (b.enabled) tokens.accentFg else tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(tokens.hairline)
                            .clickable { upd(b.copy(type = (b.type + 1) % PeqFilterType.entries.size)) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text(PeqFilterType.entries.first { it.code == b.type }.shortLabel.take(2), color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    Text("Fc", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    PeqNumField(b.fc, 20f, 20000f, 0, tokens, Modifier.width(60.dp)) { upd(b.copy(fc = it)) }
                    Text("Hz", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    Spacer(Modifier.weight(1f))
                    Text("Q", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    PeqNumField(b.q, 0.2f, 12f, 2, tokens, Modifier.width(52.dp)) { upd(b.copy(q = it)) }
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(tokens.hairline)
                            .clickable {
                                if (dsp.peqBands.size > 1) {
                                    val n = dsp.peqBands.toMutableList().apply { removeAt(idx) }
                                    onUpdateDsp(dsp.copy(peqBands = n)); onSelectPeq(idx.coerceIn(0, n.lastIndex))
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Close, null, tint = Color(0xFFF87171), modifier = Modifier.size(14.dp)) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = b.gainDb.coerceIn(-15f, 15f),
                        onValueChange = { upd(b.copy(gainDb = (it * 10f).roundToInt() / 10f)) },
                        valueRange = -15f..15f,
                        modifier = Modifier.weight(1f).height(24.dp)
                    )
                    Text("${if (b.gainDb >= 0) "+" else ""}${"%.1f".format(b.gainDb)} dB", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(60.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        } else {
            Text("โหมด 1/3 Oct: 31 ย่านตามมาตรฐาน ISO • เลือกย่านจากกราฟหรือแถบด้านล่าง", color = tokens.textSecondary, fontSize = 11.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dsp.peqBands.forEachIndexed { idx, band ->
                    val sel = idx == selectedPeq
                    val fcTxt = if (band.fc >= 1000f) "${"%.1f".format(band.fc / 1000f)}k" else "${band.fc.roundToInt()}"
                    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (sel) tokens.accent else tokens.elevated)
                        .clickable { onSelectPeq(idx) }.padding(horizontal = 9.dp, vertical = 6.dp)) {
                        Text("$fcTxt ${"%+.1f".format(band.gainDb)}", color = if (sel) tokens.accentFg else tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        val curIdx = selectedPeq.coerceIn(0, (dsp.peqBands.size - 1).coerceAtLeast(0))
        val band = dsp.peqBands.getOrNull(curIdx)
        if (band != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Band #${curIdx + 1} Precision Editor", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (band.enabled) "ON" else "BYPASS", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Switch(checked = band.enabled, onCheckedChange = { en ->
                        val next = dsp.peqBands.toMutableList()
                        next[curIdx] = band.copy(enabled = en)
                        onUpdateDsp(dsp.copy(peqBands = next))
                    })
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PeqFilterType.entries.forEach { ft ->
                    val sel = band.type == ft.code
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(7.dp))
                            .background(if (sel) tokens.accent else tokens.elevated)
                            .border(1.dp, tokens.hairline, RoundedCornerShape(7.dp))
                            .clickable {
                                val next = dsp.peqBands.toMutableList()
                                next[curIdx] = band.copy(type = ft.code)
                                onUpdateDsp(dsp.copy(peqBands = next))
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(ft.shortLabel, color = if (sel) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            DspLogSliderRow("Frequency (Fc)", band.fc, 20f, 20000f, " Hz", tokens) { fc ->
                val next = dsp.peqBands.toMutableList()
                next[curIdx] = band.copy(fc = fc.roundToInt().toFloat())
                onUpdateDsp(dsp.copy(peqBands = next))
            }
            DspSliderRow("Gain", band.gainDb, -15f, 15f, " dB", tokens) { g ->
                val next = dsp.peqBands.toMutableList()
                next[curIdx] = band.copy(gainDb = (g * 10f).roundToInt() / 10f)
                onUpdateDsp(dsp.copy(peqBands = next))
            }
            DspSliderRow("Q-Factor", band.q, 0.2f, 12f, "", tokens) { q ->
                val next = dsp.peqBands.toMutableList()
                next[curIdx] = band.copy(q = (q * 100f).roundToInt() / 100f)
                onUpdateDsp(dsp.copy(peqBands = next))
            }
        }
    }
}

/** Bass & Dynamics control centre: live low-end meters, boost budget with auto-safe, one-tap bass characters with an intensity macro, and a value lock. */
@Composable
private fun BassCommandCard(dsp: DspConfig, telemetry: EngineTelemetry, spectrum64: FloatArray, tokens: AuraThemeTokens, alpha: Float, onUpdateDsp: (DspConfig) -> Unit) {
    val ctx = LocalContext.current
    val locked = PeqLook.dynLocked
    val upd: (DspConfig) -> Unit = { if (!locked) onUpdateDsp(it) }
    var profile by remember { mutableStateOf("") }
    var intensity by remember { mutableFloatStateOf(0.7f) }
    // 64 log-spaced bins 20 Hz..20 kHz: <60 Hz is bins 0..10, 60-250 Hz is 11..21
    fun band(a: Int, b: Int): Float { var m = 0f; for (i in a..b) if (i < spectrum64.size) m = maxOf(m, spectrum64[i]); return m.coerceIn(0f, 1f) }
    val sub = band(0, 10); val bass = band(11, 21)
    // rough low-end boost the chain adds (dB): shelf + multiband low + sub focus + harmonic/virtual bass
    val budget = maxOf(0f, dsp.bassDb) + maxOf(0f, dsp.mbLowDb) * dsp.mbPct / 100f + dsp.subFocusPct * 0.05f + dsp.bassEnhancePct * 0.03f + dsp.vbassPct * 0.02f
    val limit = 9f
    val hot = budget > limit || telemetry.truePeakDb > -0.3f
    fun apply(name: String, k: Float) {
        val d = dsp
        upd(when (name) {
            "Tight" -> d.copy(bassDb = 2f * k, bassFreq = 80f, subFocusPct = 30f * k, subFocusHz = 70f, mudCutDb = maxOf(d.mudCutDb, 2f), bassEnhancePct = 20f * k, vbassPct = 0f, mbLowDb = 1f * k)
            "Deep" -> d.copy(bassDb = 3f * k, bassFreq = 55f, subFocusPct = 70f * k, subFocusHz = 50f, bassEnhancePct = 35f * k, vbassPct = 25f * k, mbLowDb = 2f * k)
            "Club" -> d.copy(bassDb = 4f * k, bassFreq = 70f, subFocusPct = 55f * k, subFocusHz = 60f, bassEnhancePct = 50f * k, exciterPct = 25f * k, mbLowDb = 3f * k)
            else -> d.copy(bassDb = 3f * k, bassFreq = 45f, subFocusPct = 80f * k, subFocusHz = 40f, vbassPct = 35f * k, bassEnhancePct = 25f * k, roomLowCutHz = maxOf(d.roomLowCutHz, 300f))
        })
    }
    ProCard("Bass Command", "คุมเบสและไดนามิกในที่เดียว — มิเตอร์ซับสด · งบเบสปลอดภัย · ปรับแรงด้วยแถบเดียว", tokens, alpha,
        action = {
            Row(
                Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(99.dp))
                    .background(if (locked) Color(0xFFF59E0B) else tokens.elevated)
                    .border(1.dp, if (locked) Color(0xFFF59E0B) else tokens.hairline, RoundedCornerShape(99.dp))
                    .clickable { PeqLook.dynLocked = !PeqLook.dynLocked; PeqLook.save(ctx) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, tint = if (locked) Color.Black else tokens.textSecondary, modifier = Modifier.size(16.dp))
                Text(if (locked) "ล็อก" else "ปลดล็อก", color = if (locked) Color.Black else tokens.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }) {
        if (locked) Text("ล็อกอยู่ — สไลเดอร์และปุ่มในหน้านี้ถูกกันไม่ให้เผลอแตะ กดปุ่มกุญแจเพื่อปลดล็อก", color = Color(0xFFF59E0B), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        listOf("SUB < 60 Hz" to sub, "BASS 60–250 Hz" to bass).forEach { (lbl, v) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(lbl, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.width(96.dp))
                Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(tokens.strong.copy(alpha = 0.5f))) {
                    Box(Modifier.fillMaxWidth(v).fillMaxHeight().clip(CircleShape).background(tokens.accent))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("BOOST BUDGET", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.width(96.dp))
            Box(Modifier.weight(1f).height(7.dp).clip(CircleShape).background(tokens.strong.copy(alpha = 0.5f))) {
                Box(Modifier.fillMaxWidth((budget / 14f).coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (hot) Color(0xFFE5484D) else Color(0xFF34D399)))
            }
            Text("+${"%.1f".format(budget)} dB", color = if (hot) Color(0xFFE5484D) else tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        if (hot) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (budget > limit) "เบสรวมยกเกิน ~${limit.toInt()} dB เสี่ยงแตกและลิมิตเตอร์ทำงานหนัก" else "พีคใกล้ 0 dBTP — เสี่ยงแตก",
                color = Color(0xFFE5484D), fontSize = 11.sp, modifier = Modifier.weight(1f)
            )
            SmallActionPill("Auto-safe", Color(0xFFE5484D), Color.White, Modifier) {
                val f = (limit - 1f) / maxOf(budget, 0.1f)
                upd(dsp.copy(bassDb = dsp.bassDb * f, mbLowDb = dsp.mbLowDb * f, subFocusPct = dsp.subFocusPct * f, bassEnhancePct = dsp.bassEnhancePct * f, vbassPct = dsp.vbassPct * f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Tight", "Deep", "Club", "Cinema").forEach { n ->
                ToggleTile(n, profile == n, tokens, Modifier.weight(1f)) { profile = n; apply(n, intensity) }
            }
        }
        DspSliderRow("แรงเบส (Intensity)", intensity * 100f, 0f, 120f, "%", tokens) { v ->
            intensity = v / 100f
            if (profile.isNotEmpty()) apply(profile, intensity)
        }
        Text("เลือกแนวเบสแล้วใช้แถบนี้เพิ่ม/ลดความแรงทั้งชุดพร้อมกัน — ค่าอื่นของเสียงไม่ถูกแตะ", color = tokens.textMuted, fontSize = 10.sp)
    }
}


@Composable
private fun DynamicsFullRackSection(
    dsp: DspConfig,
    telemetry: EngineTelemetry,
    selectedDynBand: Int,
    onSelectDynBand: (Int) -> Unit,
    tokens: AuraThemeTokens,
    alpha: Float,
    onUpdateDsp: (DspConfig) -> Unit
) {
    ProCard("True-Peak Limiter & Auto-Loudness", "4x Oversampled Lookahead Limiter + Target LUFS Guard", tokens, alpha) {
        ProGainReductionBar("LIMITER GAIN REDUCTION", telemetry.limGrDb, 12f, tokens)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleTile("Limiter", dsp.limiterOn, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(limiterOn = !dsp.limiterOn)) }
            ToggleTile("4x True-Peak", dsp.truePeakOn, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(truePeakOn = !dsp.truePeakOn)) }
            ToggleTile("Adaptive Rel", dsp.limAdaptive, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(limAdaptive = !dsp.limAdaptive)) }
            ToggleTile("Loud Match", dsp.loudnessMatchOn, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(loudnessMatchOn = !dsp.loudnessMatchOn)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleTile("Dither Off", dsp.ditherMode == 0, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(ditherMode = 0)) }
            ToggleTile("Dither 16-bit", dsp.ditherMode == 1, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(ditherMode = 1)) }
            ToggleTile("Dither 24-bit", dsp.ditherMode == 2, tokens, Modifier.weight(1f)) { onUpdateDsp(dsp.copy(ditherMode = 2)) }
        }
        Text("TPDF dither ท้ายสาย: ลดความเพี้ยนของเสียงเบามากตอนระบบตัดเป็น 16/24 บิต (เช่นบลูทูธ) ปิดตัวเองเมื่อเงียบสนิท", color = tokens.textMuted, fontSize = 10.sp)
        DspSliderRow("Limiter Ceiling", dsp.limiterCeilDb, -6f, -0.1f, " dBTP", tokens) { onUpdateDsp(dsp.copy(limiterCeilDb = it)) }
        DspSliderRow("Release Time", dsp.advReleaseMs, 20f, 400f, " ms", tokens) { onUpdateDsp(dsp.copy(advReleaseMs = it)) }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tokens.elevated).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Lookahead Limiter", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                Text(if (dsp.limiterOn && dsp.advLookahead) "Active" else "Off", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(if (dsp.advLookahead) tokens.accent else tokens.hairline)
                    .clickable { onUpdateDsp(dsp.copy(advLookahead = !dsp.advLookahead)) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(if (dsp.advLookahead) "ON" else "OFF", color = if (dsp.advLookahead) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        DspSliderRow("Soft Clipper Drive", dsp.limClipPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(limClipPct = it)) }
        DspSliderRow("Monitor Gain", dsp.monitorGainDb, -12f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(monitorGainDb = it)) }
        DspSliderRow("Speaker Guard HPF", dsp.speakerGuardHz, 10f, 160f, " Hz", tokens) { onUpdateDsp(dsp.copy(speakerGuardHz = it)) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(-14f to "Spotify -14", -16f to "Apple -16", -18f to "Relax -18", -23f to "EBU -23").forEach { (tgt, lbl) ->
                val sel = kotlin.math.abs(dsp.loudTargetLufs - tgt) < 0.5f && dsp.loudAutoOn
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (sel) tokens.accent else tokens.elevated)
                        .border(1.dp, tokens.hairline, RoundedCornerShape(8.dp))
                        .clickable { onUpdateDsp(dsp.copy(loudAutoOn = true, loudTargetLufs = tgt)) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(lbl, color = if (sel) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }

    ProCard("4-Band Dynamic EQ", "บีบอัดหรือชดเชยความถี่อัตโนมัติตามระดับสัญญาณจริง", tokens, alpha) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Dynamic EQ Master", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Rel Threshold", color = tokens.textSecondary, fontSize = 11.sp)
                Switch(checked = dsp.deqRelOn, onCheckedChange = { onUpdateDsp(dsp.copy(deqRelOn = it)) })
                Switch(checked = dsp.deqMasterOn, onCheckedChange = { onUpdateDsp(dsp.copy(deqMasterOn = it)) })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val liveMods = listOf(telemetry.deqDg0, telemetry.deqDg1, telemetry.deqDg2, telemetry.deqDg3)
            dsp.dynBands.forEachIndexed { idx, db ->
                val sel = idx == selectedDynBand
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (sel) tokens.accent else tokens.elevated)
                        .border(1.dp, if (db.enabled) tokens.strong else tokens.hairline, RoundedCornerShape(9.dp))
                        .clickable { onSelectDynBand(idx) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("#${idx + 1} ${db.fc.roundToInt()}Hz", color = if (sel) tokens.accentFg else tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("${"%+.1f".format(liveMods[idx])}dB", color = if (sel) tokens.accentFg else tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }
        }
        val db = dsp.dynBands[selectedDynBand.coerceIn(0, 3)]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            ToggleTile(if (db.modeBelow) "Mode: BELOW (Boost)" else "Mode: ABOVE (Cut)", db.modeBelow, tokens, Modifier.weight(1f)) {
                val next = dsp.dynBands.toMutableList()
                next[selectedDynBand] = db.copy(modeBelow = !db.modeBelow)
                onUpdateDsp(dsp.copy(dynBands = next))
            }
            Spacer(Modifier.width(8.dp))
            ToggleTile(if (db.enabled) "Band ON" else "Band OFF", db.enabled, tokens, Modifier.weight(0.7f)) {
                val next = dsp.dynBands.toMutableList()
                next[selectedDynBand] = db.copy(enabled = !db.enabled)
                onUpdateDsp(dsp.copy(dynBands = next))
            }
        }
        DspSliderRow("DynEQ Freq (Fc)", db.fc, 40f, 16000f, " Hz", tokens) { v ->
            val next = dsp.dynBands.toMutableList(); next[selectedDynBand] = db.copy(fc = v); onUpdateDsp(dsp.copy(dynBands = next))
        }
        DspSliderRow("DynEQ Range", db.rangeDb, -12f, 12f, " dB", tokens) { v ->
            val next = dsp.dynBands.toMutableList(); next[selectedDynBand] = db.copy(rangeDb = v); onUpdateDsp(dsp.copy(dynBands = next))
        }
        DspSliderRow("Threshold", db.threshDb, -48f, 0f, " dB", tokens) { v ->
            val next = dsp.dynBands.toMutableList(); next[selectedDynBand] = db.copy(threshDb = v); onUpdateDsp(dsp.copy(dynBands = next))
        }
        DspSliderRow("Q-Factor", db.q, 0.5f, 8f, "", tokens) { v ->
            val next = dsp.dynBands.toMutableList(); next[selectedDynBand] = db.copy(q = v); onUpdateDsp(dsp.copy(dynBands = next))
        }
    }

    KickSidechainCard(dsp, telemetry, tokens, alpha, onUpdateDsp)

    ProCard("Glue Bus Compressor & 3-Band LR4", "ประสานความแน่นของมิกซ์และแยกย่าน Linkwitz-Riley 4th Order", tokens, alpha) {
        ProGainReductionBar("GLUE BUS GR", telemetry.glueGrDb, 12f, tokens)
        DspSliderRow("Glue Amount", dsp.gluePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(gluePct = it)) }
        DspSliderRow("Glue Attack / Release (${dsp.glueAttackMs.roundToInt()} / ${dsp.glueReleaseMs.roundToInt()} ms)", dsp.glueMixPct, 0f, 100f, "% Mix", tokens) { onUpdateDsp(dsp.copy(glueMixPct = it)) }
        DspSliderRow("Glue Makeup Gain", dsp.glueMakeupDb, -3f, 9f, " dB", tokens) { onUpdateDsp(dsp.copy(glueMakeupDb = it)) }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { ProGainReductionBar("MB LOW", telemetry.mbGrLow, 10f, tokens) }
            Box(Modifier.weight(1f)) { ProGainReductionBar("MB MID", telemetry.mbGrMid, 10f, tokens) }
            Box(Modifier.weight(1f)) { ProGainReductionBar("MB HIGH", telemetry.mbGrHigh, 10f, tokens) }
        }
        DspSliderRow("3-Band LR4 Amount", dsp.mbPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(mbPct = it)) }
        DspSliderRow("LR4 Low Trim", dsp.mbLowDb, -6f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(mbLowDb = it)) }
        DspSliderRow("LR4 Mid Trim", dsp.mbMidDb, -6f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(mbMidDb = it)) }
        DspSliderRow("LR4 High Trim", dsp.mbHighDb, -6f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(mbHighDb = it)) }
    }

    ProCard("Harmonic Exciter, Virtual Bass & ADAA Air", "เพิ่มมวลซับเบส Missing-Fundamental และปลายแหลมใสไร้รอยหยัก", tokens, alpha) {
        DspSliderRow("Bass Enhance Shelf", dsp.bassEnhancePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(bassEnhancePct = it)) }
        DspSliderRow("Harmonic Exciter", dsp.exciterPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(exciterPct = it)) }
        DspSliderRow("Exciter Freq", dsp.exciterFreq, 60f, 220f, " Hz", tokens) { onUpdateDsp(dsp.copy(exciterFreq = it)) }
        DspSliderRow("Sub Focus (ซับอิ่มแน่น ไม่แตะเสียงร้อง)", dsp.subFocusPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(subFocusPct = it)) }
        if (dsp.subFocusPct > 0.5f) DspSliderRow("Sub Focus Frequency", dsp.subFocusHz, 30f, 140f, " Hz", tokens) { onUpdateDsp(dsp.copy(subFocusHz = it)) }
        DspSliderRow("Virtual Bass (Harmonics)", dsp.vbassPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(vbassPct = it)) }
        DspSliderRow("Virtual Bass Freq", dsp.vbassFreq, 50f, 140f, " Hz", tokens) { onUpdateDsp(dsp.copy(vbassFreq = it)) }
        DspSliderRow("ADAA Air Exciter (>5 kHz)", dsp.airPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(airPct = it)) }
    }
}

@Composable
private fun SpatialFullRackSection(
    dsp: DspConfig,
    tokens: AuraThemeTokens,
    alpha: Float,
    onUpdateDsp: (DspConfig) -> Unit
) {
    ImpulseResponseCard(tokens, alpha)
    val concertOn = dsp.roomMixPct >= 20f && dsp.widthPct >= 120f
    ProCard("Soundstage • 8-Ch Hadamard FDN Concert Hall", "มิติเวทีเสียง M/S + Haas Delay + True-Stereo Reverb", tokens, alpha) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallActionPill(
                if (concertOn) "CONCERT HALL: ON" else "CONCERT HALL: SNAPSHOT",
                if (concertOn) tokens.accent else tokens.elevated,
                if (concertOn) tokens.accentFg else tokens.textPrimary,
                Modifier.weight(1f)
            ) {
                if (concertOn) {
                    onUpdateDsp(dsp.copy(widthPct = 100f, stagePct = 50f, depthPct = 30f, heightPct = 0f, roomMixPct = 0f, roomSizePct = 100f, roomDampingPct = 35f, earlyRefPct = 20f, lateRefPct = 15f))
                } else {
                    onUpdateDsp(dsp.copy(widthPct = 132f, stagePct = 62f, depthPct = 58f, heightPct = 24f, roomMixPct = 30f, roomSizePct = 132f, roomDampingPct = 30f, earlyRefPct = 52f, lateRefPct = 44f))
                }
            }
            SmallActionPill("Reset", tokens.elevated, tokens.textSecondary, Modifier.weight(0.45f)) {
                onUpdateDsp(dsp.copy(widthPct = 100f, stagePct = 50f, depthPct = 30f, heightPct = 0f, roomMixPct = 0f, roomSizePct = 100f, roomDampingPct = 35f, earlyRefPct = 20f, lateRefPct = 15f, roomBleedPct = 0f))
            }
        }
        ConcertHallPanel(dsp, tokens, onUpdateDsp)
        DspSliderRow("Stereo Width (M/S)", dsp.widthPct, 0f, 200f, "%", tokens) { onUpdateDsp(dsp.copy(widthPct = it)) }
        DspSliderRow("Stage Distance (Haas)", dsp.stagePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(stagePct = it)) }
        DspSliderRow("Depth Front / Back", dsp.depthPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(depthPct = it)) }
        DspSliderRow("Height Spectral Cue", dsp.heightPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(heightPct = it)) }
        DspSliderRow("Concert Hall Mix", dsp.roomMixPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(roomMixPct = it)) }
        DspSliderRow("Room Size", dsp.roomSizePct, 65f, 150f, "%", tokens) { onUpdateDsp(dsp.copy(roomSizePct = it)) }
        DspSliderRow("Room Damping", dsp.roomDampingPct, 5f, 80f, "%", tokens) { onUpdateDsp(dsp.copy(roomDampingPct = it)) }
        DspSliderRow("Early / Late Reflections (${dsp.earlyRefPct.roundToInt()}%)", dsp.lateRefPct, 0f, 100f, "% Late", tokens) { onUpdateDsp(dsp.copy(lateRefPct = it)) }
        DspSliderRow("Early Reflections", dsp.earlyRefPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(earlyRefPct = it)) }
        DspSliderRow("Room Stereo Bleed", dsp.roomBleedPct, 0f, 60f, "%", tokens) { onUpdateDsp(dsp.copy(roomBleedPct = it)) }
        DspSliderRow("Reverb Low-Cut (กันเบสก้อง)", dsp.roomLowCutHz, 60f, 500f, " Hz", tokens) { onUpdateDsp(dsp.copy(roomLowCutHz = it)) }
    }

    CrossfeedCard(dsp, tokens, alpha, onUpdateDsp)
}

@Composable
private fun NeuralStemAndHardwareSection(
    dsp: DspConfig,
    telemetry: EngineTelemetry,
    scopeXy32: FloatArray,
    routeInfo: AudioRouteSnapshot,
    tokens: AuraThemeTokens,
    alpha: Float,
    onUpdateDsp: (DspConfig) -> Unit
) {
    ProCard(
        "4-Stem Matrix Mixer (Mute / Solo / Band Split)", "แยกจัดการเสียงร้อง กลอง เบส และสเตอริโอไซด์แบบเรียลไทม์", tokens, alpha,
        action = {
            val changed = dsp.stems != DspConfig().stems || dsp.stemLoHz != 220f || dsp.stemHiHz != 4000f
            Row(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (changed) tokens.accent.copy(alpha = 0.16f) else tokens.elevated)
                    .border(1.dp, if (changed) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                    .clickable { onUpdateDsp(dsp.copy(stems = DspConfig().stems, stemLoHz = 220f, stemHiHz = 4000f)) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.RestartAlt, null, tint = if (changed) tokens.accent else tokens.textMuted, modifier = Modifier.size(14.dp))
                Text("ค่าเริ่มต้น", color = if (changed) tokens.accent else tokens.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    ) {
        val loK = dsp.stemLoHz.roundToInt(); val hiK = dsp.stemHiHz.roundToInt()
        val hiTxt = if (hiK >= 1000) "%.1fk".format(hiK / 1000f) else "$hiK"
        val bandSub = listOf("Center (เสียงร้อง/กลาง) $loK–$hiTxt Hz", "Air/Hat (ฉาบ ลมหายใจ) >$hiTxt Hz", "Sub/Bass (เบส กระเดื่อง) <$loK Hz", "Stereo Side (ปลายกว้าง) $loK–$hiTxt Hz")
        Text("แยกตามย่านความถี่และตำแหน่งสเตอริโอ (ไม่ใช่ AI แยกเครื่องดนตรี) ใช้ได้ทั้งเพลงในเครื่องและตอนจับเสียงแอปอื่น · Mute/Solo/เกนเฟดนุ่ม ไม่มีเสียงคลิก", color = tokens.textMuted, fontSize = 10.sp)
        // quick presets (real stem settings, not labels)
        fun stemSet(g: List<Float> = listOf(0f, 0f, 0f, 0f), m: List<Boolean> = listOf(false, false, false, false), so: List<Boolean> = listOf(false, false, false, false)) =
            dsp.stems.mapIndexed { i, st -> st.copy(gainDb = g[i], mute = m[i], solo = so[i]) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "คาราโอเกะ" to stemSet(g = listOf(-12f, 0f, 0f, 0f), m = listOf(true, false, false, false)),
                "เน้นเสียงร้อง" to stemSet(g = listOf(4f, 0f, -3f, -3f)),
                "เบสแน่น" to stemSet(g = listOf(0f, 0f, 5f, 0f)),
                "โปร่งกว้าง" to stemSet(g = listOf(0f, 2f, 0f, 4f)),
                "เสียงร้องล้วน" to stemSet(so = listOf(true, false, false, false)),
                "ปิดเบส" to stemSet(m = listOf(false, false, true, false), g = listOf(0f, 0f, -12f, 0f))
            ).forEach { (n, st) ->
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
                        .clickable { onUpdateDsp(dsp.copy(stems = st)) }.padding(horizontal = 11.dp, vertical = 7.dp)
                ) { Text(n, color = tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        DspSliderRow("จุดตัดล่าง (เบส | กลาง)", dsp.stemLoHz, 80f, 600f, " Hz", tokens) { onUpdateDsp(dsp.copy(stemLoHz = (it / 10f).roundToInt() * 10f)) }
        DspSliderRow("จุดตัดบน (กลาง | แหลม)", dsp.stemHiHz, 2000f, 9000f, " Hz", tokens) { onUpdateDsp(dsp.copy(stemHiHz = (it / 100f).roundToInt() * 100f)) }
        val bandEnergy = listOf(telemetry.midE, telemetry.highE, telemetry.bassE, (telemetry.midE + telemetry.highE) * 0.5f)
        dsp.stems.forEachIndexed { idx, s ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(tokens.elevated)
                    .border(1.dp, if (s.solo) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.label, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(bandSub[idx], color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${"%+.1f".format(s.gainDb)} dB", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp))
                                .background(if (s.mute) Color(0xFFE5484D) else tokens.surface)
                                .border(1.dp, tokens.hairline, RoundedCornerShape(6.dp))
                                .clickable {
                                    val next = dsp.stems.toMutableList()
                                    next[idx] = s.copy(mute = !s.mute)
                                    onUpdateDsp(dsp.copy(stems = next))
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) { Text("M", color = if (s.mute) Color.White else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp))
                                .background(if (s.solo) tokens.accent else tokens.surface)
                                .border(1.dp, tokens.hairline, RoundedCornerShape(6.dp))
                                .clickable {
                                    val next = dsp.stems.toMutableList()
                                    next[idx] = s.copy(solo = !s.solo)
                                    onUpdateDsp(dsp.copy(stems = next))
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) { Text("S", color = if (s.solo) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Slider(
                    value = s.gainDb,
                    onValueChange = { g ->
                        val next = dsp.stems.toMutableList()
                        next[idx] = s.copy(gainDb = (g * 2f).roundToInt() / 2f)
                        onUpdateDsp(dsp.copy(stems = next))
                    },
                    valueRange = -12f..6f
                )
                AuraMeterBar(bandEnergy[idx], tokens, Modifier.fillMaxWidth(), 6.dp, color = if (s.mute) tokens.textMuted else tokens.accent)
            }
        }
    }

    ProCard("Vectorscope, Hardware Route & Protection", "สถานะ Oboe Low-Latency, ค่า Latency จริง และตัวกู้คืน DSP", tokens, alpha) {
        VectorscopeCanvas(scopeXy32 = scopeXy32, corr = telemetry.corr, lDb = telemetry.lDb, rDb = telemetry.rDb, tokens = tokens)
        val monCells = listOf(
            "IN / OUT LEVEL" to "${"%.0f".format(telemetry.preRmsDb)} / ${"%.0f".format(telemetry.postRmsDb)} dB",
            "LEFT / RIGHT RMS" to "${"%.0f".format(telemetry.lDb)} / ${"%.0f".format(telemetry.rDb)} dB",
            "LIMITER GR" to "${"%.1f".format(telemetry.limGrDb)} dB (${if (telemetry.limGrDb < -3f) "HOT" else "OK"})",
            "STEREO DELAY" to "${"%.1f".format(7f * dsp.roomSizePct / 100f)} ms"
        )
        monCells.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { (k, v) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(tokens.elevated).padding(8.dp)) {
                        Text(k, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                        Text(v, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        val rows = listOf(
            "Output Route" to "${routeInfo.routeName} (${routeInfo.routeKind})",
            "Audio Engine" to "${if (routeInfo.aaudio) "AAudio" else "OpenSL ES"} · ${routeInfo.sharingModeLabel()}",
            "Sample Rate / Burst" to "${routeInfo.sampleRateHz} Hz / ${routeInfo.burstFrames} frames",
            "Buffer / Round-Trip" to "${routeInfo.bufferFrames} frames (~${"%.2f".format(routeInfo.latencyMs)} ms)",
            "DSP CPU / XRuns" to "${routeInfo.dspCpuUs} μs / ${routeInfo.xRuns} xruns",
            "Pre / Post RMS" to "${"%.1f".format(telemetry.preRmsDb)} / ${"%.1f".format(telemetry.postRmsDb)} dBFS",
            "True Peak / Crest" to "${"%.1f".format(telemetry.truePeakDb)} dBTP / ${"%.1f".format(telemetry.crestFactorDb)} dB"
        )
        rows.forEach { (k, v) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(tokens.elevated)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(k, color = tokens.textSecondary, fontSize = 11.sp)
                Text(v, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Button(
            onClick = { NativeAudioBridge.rearmDsp() },
            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (telemetry.faultBypass) "FAULT DETECTED — TAP TO RE-ARM RUST DSP" else "Re-arm Rust DSP Engine",
                fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun ProCard(
    title: String, subtitle: String?, tokens: AuraThemeTokens, alpha: Float,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // Each card eases in (fade + 14 dp rise) the first time it is ever shown; scrolling back never replays it.
    val first = remember { CardSeen.seen.add(title) }
    val enter = remember { androidx.compose.animation.core.Animatable(if (first) 0f else 1f) }
    LaunchedEffect(Unit) { if (first) enter.animateTo(1f, androidx.compose.animation.core.spring(0.86f, 240f)) }
    Box(Modifier.graphicsLayer { this.alpha = enter.value; translationY = (1f - enter.value) * 14.dp.toPx() }) {
        AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(15.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) { AuraSectionTitle(title, subtitle, tokens) }
                if (action != null) { Spacer(Modifier.width(10.dp)); action() }
            }
            content()
        }
    }
}

private object CardSeen { val seen = HashSet<String>() }

@Composable
fun DspSliderRow(label: String, value: Float, min: Float, max: Float, unit: String, tokens: AuraThemeTokens, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text("${"%.1f".format(value)}$unit", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Slider(value = value, onValueChange = onChange, valueRange = min..max)
    }
}

/** Frequency slider on a log axis (same feel as the web version): 20-200 Hz gets as much travel as 2-20 kHz. */
@Composable
fun DspLogSliderRow(label: String, value: Float, min: Float, max: Float, unit: String, tokens: AuraThemeTokens, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text("${value.roundToInt()}$unit", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = kotlin.math.ln(value.coerceIn(min, max)),
            onValueChange = { onChange(kotlin.math.exp(it)) },
            valueRange = kotlin.math.ln(min)..kotlin.math.ln(max)
        )
    }
}

@Composable
private fun ToggleTile(label: String, active: Boolean, tokens: AuraThemeTokens, modifier: Modifier, onClick: () -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val bgC by animateColorAsState(if (active) tokens.accent else tokens.elevated, tween(160), label = "tileBg")
    Box(
        modifier.bounceClick { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onClick() }
            .clip(RoundedCornerShape(9.dp))
            .background(bgC)
            .border(1.dp, if (active) tokens.accent else tokens.hairline, RoundedCornerShape(9.dp))
            .padding(horizontal = 6.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SmallActionPill(text: String, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        modifier.bounceClick { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onClick() }
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SavePresetDialog(
    tokens: AuraThemeTokens,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text("บันทึก Custom Preset", color = tokens.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("ชื่อ Preset") }, singleLine = true)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("คำอธิบายสั้น (ไม่บังคับ)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onConfirm(name, desc) },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg)
            ) { Text("บันทึก") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("ยกเลิก", color = tokens.textSecondary) }
        }
    )
}

@Composable
fun AutoEqImportExportDialog(
    dsp: DspConfig,
    preAmpDb: Float,
    tokens: AuraThemeTokens,
    onDismiss: () -> Unit,
    onImport: (DspConfig, Int) -> Unit
) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(AuraPresetStorage.exportAutoEqText(dsp, preAmpDb)) }
    var status by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text("AutoEQ / EqualizerAPO (32-Pt PEQ)", color = tokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("วางค่าจาก AutoEQ.app แล้วกด Import หรือคัดลอกค่าปัจจุบันไปใช้งาน", color = tokens.textSecondary, fontSize = 11.sp)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                )
                if (status != null) {
                    Text(status!!, color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val (updated, count) = AuraPresetStorage.parseAutoEqText(text, dsp)
                    if (count > 0) {
                        onImport(updated, count)
                    } else {
                        status = "ไม่พบบรรทัด Filter ของ AutoEQ"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg)
            ) { Text("Import PEQ") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("HANAC-X AutoEQ", text))
                    status = "คัดลอกลงคลิปบอร์ดแล้ว"
                }) { Text("Copy", color = tokens.accent) }
                TextButton(onClick = onDismiss) { Text("ปิด", color = tokens.textSecondary) }
            }
        }
    )
}


// ---- Concert Hall: hall presets + decay (RT60) curve, formulas ported from the web build (chRt60 / chPre / chCurve) ----
private data class HallPreset(val label: String, val mix: Float, val size: Float, val damp: Float, val early: Float, val late: Float)
private val HALLS = listOf(
    HallPreset("CHAMBER", 18f, 75f, 40f, 55f, 30f),
    HallPreset("CONCERT", 26f, 100f, 32f, 48f, 45f),
    HallPreset("GRAND", 34f, 125f, 26f, 42f, 58f),
    HallPreset("CATHEDRAL", 42f, 150f, 18f, 28f, 75f)
)
private fun chRt60(size: Float) = 0.9f + (size.coerceIn(65f, 150f) / 100f - 0.65f) / 0.85f * 3.0f
private fun chPreMs(stage: Float, size: Float) = (4f + 16f * (stage / 100f)) * minOf(1.5f, size / 100f)

@Composable
private fun ConcertHallPanel(dsp: DspConfig, tokens: AuraThemeTokens, onUpdateDsp: (DspConfig) -> Unit) {
    val rt = chRt60(dsp.roomSizePct)
    val pre = chPreMs(dsp.stagePct, dsp.roomSizePct)
    val active = HALLS.firstOrNull {
        dsp.roomMixPct.roundToInt() == it.mix.toInt() && dsp.roomSizePct.roundToInt() == it.size.toInt() &&
            dsp.roomDampingPct.roundToInt() == it.damp.toInt() && dsp.earlyRefPct.roundToInt() == it.early.toInt() &&
            dsp.lateRefPct.roundToInt() == it.late.toInt()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HALLS.forEach { h ->
            val on = h == active
            SmallActionPill(h.label, if (on) tokens.accent else tokens.elevated, if (on) tokens.accentFg else tokens.textPrimary, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(roomMixPct = h.mix, roomSizePct = h.size, roomDampingPct = h.damp, earlyRefPct = h.early, lateRefPct = h.late))
            }
        }
    }
    val accent = tokens.accent
    val muted = tokens.textSecondary
    val mix = dsp.roomMixPct / 100f
    val opacity = 0.25f + 0.75f * minOf(1f, mix * 2.2f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(92.dp)) {
        val w = size.width; val h = size.height; val pad = 14.dp.toPx(); val tMax = 4.2f
        fun x(t: Float) = pad + (t / tMax) * (w - pad * 2)
        fun y(db: Float) = h * 0.15f + (-db / 60f) * (h * 0.68f)
        for (sec in 0..2) {
            drawLine(muted.copy(alpha = 0.18f), androidx.compose.ui.geometry.Offset(x(sec.toFloat()), h * 0.1f),
                androidx.compose.ui.geometry.Offset(x(sec.toFloat()), h * 0.82f), 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 8f)))
        }
        val lvl = -6f - (1f - minOf(1f, mix * 1.6f)) * 18f
        val tEnd = minOf(tMax, rt * 1.05f)
        val line = androidx.compose.ui.graphics.Path()
        for (i in 0..60) {
            val t = i / 60f * tEnd
            val px = x(t); val py = y(maxOf(-60f, lvl - 60f * t / rt))
            if (i == 0) line.moveTo(px, py) else line.lineTo(px, py)
        }
        val fill = androidx.compose.ui.graphics.Path().apply {
            addPath(line); lineTo(x(tEnd), h * 0.82f); lineTo(x(0f), h * 0.82f); close()
        }
        drawPath(fill, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(accent.copy(alpha = 0.34f * opacity), Color.Transparent)))
        drawPath(line, accent.copy(alpha = opacity), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        val sizeK = minOf(1.5f, dsp.roomSizePct / 100f)
        for (k in 0 until 9) {
            val t = (0.004f + 0.0045f * k) * sizeK + pre / 1000f * 0.5f
            val hh = dsp.earlyRefPct / 100f * 38f * kotlin.math.exp(-k / 4.5f) * (h / 92f)
            drawLine(accent.copy(alpha = 0.8f), androidx.compose.ui.geometry.Offset(x(t), h * 0.82f),
                androidx.compose.ui.geometry.Offset(x(t), h * 0.82f - hh), 1.5.dp.toPx())
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("RT60 ${"%.1f".format(rt)} s", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("PRE-DELAY ${pre.roundToInt()} ms", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Text("WET ${dsp.roomMixPct.roundToInt()}%", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
    }
}


// ---- Neural Insight: plain-language advice computed from the live 64-band analyzer (web: evaluateNeuralInsight) ----
private enum class InsightKind { IDLE, OK, SIB, MUD, VOCAL, BASS, DULL }

@Composable
private fun NeuralInsightCard(
    dsp: DspConfig, spectrum64: FloatArray, isPlaying: Boolean,
    tokens: AuraThemeTokens, alpha: Float, onUpdateDsp: (DspConfig) -> Unit
) {
    // Everything the polling loop reads goes through these: the loop is launched once, so reading `dsp` / `isPlaying`
    // directly would freeze them at their first value (the old card kept suggesting fixes that were already applied).
    val spec by rememberUpdatedState(spectrum64)
    val dspNow by rememberUpdatedState(dsp)
    val playingNow by rememberUpdatedState(isPlaying)
    val ictx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { NeuralAssist.load(ictx) }
    var kind by remember { mutableStateOf(InsightKind.IDLE) }
    val dev = remember { mutableStateListOf(0f, 0f, 0f, 0f, 0f) }   // dB vs overall: sib, mud, vocal, bass, air
    var appliedMsg by remember { mutableStateOf<String?>(null) }
    val bandFc = remember { DoubleArray(64) { 25.0 * Math.pow(18000.0 / 25.0, it / 63.0) } }
    fun mean(lo: Double, hi: Double): Float {
        var sum = 0f; var n = 0
        for (i in 0 until 64) if (bandFc[i] in lo..hi && i < spec.size) { sum += spec[i]; n++ }
        return if (n == 0) 0f else sum / n
    }
    LaunchedEffect(Unit) {
        var hold = IntArray(5)          // consecutive polls a condition has been true (dwell time, ~0.9 s)
        while (true) {
            kotlinx.coroutines.delay(300)
            val s = spec
            if (!playingNow || !NeuralAssist.on.value || s.size < 64) { kind = InsightKind.IDLE; hold.fill(0); for (i in 0 until 5) dev[i] = 0f; continue }
            val all = s.take(64).average().toFloat()
            if (all < 0.04f) { kind = InsightKind.IDLE; hold.fill(0); continue }
            val raw = floatArrayOf(
                mean(5000.0, 9000.0) - all, mean(150.0, 500.0) - all, mean(1000.0, 4000.0) - all,
                mean(35.0, 120.0) - all, mean(10000.0, 16000.0) - all
            )
            for (i in 0 until 5) dev[i] += 0.25f * (raw[i] * 78f - dev[i])
            val d = dspNow
            // thresholds in dB relative to the (tilt-compensated, so flat = balanced) overall level; hysteresis via hold counters
            val cond = booleanArrayOf(
                dev[0] > 7f && d.deEsserDepthDb < 4.5f,
                dev[1] > 7f && d.mudCutDb < 2.5f,
                dev[2] < -6f && d.clarityDb < 3f,
                dev[3] > 9f && d.bassDb > -2f,
                dev[4] < -12f && d.trebleDb < 2f
            )
            for (i in 0 until 5) hold[i] = if (cond[i]) minOf(hold[i] + 1, 6) else maxOf(hold[i] - 2, 0)
            val order = listOf(InsightKind.SIB, InsightKind.MUD, InsightKind.VOCAL, InsightKind.BASS, InsightKind.DULL)
            val hit = (0 until 5).firstOrNull { hold[it] >= 3 }
            kind = if (hit != null) order[hit] else InsightKind.OK
            if (hit != null) appliedMsg = null
        }
    }
    val (badge, text, action) = when (kind) {
        InsightKind.IDLE -> Triple("STANDBY", if (NeuralAssist.on.value) "รอรับสัญญาณเสียง — กดเล่นเพลงหรือเปิดวิทยุเพื่อให้ Neural Observer วิเคราะห์" else "Assist ปิดอยู่ — เปิดสวิตช์ Assist ใน Neural Observer เพื่อรับคำแนะนำ", null)
        InsightKind.OK -> Triple("BALANCED", appliedMsg ?: "สมดุลสเปกตรัมอยู่ในเกณฑ์ดี — ไม่พบเสียงเสียดหู", null)
        InsightKind.SIB -> Triple("SUGGESTION", "ซิบิลแลนซ์สูง (ย่าน 5–9 kHz เด่นกว่าภาพรวม ${"%+.0f".format(dev[0])} dB) — แนะนำเปิด De-esser 5.0 dB", "เปิด De-esser 5.0 dB")
        InsightKind.MUD -> Triple("SUGGESTION", "ย่าน Low-Mid หนาแน่น (150–500 Hz เด่นกว่าภาพรวม ${"%+.0f".format(dev[1])} dB) — แนะนำเพิ่ม Mud Cut 3.0 dB", "เพิ่ม Mud Cut 3.0 dB")
        InsightKind.VOCAL -> Triple("INFO", "เสียงร้องจมในมิกซ์ (ย่าน 1–4 kHz ต่ำกว่าภาพรวม ${"%.0f".format(-dev[2])} dB) — แนะนำเพิ่ม Vocal Clarity +3.5 dB", "เพิ่ม Vocal Clarity +3.5 dB")
        InsightKind.BASS -> Triple("SUGGESTION", "เบสล้นเกินไป (ย่าน 35–120 Hz เด่นกว่าภาพรวม ${"%+.0f".format(dev[3])} dB) — แนะนำลด Bass −2.0 dB", "ลด Bass −2.0 dB")
        InsightKind.DULL -> Triple("INFO", "เสียงทึบ ขาดอากาศ (ย่าน 10–16 kHz ต่ำกว่าภาพรวม ${"%.0f".format(-dev[4])} dB) — แนะนำเพิ่ม Treble +2.0 dB", "เพิ่ม Treble +2.0 dB")
    }
    val warnC = Color(0xFFF59E0B)
    AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = false, paddingValues = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Neural Insight · คำแนะนำเสียง", Modifier.weight(1f), color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            val hot = kind == InsightKind.SIB || kind == InsightKind.MUD || kind == InsightKind.BASS
            Text(badge, color = if (hot) warnC else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (hot) warnC.copy(alpha = 0.18f) else tokens.elevated).padding(horizontal = 8.dp, vertical = 3.dp))
        }
        Text(text, color = tokens.textSecondary, fontSize = 12.sp)
        // live deviation meters: proves the analyser is running, and shows how far each region is from "balanced"
        if (kind != InsightKind.IDLE) {
            val labels = listOf("SIB 5–9k", "MUD 150–500", "VOCAL 1–4k", "BASS 35–120", "AIR 10–16k")
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { i, lb ->
                    val v = dev[i]
                    val bad = when (i) { 0, 1 -> v > 7f; 2 -> v < -6f; 3 -> v > 9f; else -> v < -12f }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(lb, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp, modifier = Modifier.width(78.dp))
                        AuraMeterBar(v / 20f, tokens, Modifier.weight(1f), 9.dp, bipolar = true, color = if (bad) warnC else tokens.accent)
                        Text("${"%+.0f".format(v)} dB", color = if (bad) warnC else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 9.sp, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }
        if (action != null) {
            SmallActionPill(action, tokens.accent, tokens.accentFg, Modifier.fillMaxWidth()) {
                val d = dspNow
                onUpdateDsp(
                    when (kind) {
                        InsightKind.SIB -> d.copy(deEsserOn = true, deEsserDepthDb = 5f)
                        InsightKind.MUD -> d.copy(mudCutDb = 3f)
                        InsightKind.BASS -> d.copy(bassDb = (d.bassDb - 2f).coerceAtLeast(-12f))
                        InsightKind.DULL -> d.copy(trebleDb = (d.trebleDb + 2f).coerceAtMost(12f))
                        else -> d.copy(clarityDb = 3.5f)
                    }
                )
                appliedMsg = "✓ ปรับตามคำแนะนำแล้ว — กำลังวิเคราะห์ต่อ"
                kind = InsightKind.OK
            }
        }
    }
}


// ---- Impulse Response (convolution): load a .wav IR, partitioned-FFT convolver in the Rust DSP ----
@Composable
private fun ImpulseResponseCard(tokens: AuraThemeTokens, alpha: Float) {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val S = com.hanacx.aura.audio.ImpulseResponseStore
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val nm = runCatching {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "IR"
            S.scope.launch { S.load(ctx, uri, nm) }
        }
    }
    ProCard("Impulse Response · Convolution", "โหลดไฟล์ IR (.wav) เพื่อจำลองห้อง / ลำโพง / แก้เสียงหูฟัง ผ่าน FFT Convolver ใน Rust", tokens, alpha) {
        val name = S.name
        Text(
            if (S.busy) "กำลังประมวลผลไฟล์…"
            else if (name == null) "ยังไม่ได้โหลดไฟล์ IR"
            else "$name · ${S.lengthMs} ms · ${S.sourceRate / 1000f} kHz · ${if (S.channels >= 2) "Stereo" else "Mono"}",
            color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 2
        )
        S.error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 12.sp) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallActionPill("โหลดไฟล์ IR", tokens.accent, tokens.accentFg, Modifier.weight(1f)) {
                picker.launch(arrayOf("audio/x-wav", "audio/wav", "audio/wave", "audio/vnd.wave", "application/octet-stream"))
            }
            if (S.loaded) SmallActionPill("ล้าง", tokens.elevated, tokens.textPrimary, Modifier.weight(0.5f)) { S.clear(ctx) }
        }
        if (S.loaded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("เปิดใช้ Convolution", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Switch(checked = S.on, onCheckedChange = { S.setOn(ctx, it) })
            }
            DspSliderRow("Dry / Wet Mix", S.mixPct, 0f, 100f, " %", tokens) { S.setMix(ctx, it) }
            DspSliderRow("IR Trim", S.trimDb, -24f, 12f, " dB", tokens) { S.setTrim(ctx, it) }
            Text("ความยาว IR สูงสุด", color = tokens.textSecondary, fontSize = 11.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(500 to "0.5 s", 1000 to "1 s", 2000 to "2 s", 4000 to "4 s").forEach { (ms, lb) ->
                    val on = S.maxMs == ms
                    SmallActionPill(lb, if (on) tokens.accent else tokens.elevated, if (on) tokens.accentFg else tokens.textPrimary, Modifier.weight(1f)) {
                        S.scope.launch { S.setMaxMs(ctx, ms) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleTile("Normalize", S.normalize, tokens, Modifier.weight(1f)) { S.scope.launch { S.setNormalize(ctx, !S.normalize) } }
                ToggleTile("Trim Lead", S.trimLead, tokens, Modifier.weight(1f)) { S.scope.launch { S.setTrimLead(ctx, !S.trimLead) } }
            }
            Text("Latency 512 samples (≈10.7 ms @ 48 kHz) · ปิดอัตโนมัติตอนกดค้างฟังต้นฉบับ (A/B)", color = tokens.textMuted, fontSize = 10.sp)
        }
    }
}


@Composable
private fun PeqNumField(value: Float, min: Float, max: Float, decimals: Int, tokens: AuraThemeTokens, modifier: Modifier, onCommit: (Float) -> Unit) {
    val fmt = { v: Float -> if (decimals == 0) v.roundToInt().toString() else "%.${decimals}f".format(java.util.Locale.US, v) }
    var text by remember { mutableStateOf(fmt(value)) }
    var focused by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(7.dp)).background(tokens.hairline).padding(horizontal = 6.dp, vertical = 6.dp)) {
        BasicTextField(
            value = if (focused) text else fmt(value),
            onValueChange = { t ->
                text = t
                t.replace(',', '.').toFloatOrNull()?.let { onCommit(it.coerceIn(min, max)) }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = TextStyle(color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.End),
            cursorBrush = SolidColor(tokens.accent),
            modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused && !focused) text = fmt(value); focused = it.isFocused }
        )
    }
}


private data class CfPreset(val name: String, val sub: String, val level: Float, val fc: Float, val delay: Float)
private val CF_PRESETS = listOf(
    CfPreset("Light", "Jan Meier", 9.5f, 650f, 280f),
    CfPreset("Natural", "bs2b default", 4.5f, 700f, 250f),
    CfPreset("Chu Moy", "", 6f, 700f, 250f),
    CfPreset("Strong", "", 3.5f, 750f, 300f)
)
private enum class CfHpType(val label: String, val preset: Int, val re: Regex) {
    SPEAKER("ลำโพง (ปิด)", -1, Regex("speaker|hdmi|displayport|monitor|built-?in|internal|soundbar|boombox|homepod|echo|realtek|ลำโพง", RegexOption.IGNORE_CASE)),
    OPEN("ครอบหูเปิด", 0, Regex("hd\\s?-?(5\\d{2}|6\\d{2}|8\\d{2})\\b|dt\\s?-?(880|990|1990)|\\bk\\s?-?(5\\d{2}|7\\d{2})\\b|arya|\\bhe\\s?-?\\d{3}|sundara|ananda|edition\\s?xs|hifiman|ath-?(ad|r70)|r70x|t5p|grado|\\bsr\\s?\\d{3}", RegexOption.IGNORE_CASE)),
    IEM("อินเอียร์", 1, Regex("in-?ear|\\biem\\b|ear-?buds?|\\bbuds?\\b|airpods|\\bpods\\b|\\btws\\b|\\bwf-|\\bie\\s?-?\\d{2,3}\\b|\\bse\\s?-?\\d{3}\\b|\\bkz\\b|moondrop|etymotic|\\ber\\d|blessing|starfield|aria|\\bcx\\s?\\d|galaxy buds|freebuds|nothing ear|soundcore|liberty|haylou|kunten", RegexOption.IGNORE_CASE)),
    CLOSED("ครอบหูปิด", 1, Regex("\\bwh-|\\bxm\\s?-?\\d|\\bbose\\b|quietcomfort|\\bqc\\s?-?\\d|nc\\s?-?700|ath-?m\\d|\\bm50|dt\\s?-?(770|1770)|\\bk371|momentum|\\bpx\\s?-?\\d|\\bjbl\\b|headset|headphone|หูฟัง", RegexOption.IGNORE_CASE));
}

@Composable
private fun CrossfeedCard(dsp: DspConfig, tokens: AuraThemeTokens, alpha: Float, onUpdateDsp: (DspConfig) -> Unit) {
    val on = dsp.crossfeedOn
    val cross = Math.pow(10.0, -dsp.crossfeedLevelDb / 20.0).toFloat()
    val g = 20f * kotlin.math.log10(kotlin.math.max(0.05f, 1f - cross))
    // live copy so the drag handler never works on a stale config
    val cur by rememberUpdatedState(dsp)
    val upd by rememberUpdatedState(onUpdateDsp)
    var abPrev by remember { mutableStateOf<Boolean?>(null) }
    var hpName by remember { mutableStateOf("") }
    var hpMode by remember { mutableStateOf<CfHpType?>(null) }
    var hpNote by remember { mutableStateOf("") }

    fun dirDb(f: Float): Float = if (on) g / (1f + (f / dsp.crossfeedFc) * (f / dsp.crossfeedFc)) else 0f
    fun crsDb(f: Float): Float { val r = f / dsp.crossfeedFc; return -dsp.crossfeedLevelDb - 10f * kotlin.math.log10(1f + r * r * r * r) }

    fun applyHp(t: CfHpType, why: String) {
        hpMode = t
        if (t.preset < 0) {
            upd(cur.copy(crossfeedOn = false))
            hpNote = "$why → ${t.label}: ปิด Crossfeed"
        } else {
            val pr = CF_PRESETS[t.preset]
            upd(cur.copy(crossfeedOn = true, crossfeedLevelDb = pr.level, crossfeedFc = pr.fc, crossfeedDelayUs = pr.delay))
            hpNote = "$why → ${t.label}: พรีเซ็ต ${pr.name}"
        }
    }

    ProCard("Headphone Crossfeed", "ใช้กับหูฟังเท่านั้น (ถ้าใช้ลำโพงให้ปิด) • LP head-shadow + ITD delay", tokens, alpha) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (on) "เปิดอยู่ — ย่านต่ำจากแต่ละข้างไหลข้ามไปอีกหูแบบฟังจากลำโพง" else "ปิดอยู่ — แตะสวิตช์หรือลากจุดบนกราฟเพื่อเปิด",
                color = tokens.textSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f)
            )
            Switch(checked = on, onCheckedChange = { onUpdateDsp(dsp.copy(crossfeedOn = it)) })
        }

        // top-down head diagram
        Canvas(Modifier.fillMaxWidth().height(110.dp).padding(horizontal = 4.dp)) {
            val sx = size.width / 340f; val sy = size.height / 124f
            fun o(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * sx, y * sy)
            val strokeW = (1f + cross * 5f) * sx
            val col = tokens.accent.copy(alpha = if (on) 0.95f else 0.25f)
            val eff = if (on) null else androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f * sx, 12f * sx))
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW, cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = eff)
            val p1 = androidx.compose.ui.graphics.Path().apply { moveTo(62f * sx, 48f * sy); cubicTo(100f * sx, -8f * sy, 244f * sx, -10f * sy, 212f * sx, 55f * sy) }
            val p2 = androidx.compose.ui.graphics.Path().apply { moveTo(278f * sx, 76f * sy); cubicTo(240f * sx, 130f * sy, 96f * sx, 132f * sy, 128f * sx, 69f * sy) }
            drawPath(p1, col, style = st); drawPath(p2, col, style = st)
            val line = tokens.textSecondary
            drawLine(line, o(64f, 62f), o(124f, 62f), 2f * sx, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(line, o(276f, 62f), o(216f, 62f), 2f * sx, androidx.compose.ui.graphics.StrokeCap.Round)
            drawRoundRect(tokens.elevated, o(44f, 40f), androidx.compose.ui.geometry.Size(18f * sx, 44f * sy), androidx.compose.ui.geometry.CornerRadius(6f * sx))
            drawRoundRect(tokens.elevated, o(278f, 40f), androidx.compose.ui.geometry.Size(18f * sx, 44f * sy), androidx.compose.ui.geometry.CornerRadius(6f * sx))
            drawRoundRect(tokens.strong, o(44f, 40f), androidx.compose.ui.geometry.Size(18f * sx, 44f * sy), androidx.compose.ui.geometry.CornerRadius(6f * sx), style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
            drawRoundRect(tokens.strong, o(278f, 40f), androidx.compose.ui.geometry.Size(18f * sx, 44f * sy), androidx.compose.ui.geometry.CornerRadius(6f * sx), style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
            drawCircle(tokens.elevated, 36f * sx, o(170f, 62f))
            drawCircle(tokens.strong, 36f * sx, o(170f, 62f), style = androidx.compose.ui.graphics.drawscope.Stroke(1f))
        }
        Text("${dsp.crossfeedDelayUs.roundToInt()} µs  ≈ ${"%.1f".format(dsp.crossfeedDelayUs * 343f / 1e4f)} cm", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))

        // response graph: x = head-shadow cutoff, y = feed level (draggable)
        val gx0 = 34f; val gx1 = 328f; val gy0 = 14f; val gy1 = 160f; val gw = 340f; val gh = 190f
        fun xOf(f: Float) = gx0 + (gx1 - gx0) * (kotlin.math.ln(f / 20f) / kotlin.math.ln(1000f))
        fun yOf(db: Float) = gy0 + (gy1 - gy0) * (-db / 30f).coerceIn(0f, 1.2f)
        fun fOf(x: Float) = 20f * Math.pow(1000.0, ((x - gx0) / (gx1 - gx0)).toDouble().coerceIn(0.0, 1.0)).toFloat()
        fun dOf(y: Float) = -30f * (y - gy0) / (gy1 - gy0)
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(gw / gh)
                .pointerInput(Unit) {
                    fun handle(pos: androidx.compose.ui.geometry.Offset) {
                        val px = pos.x / size.width * gw; val py = pos.y / size.height * gh
                        val fc = ((fOf(px).coerceIn(300f, 1200f)) / 10f).roundToInt() * 10f
                        val lvl = (((-dOf(py) - 3.0103f).coerceIn(3f, 12f)) * 2f).roundToInt() / 2f
                        upd(cur.copy(crossfeedOn = true, crossfeedFc = fc, crossfeedLevelDb = lvl))
                    }
                    detectDragGestures(onDragStart = { handle(it) }) { change, _ -> change.consume(); handle(change.position) }
                }
        ) {
            val sx = size.width / gw; val sy = size.height / gh
            fun pt(f: Float, db: Float) = androidx.compose.ui.geometry.Offset(xOf(f) * sx, yOf(db) * sy)
            listOf(100f, 1000f, 10000f).forEach { f -> drawLine(tokens.hairline, pt(f, 0f).copy(y = gy0 * sy), pt(f, 0f).copy(y = gy1 * sy), 1f) }
            listOf(0f, -10f, -20f, -30f).forEach { d -> drawLine(tokens.hairline, androidx.compose.ui.geometry.Offset(gx0 * sx, yOf(d) * sy), androidx.compose.ui.geometry.Offset(gx1 * sx, yOf(d) * sy), 1f) }
            val dir = androidx.compose.ui.graphics.Path(); val crs = androidx.compose.ui.graphics.Path()
            for (i in 0..120) {
                val f = 20f * Math.pow(1000.0, i / 120.0).toFloat()
                val a = pt(f, dirDb(f)); val b = pt(f, crsDb(f))
                if (i == 0) { dir.moveTo(a.x, a.y); crs.moveTo(b.x, b.y) } else { dir.lineTo(a.x, a.y); crs.lineTo(b.x, b.y) }
            }
            val fill = androidx.compose.ui.graphics.Path().apply { addPath(crs); lineTo(gx1 * sx, gy1 * sy); lineTo(gx0 * sx, gy1 * sy); close() }
            drawPath(fill, tokens.accent.copy(alpha = if (on) 0.16f else 0.06f))
            drawPath(dir, tokens.textSecondary, style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f * sx, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
            drawPath(crs, tokens.accent, style = androidx.compose.ui.graphics.drawscope.Stroke(2.4f * sx, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            val hxy = pt(dsp.crossfeedFc, -(dsp.crossfeedLevelDb + 3.0103f))
            drawLine(tokens.accent.copy(alpha = 0.55f), hxy.copy(y = gy0 * sy), hxy.copy(y = gy1 * sy), 1f)
            drawCircle(tokens.accent.copy(alpha = 0.2f), 15f * sx, hxy)
            drawCircle(tokens.accent, 6.5f * sx, hxy)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("┄ เสียงตรง (หูข้างเดียวกัน)", color = tokens.textSecondary, fontSize = 10.sp)
            Text("━ เสียงข้ามหู · ลากจุดเพื่อปรับ", color = tokens.accent, fontSize = 10.sp)
        }

        // hold-to-compare
        val held = abPrev != null
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (held) tokens.accent else tokens.elevated)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        if (abPrev == null) { abPrev = cur.crossfeedOn; upd(cur.copy(crossfeedOn = !cur.crossfeedOn)) }
                        try { tryAwaitRelease() } finally {
                            abPrev?.let { upd(cur.copy(crossfeedOn = it)) }; abPrev = null
                        }
                    })
                }
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (held) (if (dsp.crossfeedOn) "กำลังฟังแบบมี Crossfeed" else "กำลังฟังต้นฉบับ")
                else if (on) "กดค้างเพื่อฟังต้นฉบับ (ไม่มี Crossfeed)" else "กดค้างเพื่อฟังแบบมี Crossfeed",
                color = if (held) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
        }

        // presets
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CF_PRESETS.forEach { pr ->
                val act = pr.level == dsp.crossfeedLevelDb && pr.fc == dsp.crossfeedFc && pr.delay == dsp.crossfeedDelayUs
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (act) tokens.accent else tokens.elevated)
                        .border(1.dp, tokens.hairline, RoundedCornerShape(9.dp))
                        .clickable { onUpdateDsp(dsp.copy(crossfeedOn = true, crossfeedLevelDb = pr.level, crossfeedFc = pr.fc, crossfeedDelayUs = pr.delay)) }
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(pr.name, color = if (act) tokens.accentFg else tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (pr.sub.isNotEmpty()) Text(pr.sub, color = if (act) tokens.accentFg else tokens.textSecondary, fontSize = 9.sp, maxLines = 1)
                    Text("-${"%.1f".format(pr.level)} dB · ${pr.fc.roundToInt()} Hz", color = if (act) tokens.accentFg else tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 8.sp, maxLines = 1)
                }
            }
        }

        DspSliderRow("Feed level  (น้อย = ผสมแรง · มาก = ผสมเบา)", dsp.crossfeedLevelDb, 3f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(crossfeedLevelDb = (it * 2f).roundToInt() / 2f)) }
        DspSliderRow("Head-shadow cutoff  (มาตรฐาน ≈ 700 Hz)", dsp.crossfeedFc, 300f, 1200f, " Hz", tokens) { onUpdateDsp(dsp.copy(crossfeedFc = (it / 10f).roundToInt() * 10f)) }
        DspSliderRow("Interaural delay  (≈ ${"%.1f".format(dsp.crossfeedDelayUs * 343f / 1e4f)} cm ทางอ้อมรอบศีรษะ)", dsp.crossfeedDelayUs, 0f, 600f, " µs", tokens) { onUpdateDsp(dsp.copy(crossfeedDelayUs = (it / 10f).roundToInt() * 10f)) }

        // channel separation readout (calculated from the settings, not measured)
        Text("ถ้ามีเสียงอยู่ซ้ายสุด หูแต่ละข้างได้ยินเท่าไร", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        listOf(dsp.crossfeedFc / 4f, dsp.crossfeedFc, dsp.crossfeedFc * 4f).forEach { f ->
            val d = dirDb(f); val c = crsDb(f); val sep = d - c
            fun pct(db: Float) = ((1f + db / 30f).coerceIn(0f, 1f))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (f >= 1000f) "${"%.1f".format(f / 1000f)} kHz" else "${(f / 10f).roundToInt() * 10} Hz", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.width(58.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    AuraMeterBar(pct(d), tokens, Modifier.fillMaxWidth(), 6.dp, color = tokens.textSecondary)
                    AuraMeterBar(if (on) pct(c) else 0f, tokens, Modifier.fillMaxWidth(), 6.dp)
                }
                Text(if (on) (if (sep > 40f) "> 40 dB" else "${"%.1f".format(sep)} dB") else "—", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.width(60.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
        Text("แถบเทา = หูซ้าย · แถบสี = หูขวา · คำนวณจากค่าที่ตั้งไว้ ไม่ใช่การวัดเสียงจริง", color = tokens.textMuted, fontSize = 10.sp)

        // headphone match
        Text("จับคู่ตามรุ่นหูฟัง", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(tokens.hairline).padding(horizontal = 10.dp, vertical = 9.dp)) {
                if (hpName.isEmpty()) Text("ค้นหารุ่น เช่น GK Kunten, HD 650", color = tokens.textMuted, fontSize = 11.sp)
                BasicTextField(
                    value = hpName, onValueChange = { hpName = it }, singleLine = true,
                    textStyle = TextStyle(color = tokens.textPrimary, fontSize = 12.sp),
                    cursorBrush = SolidColor(tokens.accent), modifier = Modifier.fillMaxWidth()
                )
            }
            SmallActionPill("ตรวจจับ", tokens.accent, tokens.accentFg, Modifier) {
                val t = CfHpType.entries.firstOrNull { it.re.containsMatchIn(hpName) }
                if (t != null) applyHp(t, hpName.trim()) else hpNote = "ไม่รู้จักรุ่นนี้ — เลือกประเภทหูฟังด้านล่างแทน"
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CfHpType.entries.forEach { t ->
                val sel = hpMode == t
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (sel) tokens.accent else tokens.elevated)
                        .border(1.dp, tokens.hairline, RoundedCornerShape(8.dp))
                        .clickable { applyHp(t, "เลือกเอง") }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { Text(t.label, color = if (sel) tokens.accentFg else tokens.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
            }
        }
        if (hpNote.isNotEmpty()) Text(hpNote, color = tokens.textSecondary, fontSize = 11.sp)
        Text("ค่าที่ตั้งเป็นจุดเริ่มต้นตามประเภทหูฟัง ไม่ใช่ค่าวัดรายรุ่น", color = tokens.textMuted, fontSize = 10.sp)
    }
}


/** Master switch for Neural Insight hints (persisted). Off = no analysis, no suggestions. */
object NeuralAssist {
    val on = mutableStateOf(true)
    private var loaded = false
    fun load(ctx: android.content.Context) {
        if (loaded) return
        loaded = true
        on.value = ctx.getSharedPreferences("hx_diag", 0).getBoolean("assist", true)
    }
    fun set(ctx: android.content.Context, v: Boolean) {
        on.value = v
        ctx.getSharedPreferences("hx_diag", 0).edit().putBoolean("assist", v).apply()
    }
}

/** Neural Observer: 8 read-only gauges derived from the live spectrum and telemetry (no PCM is touched). */
@Composable
private fun NeuralObserverCard(
    telemetry: EngineTelemetry, spectrum64: FloatArray, isPlaying: Boolean, tokens: AuraThemeTokens, alpha: Float
) {
    val spec by rememberUpdatedState(spectrum64)
    val tel by rememberUpdatedState(telemetry)
    val actx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { NeuralAssist.load(actx) }
    val assist by NeuralAssist.on
    val labels = listOf("Tonal Attention", "Temporal Novelty", "Temporal Persistence", "Competition Selectivity",
        "Stereo Asymmetry", "Noise Attention", "Band Sensitivity", "Evidence Strength")
    var vals by remember { mutableStateOf(FloatArray(8)) }
    LaunchedEffect(isPlaying) {
        var prev = FloatArray(64)
        var nov = 0f
        while (true) {
            kotlinx.coroutines.delay(120)
            val sp = spec; val t = tel
            if (!isPlaying || sp.size < 64) { vals = FloatArray(8) { vals[it] * 0.85f }; continue }
            val mean = sp.take(64).average().toFloat().coerceAtLeast(1e-4f)
            val mx = sp.take(64).max()
            var diff = 0f; for (i in 0 until 64) diff += abs(sp[i] - prev[i]); diff /= 64f
            prev = sp.copyOf(64)
            nov += (diff * 12f - nov) * 0.35f
            val hf = (44 until 64).map { sp[it] }.average().toFloat()
            val flat = hf / mean
            val peak = sp.take(64).map { it }.sorted().takeLast(6).average().toFloat()
            val e = floatArrayOf(t.bassE, t.midE, t.highE)
            val em = e.average().toFloat(); val ev = e.map { (it - em) * (it - em) }.average().toFloat()
            val n = floatArrayOf(
                ((mx - mean) * 1.6f), nov, 1f - nov, ((peak - mean) * 2.2f),
                (abs(t.lDb - t.rDb) / 12f + (1f - t.corr) * 0.5f), (flat - 0.6f) * 1.5f + hf * 0.5f,
                sqrt(ev) * 3f, ((t.preRmsDb + 60f) / 45f)
            )
            val old = vals
            vals = FloatArray(8) { old[it] + ((n[it].coerceIn(0f, 1f) * 100f) - old[it]) * 0.3f }
        }
    }
    ProCard("Neural Observer (Read-Only)", "วิเคราะห์ลักษณะเสียงคู่ขนาน ไม่แก้ไข PCM โดยตรง • คำนวณจากสเปกตรัมสดและเทเลเมทรี", tokens, alpha) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Assist: ${if (assist) "PERMITTED" else "OFF"}", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(if (assist) tokens.accent else tokens.hairline)
                    .clickable { NeuralAssist.set(actx, !assist) }.padding(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(if (assist) "ON" else "OFF", color = if (assist) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        }
        labels.forEachIndexed { i, lbl ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(lbl, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                    Text("${vals[i].roundToInt()}%", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
                AuraMeterBar(vals[i] / 100f, tokens, Modifier.fillMaxWidth(), 8.dp)
            }
        }
        Text("Worker: ${if (isPlaying) "ทำงาน (ขนาน)" else "ว่าง"} • ค่าเป็นดัชนีประมาณจากสัญญาณจริง ไม่ใช่โมเดล neural", color = tokens.textMuted, fontSize = 10.sp)
    }
}


// ---- 10 main rotary knobs: every one shows its real filter shape / amount and a plain-language effect line ----

private fun xHz(x: Float) = 20f * Math.pow(1000.0, x.toDouble()).toFloat()          // 20 Hz .. 20 kHz, log axis
private fun octDist(f: Float, fc: Float) = (kotlin.math.ln(f / fc) / kotlin.math.ln(2f))
private fun bellDb(x: Float, fc: Float, g: Float, oct: Float): Float { val d = octDist(xHz(x), fc) / oct; return g * kotlin.math.exp(-d * d) }
private fun lowShelfDb(x: Float, fc: Float, g: Float): Float = g / (1f + kotlin.math.exp(octDist(xHz(x), fc) * 3f))
private fun highShelfDb(x: Float, fc: Float, g: Float): Float = g / (1f + kotlin.math.exp(-octDist(xHz(x), fc) * 3f))

@Composable
private fun MainKnobGrid(dsp: DspConfig, tokens: AuraThemeTokens, onUpdate: (DspConfig) -> Unit) {
    fun db(v: Float, up: String, down: String) = if (kotlin.math.abs(v) < 0.5f) "" else if (v > 0) up else down
    val ceilDef = DspConfig().limiterCeilDb
    val cells: List<@Composable () -> Unit> = listOf(
        { AuraRotaryKnob("Bass", dsp.bassDb, -12f, 12f, 0f, " dB", "${dsp.bassFreq.toInt()} Hz", tokens,
            curve = { x -> lowShelfDb(x, dsp.bassFreq, dsp.bassDb) }, fx = db(dsp.bassDb, "เบสหนักแน่นขึ้น", "เบสเบาบางลง")) { onUpdate(dsp.copy(bassDb = it)) } },
        { AuraRotaryKnob("Vocal Clarity", dsp.clarityDb, -6f, 9f, 0f, " dB", "2.8 kHz", tokens,
            curve = { x -> bellDb(x, 2800f, dsp.clarityDb, 1.0f) }, fx = db(dsp.clarityDb, "เสียงร้องชัดขึ้น", "เสียงร้องนุ่มถอยหลัง")) { onUpdate(dsp.copy(clarityDb = it)) } },
        { AuraRotaryKnob("Mid", dsp.midDb, -12f, 12f, 0f, " dB", "1 kHz • Body", tokens,
            curve = { x -> bellDb(x, 1000f, dsp.midDb, 1.2f) }, fx = db(dsp.midDb, "เสียงกลางเด่นเต็ม", "เสียงกลางโปร่งขึ้น")) { onUpdate(dsp.copy(midDb = it)) } },
        { AuraRotaryKnob("Treble", dsp.trebleDb, -12f, 12f, 0f, " dB", "10 kHz • Shelf", tokens,
            curve = { x -> highShelfDb(x, 10000f, dsp.trebleDb) }, fx = db(dsp.trebleDb, "แหลมสว่างพราว", "แหลมนุ่มลง")) { onUpdate(dsp.copy(trebleDb = it)) } },
        { AuraRotaryKnob("Mud Cut", dsp.mudCutDb, 0f, 12f, 0f, " dB", "280 Hz • ตัดอื้อ", tokens,
            curve = { x -> bellDb(x, 280f, -dsp.mudCutDb, 0.9f) }, fx = if (dsp.mudCutDb > 0.5f) "ลดเสียงอื้อ ใสขึ้น" else "") { onUpdate(dsp.copy(mudCutDb = it)) } },
        { AuraRotaryKnob("Stereo Width", dsp.widthPct, 0f, 200f, 100f, "%", "M/S", tokens,
            fx = if (dsp.widthPct > 105f) "เวทีกว้างขึ้น" else if (dsp.widthPct < 95f) "แคบลง → โมโน" else "") { onUpdate(dsp.copy(widthPct = it)) } },
        { AuraRotaryKnob("Room Mix", dsp.roomMixPct, 0f, 100f, 0f, "%", "Hall IR", tokens,
            fx = if (dsp.roomMixPct > 3f) "ก้องห้องคอนเสิร์ต" else "") { onUpdate(dsp.copy(roomMixPct = it)) } },
        { AuraRotaryKnob("Warmth", dsp.exciterWarmthPct, 0f, 100f, 0f, "%", "Tube", tokens,
            fx = if (dsp.exciterWarmthPct > 3f) "อุ่นแบบหลอดสูญญากาศ" else "") { onUpdate(dsp.copy(exciterWarmthPct = it)) } },
        { AuraRotaryKnob("Air", dsp.airPct, 0f, 100f, 0f, "%", "5 kHz+ • Sparkle", tokens,
            fx = if (dsp.airPct > 3f) "ประกายสูงโปร่งใส" else "") { onUpdate(dsp.copy(airPct = it)) } },
        { AuraRotaryKnob("Ceiling", dsp.limiterCeilDb, -6f, 0f, ceilDef, " dB", "Limiter", tokens,
            fx = if (dsp.limiterCeilDb < ceilDef - 0.3f) "จำกัดพีคที่ ${"%.1f".format(dsp.limiterCeilDb)} dB" else "") { onUpdate(dsp.copy(limiterCeilDb = it)) } }
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cells.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c -> Box(Modifier.weight(1f)) { c() } }
            }
        }
    }
}


// ------------------------------------------------------------------ Plugin Rack

@Composable
private fun RackSwitch(on: Boolean, tokens: AuraThemeTokens, onToggle: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) tokens.accent else tokens.hairline).clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { Text(if (on) "ON" else "OFF", color = if (on) tokens.accentFg else tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PluginRackSection(dsp: DspConfig, tokens: AuraThemeTokens, alpha: Float, onUpdateDsp: (DspConfig) -> Unit) {
    ProCard("Rack Master", "เปิด/ปิดทั้งแร็คในปุ่มเดียว เพื่อเทียบก่อน-หลัง", tokens, alpha,
        action = { RackSwitch(dsp.rackOn, tokens) { onUpdateDsp(dsp.copy(rackOn = !dsp.rackOn)) } }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Level Match (ปรับความดังให้เท่าเดิม)", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("เปิดตอนเทียบ A/B จะได้ฟังว่าดีขึ้นจริง ไม่ใช่แค่ดังขึ้น · ถ้าใช้ Sub Focus เพิ่มเบส ให้ปิดข้อนี้ ไม่งั้นเสียงร้องจะเบาลง", color = tokens.textMuted, fontSize = 10.sp)
            }
            RackSwitch(dsp.rackLevelMatch, tokens) { onUpdateDsp(dsp.copy(rackLevelMatch = !dsp.rackLevelMatch)) }
        }
        if (!dsp.rackOn) Text("แร็คปิดอยู่ — ทุกโมดูลด้านล่างไม่มีผลกับเสียง", color = Color(0xFFF59E0B), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }

    // One-tap looks. They only set the rack modules; the rest of the chain is left as the user has it.
    ProCard("Plugin Rack", "โมดูลเสียงเปิด/ปิดได้ ปรับละเอียดได้ — Vocal Ensemble · Sub Focus · Tape · Mid/Side", tokens, alpha) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallActionPill("Choir Stage", tokens.accent, tokens.accentFg, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(ensMixPct = 45f, ensVoices = 8f, ensPitchCents = 16f, ensTimeMs = 28f, ensWidthPct = 85f, ensTimbrePct = 70f, roomMixPct = maxOf(dsp.roomMixPct, 18f), roomLowCutHz = maxOf(dsp.roomLowCutHz, 300f)))
            }
            SmallActionPill("Full Bass", tokens.elevated, tokens.textPrimary, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(subFocusPct = 60f, subFocusHz = 65f, roomLowCutHz = maxOf(dsp.roomLowCutHz, 320f), msMonoHz = 120f))
            }
            SmallActionPill("Vintage Tape", tokens.elevated, tokens.textPrimary, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(tapeMixPct = 70f, tapeDrivePct = 40f, tapeBumpDb = 2f, tapeToneHz = 11000f))
            }
            SmallActionPill("Wide Stage", tokens.elevated, tokens.textPrimary, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(msWidthPct = 135f, msEnhancePct = 45f, msMonoHz = 120f))
            }
            SmallActionPill("Reset", tokens.elevated, tokens.textSecondary, Modifier.weight(0.7f)) {
                val d = DspConfig()
                onUpdateDsp(dsp.copy(
                    ensMixPct = d.ensMixPct, ensVoices = d.ensVoices, ensPitchCents = d.ensPitchCents, ensTimeMs = d.ensTimeMs, ensWidthPct = d.ensWidthPct,
                    tapeDrivePct = d.tapeDrivePct, tapeToneHz = d.tapeToneHz, voxExcPct = d.voxExcPct, loudPct = d.loudPct, loudPhon = d.loudPhon, tapeBumpDb = d.tapeBumpDb, tapeMixPct = d.tapeMixPct,
                    msWidthPct = d.msWidthPct, msMonoHz = d.msMonoHz, ensTimbrePct = d.ensTimbrePct, tapeWarmPct = d.tapeWarmPct, msEnhancePct = d.msEnhancePct, subFocusPct = d.subFocusPct, subFocusHz = d.subFocusHz
                ))
            }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallActionPill("Night Listening", tokens.elevated, tokens.textPrimary, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(loudPct = 70f, loudPhon = 55f, subFocusPct = maxOf(dsp.subFocusPct, 25f), voxExcPct = maxOf(dsp.voxExcPct, 20f)))
            }
            SmallActionPill("Warm Vocal", tokens.elevated, tokens.textPrimary, Modifier.weight(1f)) {
                onUpdateDsp(dsp.copy(voxExcPct = 35f, tapeMixPct = 40f, tapeDrivePct = 25f, tapeWarmPct = 50f, tapeBumpDb = 1f, tapeToneHz = 13000f))
            }
        }
        }
    }

    ProCard("Vocal Ensemble", "ทำเสียงร้องเป็นคอรัสหลายคน — เพี้ยน/หน่วงเล็กน้อยต่อคน กระจายซ้ายขวา (ใช้ย่านเสียงร้อง 200 Hz–5 kHz)", tokens, alpha,
        action = { RackSwitch(dsp.ensMixPct > 0.5f, tokens) { onUpdateDsp(dsp.copy(ensMixPct = if (dsp.ensMixPct > 0.5f) 0f else 40f)) } }) {
        DspSliderRow("Mix", dsp.ensMixPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(ensMixPct = it)) }
        if (dsp.ensMixPct > 0.5f) {
            DspSliderRow("Voices (จำนวนนักร้อง)", dsp.ensVoices, 2f, 8f, "", tokens) { onUpdateDsp(dsp.copy(ensVoices = it.roundToInt().toFloat())) }
            DspSliderRow("Pitch Drift", dsp.ensPitchCents, 0f, 40f, " cent", tokens) { onUpdateDsp(dsp.copy(ensPitchCents = it)) }
            DspSliderRow("Timing Drift", dsp.ensTimeMs, 0f, 40f, " ms", tokens) { onUpdateDsp(dsp.copy(ensTimeMs = it)) }
            DspSliderRow("Width", dsp.ensWidthPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(ensWidthPct = it)) }
            DspSliderRow("Voice Character (ความต่างของเสียงแต่ละคน)", dsp.ensTimbrePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(ensTimbrePct = it)) }
        }
    }

    ProCard("Sub Focus", "ซับอิ่มแน่น ไม่แตะเสียงร้อง", tokens, alpha,
        action = { RackSwitch(dsp.subFocusPct > 0.5f, tokens) { onUpdateDsp(dsp.copy(subFocusPct = if (dsp.subFocusPct > 0.5f) 0f else 50f)) } }) {
        DspSliderRow("Amount", dsp.subFocusPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(subFocusPct = it)) }
        if (dsp.subFocusPct > 0.5f) DspSliderRow("Focus Frequency", dsp.subFocusHz, 30f, 140f, " Hz", tokens) { onUpdateDsp(dsp.copy(subFocusHz = it)) }
        DspSliderRow("Reverb Low-Cut (กันเบสก้อง)", dsp.roomLowCutHz, 60f, 500f, " Hz", tokens) { onUpdateDsp(dsp.copy(roomLowCutHz = it)) }
    }

    ProCard("Tape / Tube Warmth", "ความอุ่นแบบเทป: saturation + head bump + ตัดแหลมนุ่ม", tokens, alpha,
        action = { RackSwitch(dsp.tapeMixPct > 0.5f, tokens) { onUpdateDsp(dsp.copy(tapeMixPct = if (dsp.tapeMixPct > 0.5f) 0f else 60f)) } }) {
        DspSliderRow("Mix", dsp.tapeMixPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(tapeMixPct = it)) }
        if (dsp.tapeMixPct > 0.5f) {
            DspSliderRow("Drive", dsp.tapeDrivePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(tapeDrivePct = it)) }
            DspSliderRow("Head Bump (เบสนูนแบบเทป)", dsp.tapeBumpDb, 0f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(tapeBumpDb = it)) }
            DspSliderRow("Warmth (ฮาร์มอนิกคู่ แบบหลอด/เทป)", dsp.tapeWarmPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(tapeWarmPct = it)) }
            DspLogSliderRow("Tone (ตัดแหลม)", dsp.tapeToneHz, 2000f, 20000f, " Hz", tokens) { onUpdateDsp(dsp.copy(tapeToneHz = it)) }
        }
    }

    ProCard("Vocal Exciter", "เติมประกายและความใสให้เสียงร้อง (2.5–7 kHz) ด้วยฮาร์มอนิกเบาๆ ไม่ยกแหลมทั้งเพลง", tokens, alpha,
        action = { RackSwitch(dsp.voxExcPct > 0.5f, tokens) { onUpdateDsp(dsp.copy(voxExcPct = if (dsp.voxExcPct > 0.5f) 0f else 40f)) } }) {
        DspSliderRow("Amount", dsp.voxExcPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(voxExcPct = it)) }
    }

    ProCard("Dynamic Loudness", "ชดเชยหูไม่ไวเบส/แหลมตอนฟังเบา (Equal-Loudness) — ยิ่งฟังเบา ยิ่งเติมมาก", tokens, alpha,
        action = { RackSwitch(dsp.loudPct > 0.5f, tokens) { onUpdateDsp(dsp.copy(loudPct = if (dsp.loudPct > 0.5f) 0f else 70f)) } }) {
        DspSliderRow("Amount", dsp.loudPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(loudPct = it)) }
        if (dsp.loudPct > 0.5f) {
            DspSliderRow("ระดับที่ฟังอยู่ (85 = ดังมาก/ไม่ชดเชย, 40 = เบามาก)", dsp.loudPhon, 40f, 85f, " phon", tokens) { onUpdateDsp(dsp.copy(loudPhon = it)) }
            Text("แอปไม่รู้ว่าคุณหมุนวอลลุ่มเครื่องไว้เท่าไร จึงให้ตั้งระดับเอง: ฟังเบาตอนกลางคืน ลองตั้ง 50–60", color = tokens.textMuted, fontSize = 10.sp)
        }
    }

    ProCard("Mid/Side Widener", "ขยายเวทีด้วยสัญญาณ Side เท่านั้น — เสียงร้องกลางไม่ขยับ เบสคงอยู่กลางได้", tokens, alpha,
        action = { RackSwitch(kotlin.math.abs(dsp.msWidthPct - 100f) > 1f || dsp.msMonoHz >= 20f || dsp.msEnhancePct > 0.5f, tokens) { onUpdateDsp(dsp.copy(msWidthPct = 100f, msMonoHz = 0f, msEnhancePct = 0f)) } }) {
        DspSliderRow("Width", dsp.msWidthPct, 0f, 200f, "%", tokens) { onUpdateDsp(dsp.copy(msWidthPct = it)) }
        DspSliderRow("Enhance (สร้างความกว้างให้เพลงโมโน/แคบ)", dsp.msEnhancePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(msEnhancePct = it)) }
        DspSliderRow("Bass Mono ต่ำกว่า (0 = ปิด)", dsp.msMonoHz, 0f, 300f, " Hz", tokens) { onUpdateDsp(dsp.copy(msMonoHz = if (it < 20f) 0f else it)) }
    }
}
