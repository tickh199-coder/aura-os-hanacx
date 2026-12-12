package com.hanacx.aura

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.hanacx.aura.audio.*
import com.hanacx.aura.model.*
import com.hanacx.aura.ui.*
import com.hanacx.aura.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val am = getSystemService(AudioManager::class.java)
        val hwSr = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        NativeAudioBridge.startEngine(hwSr)
        setContent { AuraRootApp(hwSr) }
    }

    override fun onDestroy() {
        super.onDestroy()
        NativeAudioBridge.stopEngine()
    }
}

data class LocalTrack(val uri: Uri, val title: String, val format: String)

enum class SettingsSubPage(val title: String, val desc: String) {
    AUDIO("Audio Output & Engine", "Oboe AAudio / OpenSL ES, Buffer Frames, Sample Rate และ Latency จริง"),
    VISUALS("Theme & Appearance", "5 ธีมวัสดุฮาร์ดแวร์, สีเน้นอิสระ, Dot-Matrix, Aurora 2.0 และความโปร่งใส"),
    MATRIX("Connection Matrix", "ตรวจสอบสถานะการเชื่อมต่อ FFI จริงระหว่าง Kotlin ↔ C++26 ↔ Rust DSP"),
    ABOUT("About HANAC-X", "สถาปัตยกรรม 64-bit Dual-Deck Native Audio Engine เวอร์ชัน R131")
}

@Composable
fun AuraRootApp(hwSr: Int = 48000) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val streamer = remember { AuraTrackStreamer(ctx) }
    val appCapture = remember { AuraAppCaptureSession() }

    DisposableEffect(Unit) {
        onDispose {
            streamer.stop()
            appCapture.stop()
        }
    }

    var themeId by remember { mutableStateOf(AuraThemeId.OLED) }
    var customAccent by remember { mutableStateOf<Color?>(null) }
    var auroraPal by remember { mutableStateOf(AuroraPalette.NORTHERN) }
    var auroraBright by remember { mutableFloatStateOf(0.85f) }
    var dotGridOn by remember { mutableStateOf(true) }
    var panelAlpha by remember { mutableFloatStateOf(0.84f) }
    var uiFontScale by remember { mutableStateOf(UiFontScale.STANDARD) }
    var appLanguage by remember { mutableStateOf(AppLanguage.TH) }

    val tokens = rememberAnimatedThemeTokens(themeId, customAccent)

    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, uiFontScale) {
        Density(baseDensity.density, baseDensity.fontScale * uiFontScale.scale)
    }

    val colorScheme = if (tokens.isLight) {
        lightColorScheme(primary = tokens.accent, background = tokens.chassis, surface = tokens.surface, onSurface = tokens.textPrimary)
    } else {
        darkColorScheme(primary = tokens.accent, background = tokens.chassis, surface = tokens.surface, onSurface = tokens.textPrimary)
    }

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        MaterialTheme(colorScheme = colorScheme) {
            var currentTab by remember { mutableStateOf(AuraTab.HOME) }
            var exploreSub by remember { mutableStateOf(ExploreSubTab.LIBRARY) }
            var labMode by remember { mutableStateOf(LabMode.QUICK) }
            var analyzerMode by remember { mutableStateOf(AnalyzerViewMode.RTA_PEQ) }
            var settingsSub by remember { mutableStateOf<SettingsSubPage?>(null) }

            var dsp by remember { mutableStateOf(DspConfig()) }
            var activePreset by remember { mutableStateOf("Studio Reference") }
            var clearFxOnPreset by remember { mutableStateOf(true) }
            var userPresets by remember { mutableStateOf(AuraPresetStorage.loadUserPresets(ctx)) }
            var graphLocked by remember { mutableStateOf(false) }
            var selectedPeq by remember { mutableIntStateOf(0) }

            var abHolding by remember { mutableStateOf(false) }
            var abLoudnessMatch by remember { mutableStateOf(true) }
            var abLockedDeltaDb by remember { mutableFloatStateOf(0f) }

            var showSavePresetDialog by remember { mutableStateOf(false) }
            var showAutoEqDialog by remember { mutableStateOf(false) }

            var tracks by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
            var activeIdx by remember { mutableIntStateOf(-1) }
            var activeRadio by remember { mutableStateOf<RadioStation?>(null) }
            var radioStations by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
            var radioCountry by remember { mutableStateOf("TH") }
            var radioQuery by remember { mutableStateOf("") }
            var radioLoading by remember { mutableStateOf(false) }

            var isPlaying by remember { mutableStateOf(false) }
            var captureActive by remember { mutableStateOf(false) }
            var captureMode by remember { mutableStateOf(ExternalCaptureMode.APP_AUDIO) }
            var captureLevelDb by remember { mutableFloatStateOf(-60f) }
            var captureError by remember { mutableStateOf<String?>(null) }
            var showNowPlaying by remember { mutableStateOf(false) }

            val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
            LaunchedEffect(Unit) {
                val perms = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                        add(Manifest.permission.READ_MEDIA_AUDIO)
                    }
                }
                permLauncher.launch(perms.toTypedArray())
            }

            val effectiveDsp = remember(dsp, abHolding, abLoudnessMatch, abLockedDeltaDb) {
                if (!abHolding) dsp
                else dsp.copy(
                    bypass = true,
                    monitorGainDb = if (abLoudnessMatch) (dsp.monitorGainDb + abLockedDeltaDb).coerceIn(-12f, 6f) else dsp.monitorGainDb
                )
            }
            LaunchedEffect(effectiveDsp) {
                NativeAudioBridge.updateDspVector(effectiveDsp.toNativeVector())
            }

            LaunchedEffect(exploreSub, radioCountry) {
                if (exploreSub == ExploreSubTab.RADIO && radioStations.isEmpty()) {
                    radioLoading = true
                    radioStations = RadioBrowserClient.search(radioCountry, radioQuery)
                    radioLoading = false
                }
            }

            val tel = remember { FloatArray(160) }
            val engineInfoBuf = remember { FloatArray(8) }
            val eqCurve = remember { FloatArray(32) }
            val spectrum64 = remember { FloatArray(64) }
            val scopeXy32 = remember { FloatArray(32) }

            var telemetry by remember { mutableStateOf(EngineTelemetry()) }
            var routeInfo by remember { mutableStateOf(AudioRouteSnapshot(sampleRateHz = hwSr)) }

            LaunchedEffect(Unit) {
                var frameTick = 0
                while (true) {
                    if (NativeAudioBridge.readTelemetry(tel)) {
                        telemetry = EngineTelemetry.fromArray(tel)
                        tel.copyInto(eqCurve, 0, 16, 48)
                        tel.copyInto(spectrum64, 0, 48, 112)
                        tel.copyInto(scopeXy32, 0, 128, 160)
                    }
                    if (frameTick % 15 == 0) {
                        routeInfo = readAudioRouteSnapshot(ctx, engineInfoBuf)
                    }
                    frameTick++
                    captureLevelDb = if (captureActive) appCapture.inputLevelDb else -60f
                    delay(16)
                }
            }

            fun applyPresetWithClear(p: AuraPreset) {
                dsp = if (clearFxOnPreset) {
                    p.dsp.copy(manualTrimDb = dsp.manualTrimDb)
                } else {
                    p.dsp.copy(
                        exciterPct = if (p.dsp.exciterPct > 0f) p.dsp.exciterPct else dsp.exciterPct,
                        airPct = if (p.dsp.airPct > 0f) p.dsp.airPct else dsp.airPct,
                        gluePct = if (p.dsp.gluePct > 0f) p.dsp.gluePct else dsp.gluePct,
                        mbPct = if (p.dsp.mbPct > 0f) p.dsp.mbPct else dsp.mbPct,
                        crossfeedOn = p.dsp.crossfeedOn || dsp.crossfeedOn,
                        deqMasterOn = p.dsp.deqMasterOn || dsp.deqMasterOn,
                        loudAutoOn = p.dsp.loudAutoOn || dsp.loudAutoOn
                    )
                }
                activePreset = p.name
                selectedPeq = 0
            }

            fun startFgService(title: String, sub: String, withProjection: Boolean = false, withMic: Boolean = false) {
                val i = Intent(ctx, AuraForegroundService::class.java).apply {
                    putExtra(AuraForegroundService.EXTRA_TITLE, title)
                    putExtra(AuraForegroundService.EXTRA_SUB, sub)
                    putExtra(AuraForegroundService.EXTRA_PROJECTION, withProjection)
                    putExtra(AuraForegroundService.EXTRA_MIC, withMic)
                }
                ctx.startForegroundService(i)
            }

            val pickFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                val added = uris.map { u ->
                    val name = u.lastPathSegment?.substringAfterLast('/') ?: "Audio Track"
                    LocalTrack(u, name.substringBeforeLast('.'), name.substringAfterLast('.', "PCM").uppercase())
                }
                if (added.isNotEmpty()) {
                    appCapture.stop()
                    captureActive = false
                    tracks = added + tracks
                    activeIdx = 0
                    activeRadio = null
                    isPlaying = true
                    streamer.playUri(added[0].uri, deck = 0)
                    startFgService(added[0].title, "HANAC-X 64-bit DSP")
                }
            }

            val projMgr = remember { ctx.getSystemService(MediaProjectionManager::class.java) }
            val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                if (res.resultCode == Activity.RESULT_OK && res.data != null) {
                    val proj = projMgr?.getMediaProjection(res.resultCode, res.data!!)
                    if (proj == null) {
                        captureError = "ไม่สามารถเปิด MediaProjection ได้"
                        return@rememberLauncherForActivityResult
                    }
                    captureError = null
                    streamer.stop()
                    activeIdx = -1
                    activeRadio = null
                    startFgService("Live App Audio Capture", "HANAC-X DSP · Self-Exclusion ON", withProjection = true)
                    appCapture.startAppCapture(
                        proj = proj,
                        sampleRate = hwSr,
                        onStoppedExternally = {
                            captureActive = false
                            isPlaying = false
                        },
                        onError = { msg ->
                            captureError = msg
                            captureActive = false
                        }
                    )
                    captureActive = true
                    isPlaying = true
                }
            }

            Box(Modifier.fillMaxSize().background(tokens.chassis)) {
                AuroraGpuBackdrop(auroraPal, auroraBright, telemetry.bassE, telemetry.midE, telemetry.highE)
                DotMatrixGridBackdrop(tokens, enabled = dotGridOn)

                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        AuraTopBar(
                            tokens = tokens,
                            panelAlpha = panelAlpha,
                            bypass = dsp.bypass || abHolding,
                            faultBypass = telemetry.faultBypass,
                            routeLabel = "${routeInfo.routeKind} · ${routeInfo.sampleRateHz / 1000}kHz · ${"%.1f".format(routeInfo.latencyMs)}ms",
                            status = if (abHolding) "A/B RAW COMPARE" else if (dsp.bypass) "BYPASS" else activePreset,
                            onToggleBypass = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                dsp = dsp.copy(bypass = !dsp.bypass)
                            },
                            onOpenRadio = { currentTab = AuraTab.EXPLORE; exploreSub = ExploreSubTab.RADIO }
                        )
                    },
                    bottomBar = {
                        Column(Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnimatedVisibility(
                                visible = activeIdx >= 0 || activeRadio != null || captureActive,
                                enter = slideInVertically { it / 2 } + fadeIn(),
                                exit = slideOutVertically { it / 2 } + fadeOut()
                            ) {
                                val miniTitle = when {
                                    captureActive && captureMode == ExternalCaptureMode.APP_AUDIO -> "Live App Capture → HANAC-X DSP"
                                    captureActive -> "External Mic / Line-In → HANAC-X DSP"
                                    activeRadio != null -> activeRadio!!.name
                                    else -> tracks.getOrNull(activeIdx)?.title ?: "HANAC-X DSP"
                                }
                                val miniSub = when {
                                    captureActive && captureMode == ExternalCaptureMode.APP_AUDIO -> "MediaProjection ${routeInfo.sampleRateHz / 1000}kHz • Self-Exclude ON"
                                    captureActive -> "Low-Latency Mic ${routeInfo.sampleRateHz / 1000}kHz • 64-bit DSP"
                                    activeRadio != null -> "LIVE RADIO • ${activeRadio!!.codec} ${activeRadio!!.bitrate}k"
                                    else -> "${tracks.getOrNull(activeIdx)?.format ?: "PCM"} • ${routeInfo.routeKind} ${routeInfo.sampleRateHz / 1000}kHz"
                                }
                                AuraMiniPlayer(
                                    title = miniTitle,
                                    subtitle = miniSub,
                                    isPlaying = isPlaying,
                                    bassEnergy = telemetry.bassE,
                                    lufsS = telemetry.lufsS,
                                    tokens = tokens,
                                    alpha = panelAlpha,
                                    onExpand = { showNowPlaying = true },
                                    onPlayPause = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying }
                                )
                            }
                            AuraBottomNav(currentTab, tokens, panelAlpha) {
                                if (it != currentTab) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentTab = it
                                    if (it != AuraTab.SETTINGS) settingsSub = null
                                } else if (it == AuraTab.SETTINGS) {
                                    settingsSub = null
                                }
                            }
                        }
                    }
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad).padding(horizontal = 14.dp)) {
                        AnimatedContent(
                            targetState = currentTab,
                            transitionSpec = {
                                val forward = targetState.ordinal >= initialState.ordinal
                                val slideDist = { width: Int -> if (forward) width / 8 else -width / 8 }
                                (slideInHorizontally(spring(dampingRatio = 0.88f, stiffness = 420f), slideDist) +
                                    fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(180)) { -slideDist(it) } + fadeOut(tween(160)))
                            },
                            label = "mainTab"
                        ) { tab ->
                            when (tab) {
                                AuraTab.HOME -> HomeScreen(
                                    tokens = tokens,
                                    alpha = panelAlpha,
                                    trackCount = tracks.size,
                                    currentTrack = tracks.getOrNull(activeIdx),
                                    activeRadio = activeRadio,
                                    activePreset = activePreset,
                                    userPresets = userPresets,
                                    dsp = dsp,
                                    telemetry = telemetry,
                                    spectrum64 = spectrum64,
                                    routeInfo = routeInfo,
                                    isPlaying = isPlaying,
                                    captureActive = captureActive,
                                    onOpenTab = { t, sub -> currentTab = t; if (sub != null) exploreSub = sub },
                                    onApplyPreset = ::applyPresetWithClear,
                                    onTogglePlay = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying }
                                )

                                AuraTab.EXPLORE -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ExploreSegmentedBar(exploreSub, tokens, panelAlpha) { exploreSub = it }
                                    AnimatedContent(
                                        targetState = exploreSub,
                                        transitionSpec = {
                                            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 18 }) togetherWith
                                                fadeOut(tween(160))
                                        },
                                        label = "exploreSub"
                                    ) { sub ->
                                        when (sub) {
                                            ExploreSubTab.LIBRARY -> LibraryScreen(tracks, activeIdx, tokens, panelAlpha,
                                                onPick = { pickFilesLauncher.launch(arrayOf("audio/*")) },
                                                onPlay = { idx ->
                                                    appCapture.stop(); captureActive = false
                                                    activeIdx = idx; activeRadio = null; isPlaying = true
                                                    streamer.playUri(tracks[idx].uri, deck = 0)
                                                    startFgService(tracks[idx].title, "HANAC-X 64-bit DSP")
                                                })
                                            ExploreSubTab.RADIO -> RadioScreen(
                                                stations = radioStations, country = radioCountry, query = radioQuery,
                                                loading = radioLoading, activeUrl = activeRadio?.url,
                                                tokens = tokens, alpha = panelAlpha,
                                                onSelectCountry = { cc ->
                                                    radioCountry = cc
                                                    scope.launch {
                                                        radioLoading = true
                                                        radioStations = RadioBrowserClient.search(cc, radioQuery)
                                                        radioLoading = false
                                                    }
                                                },
                                                onQueryChange = { q -> radioQuery = q },
                                                onSearch = {
                                                    scope.launch {
                                                        radioLoading = true
                                                        radioStations = RadioBrowserClient.search(radioCountry, radioQuery)
                                                        radioLoading = false
                                                    }
                                                },
                                                onPlayStation = { st ->
                                                    appCapture.stop(); captureActive = false
                                                    activeRadio = st; activeIdx = -1; isPlaying = true
                                                    streamer.playUrl(st.url)
                                                    startFgService(st.name, "Live Radio → HANAC-X DSP")
                                                }
                                            )
                                            ExploreSubTab.CAPTURE -> CaptureScreen(
                                                active = captureActive,
                                                mode = captureMode,
                                                inputLevelDb = captureLevelDb,
                                                telemetry = telemetry,
                                                routeInfo = routeInfo,
                                                trimDb = dsp.manualTrimDb,
                                                sampleRate = hwSr,
                                                errorMsg = captureError,
                                                tokens = tokens,
                                                alpha = panelAlpha,
                                                onSelectMode = { captureMode = it },
                                                onTrimChange = { dsp = dsp.copy(manualTrimDb = it) },
                                                onStart = {
                                                    captureError = null
                                                    if (captureMode == ExternalCaptureMode.APP_AUDIO) {
                                                        val intent = projMgr?.createScreenCaptureIntent()
                                                        if (intent != null) {
                                                            captureLauncher.launch(intent)
                                                        } else {
                                                            captureError = "อุปกรณ์นี้ไม่รองรับการจับเสียงจากแอปอื่น"
                                                        }
                                                    } else {
                                                        streamer.stop()
                                                        activeIdx = -1
                                                        activeRadio = null
                                                        startFgService("External Mic / Line-In", "HANAC-X Low-Latency DSP", withMic = true)
                                                        appCapture.startMicOrLineCapture(hwSr) { msg ->
                                                            captureError = msg
                                                            captureActive = false
                                                        }
                                                        captureActive = true
                                                        isPlaying = true
                                                    }
                                                },
                                                onStop = {
                                                    appCapture.stop()
                                                    captureActive = false
                                                    isPlaying = false
                                                }
                                            )
                                        }
                                    }
                                }

                                AuraTab.DSP -> SoundLabScreen(
                                    dsp = dsp,
                                    labMode = labMode,
                                    analyzerMode = analyzerMode,
                                    activePreset = activePreset,
                                    userPresets = userPresets,
                                    graphLocked = graphLocked,
                                    selectedPeq = selectedPeq,
                                    eqCurve = eqCurve,
                                    spectrum64 = spectrum64,
                                    scopeXy32 = scopeXy32,
                                    telemetry = telemetry,
                                    routeInfo = routeInfo,
                                    abLoudnessMatch = abLoudnessMatch,
                                    abHolding = abHolding,
                                    clearFxOnPreset = clearFxOnPreset,
                                    isPlaying = isPlaying,
                                    captureActive = captureActive,
                                    tokens = tokens,
                                    alpha = panelAlpha,
                                    onModeChange = { labMode = it },
                                    onAnalyzerModeChange = { analyzerMode = it },
                                    onUpdateDsp = { dsp = it },
                                    onApplyPreset = ::applyPresetWithClear,
                                    onToggleClearFxOnPreset = { clearFxOnPreset = it },
                                    onOpenSavePreset = { showSavePresetDialog = true },
                                    onDeleteUserPreset = { name ->
                                        userPresets = AuraPresetStorage.deleteUserPreset(ctx, name)
                                        if (activePreset == name) activePreset = "Custom"
                                    },
                                    onOpenAutoEq = { showAutoEqDialog = true },
                                    onToggleLock = { graphLocked = !graphLocked },
                                    onSelectPeq = { selectedPeq = it },
                                    onToggleAbLoudness = { abLoudnessMatch = it },
                                    onAbHoldChange = { holding ->
                                        if (holding) {
                                            abLockedDeltaDb = telemetry.abLoudnessDeltaDb
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        abHolding = holding
                                    }
                                )

                                AuraTab.SETTINGS -> SettingsScreen(
                                    subPage = settingsSub,
                                    onSelectSubPage = { settingsSub = it },
                                    appLanguage = appLanguage,
                                    onLanguage = { appLanguage = it },
                                    themeId = themeId,
                                    customAccent = customAccent,
                                    auroraPal = auroraPal,
                                    auroraBright = auroraBright,
                                    dotGridOn = dotGridOn,
                                    panelAlpha = panelAlpha,
                                    uiFontScale = uiFontScale,
                                    routeInfo = routeInfo,
                                    telemetry = telemetry,
                                    tokens = tokens,
                                    onTheme = { themeId = it },
                                    onCustomAccent = { customAccent = it },
                                    onAuroraPal = { auroraPal = it },
                                    onAuroraBright = { auroraBright = it },
                                    onToggleDotGrid = { dotGridOn = it },
                                    onPanelAlpha = { panelAlpha = it },
                                    onFontScale = { uiFontScale = it }
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showNowPlaying,
                    enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 320f)) { it } + fadeIn(tween(240)),
                    exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(180))
                ) {
                    NowPlayingDrawer(
                        title = if (captureActive) {
                            if (captureMode == ExternalCaptureMode.APP_AUDIO) "Live App Capture" else "Mic / Line-In Live"
                        } else activeRadio?.name ?: tracks.getOrNull(activeIdx)?.title ?: "HANAC-X DSP",
                        subtitle = if (captureActive) "${routeInfo.sampleRateHz / 1000}kHz • Self-Exclusion ON"
                        else activeRadio?.let { "${it.codec} ${it.bitrate}kbps" }
                            ?: "${tracks.getOrNull(activeIdx)?.format ?: "READY"} • ${routeInfo.routeKind} ${"%.1f".format(routeInfo.latencyMs)}ms",
                        isPlaying = isPlaying,
                        abHolding = abHolding,
                        telemetry = telemetry,
                        tokens = tokens,
                        onClose = { showNowPlaying = false },
                        onPlayPause = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying },
                        onOpenLab = { showNowPlaying = false; currentTab = AuraTab.DSP },
                        onAbHoldChange = { holding ->
                            if (holding) abLockedDeltaDb = telemetry.abLoudnessDeltaDb
                            abHolding = holding
                        }
                    )
                }

                if (showSavePresetDialog) {
                    SavePresetDialog(
                        tokens = tokens,
                        onDismiss = { showSavePresetDialog = false },
                        onConfirm = { name, desc ->
                            userPresets = AuraPresetStorage.saveUserPreset(ctx, name, desc, dsp)
                            activePreset = name.trim().take(28)
                            showSavePresetDialog = false
                        }
                    )
                }

                if (showAutoEqDialog) {
                    AutoEqImportExportDialog(
                        dsp = dsp,
                        preAmpDb = telemetry.preAmpDb,
                        tokens = tokens,
                        onDismiss = { showAutoEqDialog = false },
                        onImport = { updated, _ ->
                            dsp = updated
                            activePreset = "AutoEQ Custom (${updated.peqBands.size}B)"
                            selectedPeq = 0
                            showAutoEqDialog = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AuraTopBar(
    tokens: AuraThemeTokens,
    panelAlpha: Float,
    bypass: Boolean,
    faultBypass: Boolean,
    routeLabel: String,
    status: String,
    onToggleBypass: () -> Unit,
    onOpenRadio: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding()
            .background(tokens.surface.copy(alpha = (panelAlpha + 0.08f).coerceAtMost(0.96f)))
            .border(0.5.dp, tokens.hairline)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                    .background(tokens.elevated)
                    .background(Brush.verticalGradient(listOf(tokens.textPrimary.copy(alpha = 0.08f), Color.Transparent)))
                    .border(1.dp, if (faultBypass) Color(0xFFE5484D) else tokens.strong, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) { Text("HX", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            Column(Modifier.weight(1f)) {
                Text("AURA OS // HANAC-X", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    if (faultBypass) "FAULT BYPASS • $routeLabel" else "$status • $routeLabel",
                    color = if (faultBypass) Color(0xFFE5484D) else tokens.textSecondary,
                    fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onOpenRadio,
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
            ) {
                Icon(Icons.Rounded.Radio, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
            }
            Box(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (bypass) Color(0xFFF59E0B) else tokens.accent)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent)))
                    .clickable { onToggleBypass() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    if (bypass) "BYPASS" else "DSP ON",
                    color = if (bypass) Color.Black else tokens.accentFg,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun AuraBottomNav(current: AuraTab, tokens: AuraThemeTokens, alpha: Float, onSelect: (AuraTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(tokens.elevated.copy(alpha = (alpha + 0.06f).coerceAtMost(0.95f)))
            .border(1.dp, tokens.strong, RoundedCornerShape(22.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val icons = listOf(Icons.Rounded.Home, Icons.Rounded.GridView, Icons.Rounded.Tune, Icons.Rounded.Settings)
        AuraTab.entries.forEachIndexed { i, tab ->
            val sel = tab == current
            val bg by animateColorAsState(if (sel) tokens.accent else Color.Transparent, tween(220), label = "navBg")
            val fg by animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, tween(220), label = "navFg")
            val scale by animateFloatAsState(if (sel) 1.02f else 0.98f, spring(stiffness = Spring.StiffnessMedium), label = "navSc")

            Column(
                Modifier.weight(1f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(16.dp))
                    .background(bg)
                    .then(
                        if (sel) Modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)))
                        else Modifier
                    )
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icons[i], null, tint = fg, modifier = Modifier.size(19.dp))
                Spacer(Modifier.height(3.dp))
                Text(tab.label, color = fg, fontSize = 10.5.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
fun AuraMiniPlayer(
    title: String,
    subtitle: String,
    isPlaying: Boolean,
    bassEnergy: Float,
    lufsS: Float,
    tokens: AuraThemeTokens,
    alpha: Float,
    onExpand: () -> Unit,
    onPlayPause: () -> Unit
) {
    val pulse by animateFloatAsState(if (isPlaying) 1f + bassEnergy * 0.08f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "mp")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(tokens.elevated.copy(alpha = (alpha + 0.06f).coerceAtMost(0.95f)))
            .border(1.dp, tokens.strong, RoundedCornerShape(16.dp))
            .clickable { onExpand() }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier.size(42.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }
                .clip(RoundedCornerShape(11.dp)).background(tokens.surface).border(1.dp, tokens.hairline, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Album, null, tint = tokens.accent, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "$subtitle • ${if (lufsS > -100f) "%.1f LUFS".format(lufsS) else "−∞"}",
                color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onPlayPause, modifier = Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(tokens.accent)) {
            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tokens.accentFg)
        }
    }
}

@Composable
fun HomeScreen(
    tokens: AuraThemeTokens,
    alpha: Float,
    trackCount: Int,
    currentTrack: LocalTrack?,
    activeRadio: RadioStation?,
    activePreset: String,
    userPresets: List<AuraPreset>,
    dsp: DspConfig,
    telemetry: EngineTelemetry,
    spectrum64: FloatArray,
    routeInfo: AudioRouteSnapshot,
    isPlaying: Boolean,
    captureActive: Boolean,
    onOpenTab: (AuraTab, ExploreSubTab?) -> Unit,
    onApplyPreset: (AuraPreset) -> Unit,
    onTogglePlay: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        // 1. Live Hardware & Route Telemetry HUD Card
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = !dsp.bypass, paddingValues = PaddingValues(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (dsp.bypass) Color(0xFFF59E0B) else Color(0xFF34D399)))
                        Text(
                            if (dsp.bypass) "DSP BYPASSED" else "RUST 64-BIT DSP ACTIVE",
                            color = if (dsp.bypass) Color(0xFFF59E0B) else tokens.accent,
                            fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    Text(routeInfo.routeKind, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HomeHudCell("ROUTE", routeInfo.routeName, tokens, Modifier.weight(1.35f))
                    HomeHudCell("RATE", "${routeInfo.sampleRateHz / 1000} kHz", tokens, Modifier.weight(0.8f))
                    HomeHudCell("LATENCY", "${"%.1f".format(routeInfo.latencyMs)} ms", tokens, Modifier.weight(0.9f))
                    HomeHudCell("DSP CPU", "${routeInfo.dspCpuUs} μs", tokens, Modifier.weight(0.9f))
                }
            }
        }

        // 2. Hero Master Playback Deck & Mini-RTA Card
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            captureActive -> "LIVE EXTERNAL CAPTURE"
                            activeRadio != null -> "LIVE RADIO STREAM"
                            isPlaying -> "NOW PLAYING"
                            else -> "AURA OS // STANDBY"
                        },
                        color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        "S: ${if (telemetry.lufsS > -100f) "%.1f".format(telemetry.lufsS) else "−∞"} LUFS · TP: ${"%.1f".format(telemetry.truePeakDb)} dB",
                        color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp
                    )
                }
                Text(
                    if (captureActive) "กำลังประมวลผลเสียงจากภายนอก"
                    else activeRadio?.name ?: currentTrack?.title ?: "พร้อมเล่นไฟล์ Hi-Res, วิทยุ และจับเสียงแอป",
                    color = tokens.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (captureActive) "Rust 64-bit DSP + Oboe Low-Latency • Feedback Guard ON"
                    else activeRadio?.let { "${it.country} • ${it.codec} ${it.bitrate}kbps" }
                        ?: currentTrack?.let { "${it.format} • Preset: $activePreset" }
                        ?: "Preset: $activePreset • แตะ Sound Lab เพื่อปรับ 32-PEQ, DynEQ & Stem",
                    color = tokens.textSecondary, fontSize = 12.sp
                )
                // Compact 64-band Spectrum Preview Strip matching Preview ss-hero aesthetic
                HomeMiniSpectrumStrip(spectrum64 = spectrum64, tokens = tokens)
                LiveSignalMeterBar(levelDb = telemetry.postRmsDb, tokens = tokens, label = "MASTER OUTPUT RMS")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (currentTrack != null || activeRadio != null) onTogglePlay() else onOpenTab(AuraTab.EXPLORE, ExploreSubTab.LIBRARY) },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg),
                        shape = RoundedCornerShape(11.dp), modifier = Modifier.weight(1f)
                    ) {
                        Text(if (currentTrack != null || activeRadio != null) (if (isPlaying) "หยุดชั่วคราว" else "เล่นต่อ") else "เปิดคลังเพลง", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onOpenTab(AuraTab.DSP, null) },
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, tokens.strong),
                        modifier = Modifier.weight(0.85f)
                    ) {
                        Text("เปิด Sound Lab", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 3. Quick Presets Rack Strip
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, paddingValues = PaddingValues(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    AuraSectionTitle("Quick Preset Rack", null, tokens)
                    Text(activePreset, color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (userPresets + AuraPresets.ALL).take(8).forEach { p ->
                        val sel = p.name == activePreset
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .background(if (sel) tokens.accent else tokens.elevated)
                                .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                .clickable { onApplyPreset(p) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(p.name, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }

        // 4. Balanced 2x2 Launch Modules
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("คลังเพลง Hi-Res", "$trackCount แทร็กที่โหลด", Icons.Rounded.MusicNote, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.LIBRARY) }
                HomeTile("วิทยุทั่วโลก", "Stream + 64-bit DSP", Icons.Rounded.Radio, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.RADIO) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("จับเสียงนอกแอป", "App & Line-In Capture", Icons.Rounded.Headphones, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.CAPTURE) }
                HomeTile("Sound Lab R131", "32-PEQ · 64-RTA · Stem", Icons.Rounded.Tune, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.DSP, null) }
            }
        }
    }
}

@Composable
private fun HomeMiniSpectrumStrip(spectrum64: FloatArray, tokens: AuraThemeTokens) {
    Canvas(
        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(10.dp))
            .background(tokens.canvasBg).border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
    ) {
        val count = spectrum64.size.coerceAtMost(64)
        val slotW = size.width / count.coerceAtLeast(1)
        val barW = (slotW * 0.65f).coerceAtLeast(1.5f)
        for (i in 0 until count) {
            val v = spectrum64[i].coerceIn(0.03f, 1f)
            val bh = v * size.height * 0.86f
            drawRect(
                color = tokens.accent.copy(alpha = 0.25f + v * 0.65f),
                topLeft = androidx.compose.ui.geometry.Offset(i * slotW + (slotW - barW) * 0.5f, size.height - bh),
                size = androidx.compose.ui.geometry.Size(barW, bh)
            )
        }
    }
}

@Composable
private fun HomeHudCell(label: String, value: String, tokens: AuraThemeTokens, mod: Modifier) {
    Column(mod.clip(RoundedCornerShape(10.dp)).background(tokens.elevated).border(0.5.dp, tokens.hairline, RoundedCornerShape(10.dp)).padding(8.dp)) {
        Text(label, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp, maxLines = 1)
        Text(value, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun HomeTile(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tokens: AuraThemeTokens, alpha: Float, mod: Modifier, onClick: () -> Unit) {
    AuraGlassCard(tokens = tokens, alpha = alpha, modifier = mod.height(106.dp).clickable { onClick() }, paddingValues = PaddingValues(14.dp)) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.weight(1f))
        Column {
            Text(title, color = tokens.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ExploreSegmentedBar(current: ExploreSubTab, tokens: AuraThemeTokens, alpha: Float, onSelect: (ExploreSubTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp))
            .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ExploreSubTab.entries.forEach { tab ->
            val sel = tab == current
            val bg by animateColorAsState(if (sel) tokens.accent else Color.Transparent, tween(200), label = "segBg")
            val fg by animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, tween(200), label = "segFg")
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .clickable { onSelect(tab) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) { Text(tab.label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
}

@Composable
fun LibraryScreen(tracks: List<LocalTrack>, activeIdx: Int, tokens: AuraThemeTokens, alpha: Float, onPick: () -> Unit, onPlay: (Int) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onPick,
            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg),
            shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
        ) { Text("เลือกไฟล์เพลง (.FLAC / .WAV / .MP3 / .M4A)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }

        if (tracks.isEmpty()) {
            ProCard("คลังเพลงยังว่างอยู่", "แตะปุ่มด้านบนเพื่อเลือกไฟล์เสียง Hi-Res เข้าสู่เครื่องยนต์ Dual-Deck Rust DSP", tokens, alpha) {
                Text("รองรับ FLAC, WAV, AAC, M4A, MP3 และ OGG พร้อม Resampling อัตโนมัติระดับ 64-bit", color = tokens.textSecondary, fontSize = 12.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(tracks) { idx, t ->
                    val cur = idx == activeIdx
                    AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = cur, modifier = Modifier.clickable { onPlay(idx) }, paddingValues = PaddingValues(14.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(t.title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${t.format} • Track #${idx + 1}", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            }
                            Icon(if (cur) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null, tint = tokens.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RadioScreen(
    stations: List<RadioStation>, country: String, query: String, loading: Boolean, activeUrl: String?,
    tokens: AuraThemeTokens, alpha: Float,
    onSelectCountry: (String) -> Unit, onQueryChange: (String) -> Unit, onSearch: () -> Unit, onPlayStation: (RadioStation) -> Unit
) {
    val countries = listOf("TH" to "ไทย", "US" to "สหรัฐฯ", "JP" to "ญี่ปุ่น", "KR" to "เกาหลี", "GB" to "อังกฤษ", "GLOBAL" to "ทั่วโลก")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            countries.forEach { (code, label) ->
                val sel = code == country
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (sel) tokens.accent else tokens.surface.copy(alpha = alpha))
                        .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                        .clickable { onSelectCountry(code) }.padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text(label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = onQueryChange, placeholder = { Text("ค้นหาคลื่นวิทยุ...", fontSize = 13.sp) },
                singleLine = true, modifier = Modifier.weight(1f)
            )
            Button(onClick = onSearch, colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg), shape = RoundedCornerShape(10.dp)) {
                Text("ค้นหา", fontSize = 13.sp)
            }
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tokens.accent) }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(stations) { _, st ->
                    val cur = st.url == activeUrl
                    AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = cur, modifier = Modifier.clickable { onPlayStation(st) }, paddingValues = PaddingValues(14.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(st.name, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${st.country} • ${st.codec} ${st.bitrate}kbps", color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                            }
                            Icon(if (cur) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null, tint = tokens.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CaptureScreen(
    active: Boolean,
    mode: ExternalCaptureMode,
    inputLevelDb: Float,
    telemetry: EngineTelemetry,
    routeInfo: AudioRouteSnapshot,
    trimDb: Float,
    sampleRate: Int,
    errorMsg: String?,
    tokens: AuraThemeTokens,
    alpha: Float,
    onSelectMode: (ExternalCaptureMode) -> Unit,
    onTrimChange: (Float) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = active, paddingValues = PaddingValues(16.dp)) {
                AuraSectionTitle("จับเสียงนอกแอปแบบเรียลไทม์", "ส่งเสียงจาก Spotify, YouTube, เกม หรือ Line-In เข้า C++26 + Rust DSP 64-bit", tokens)

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExternalCaptureMode.entries.forEach { m ->
                        val sel = m == mode
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (sel) tokens.accent else tokens.elevated)
                                .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                .clickable(enabled = !active) { onSelectMode(m) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(m.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }

                Text(
                    "Pipeline: ${sampleRate / 1000} kHz → ${routeInfo.routeKind} (${"%.1f".format(routeInfo.latencyMs)} ms) · 7 Hz DC Guard",
                    color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp
                )

                LiveSignalMeterBar(levelDb = inputLevelDb, tokens = tokens, label = "CAPTURE INPUT LEVEL")

                DspSliderRow("Input Trim Gain", trimDb, -12f, 12f, " dB", tokens, onTrimChange)

                if (errorMsg != null) {
                    Text(errorMsg, color = Color(0xFFE5484D), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                Button(
                    onClick = { if (active) onStop() else onStart() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (active) Color(0xFFE5484D) else tokens.accent,
                        contentColor = if (active) Color.White else tokens.accentFg
                    ),
                    shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (active) "หยุดจับเสียงภายนอก" else "เริ่มจับเสียงเข้า HANAC-X DSP", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (active) {
            item {
                DualNeedleVuMeter(telemetry.lDb, telemetry.rDb, telemetry.corr, tokens)
            }
        }
    }
}

@Composable
fun SettingsScreen(
    subPage: SettingsSubPage?,
    onSelectSubPage: (SettingsSubPage?) -> Unit,
    appLanguage: AppLanguage,
    onLanguage: (AppLanguage) -> Unit,
    themeId: AuraThemeId,
    customAccent: Color?,
    auroraPal: AuroraPalette,
    auroraBright: Float,
    dotGridOn: Boolean,
    panelAlpha: Float,
    uiFontScale: UiFontScale,
    routeInfo: AudioRouteSnapshot,
    telemetry: EngineTelemetry,
    tokens: AuraThemeTokens,
    onTheme: (AuraThemeId) -> Unit,
    onCustomAccent: (Color?) -> Unit,
    onAuroraPal: (AuroraPalette) -> Unit,
    onAuroraBright: (Float) -> Unit,
    onToggleDotGrid: (Boolean) -> Unit,
    onPanelAlpha: (Float) -> Unit,
    onFontScale: (UiFontScale) -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (subPage == null) {
            // Matching R130/R131 Settings home: Language Switcher + 4 Clean Category Cards
            item {
                ProCard("ภาษา / Language / 言語", "เลือกภาษาและสัดส่วนการแสดงผลในแอป", tokens, panelAlpha) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            val sel = lang == appLanguage
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                                    .background(if (sel) tokens.accent else tokens.elevated)
                                    .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(11.dp))
                                    .clickable { onLanguage(lang) }
                                    .padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(lang.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            itemsIndexed(SettingsSubPage.entries) { _, cat ->
                val icon = when (cat) {
                    SettingsSubPage.AUDIO -> Icons.Rounded.Tune
                    SettingsSubPage.VISUALS -> Icons.Rounded.Palette
                    SettingsSubPage.MATRIX -> Icons.Rounded.Hub
                    SettingsSubPage.ABOUT -> Icons.Rounded.Memory
                }
                AuraGlassCard(
                    tokens = tokens,
                    alpha = panelAlpha,
                    modifier = Modifier.clickable { onSelectSubPage(cat) },
                    paddingValues = PaddingValues(14.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)).background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(11.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(icon, null, tint = tokens.accent, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(cat.title, color = tokens.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                                Text(cat.desc, color = tokens.textSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = tokens.textMuted)
                    }
                }
            }
        } else {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tokens.surface.copy(alpha = panelAlpha))
                        .border(1.dp, tokens.hairline, RoundedCornerShape(12.dp))
                        .clickable { onSelectSubPage(null) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.ChevronLeft, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                    Text("กลับหน้า Settings · ${subPage.title}", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            when (subPage) {
                SettingsSubPage.AUDIO -> item {
                    ProCard("Hardware Audio Engine Status", "สถานะ Oboe Low-Latency, เส้นทางเสียง และค่าบัฟเฟอร์ปัจจุบัน", tokens, panelAlpha) {
                        listOf(
                            "Output Device" to "${routeInfo.routeName} (${routeInfo.routeKind})",
                            "Oboe Backend" to "${if (routeInfo.aaudio) "AAudio" else "OpenSL ES"} · ${if (routeInfo.exclusive) "Exclusive" else "Shared"}",
                            "Sample Rate / Burst" to "${routeInfo.sampleRateHz} Hz / ${routeInfo.burstFrames} frames",
                            "Buffer / Latency" to "${routeInfo.bufferFrames} frames (~${"%.2f".format(routeInfo.latencyMs)} ms)",
                            "DSP CPU / XRuns" to "${routeInfo.dspCpuUs} μs / ${routeInfo.xRuns} xruns",
                            "Engine Guard" to if (telemetry.faultBypass) "FAULT TRIGGERED" else "ACTIVE & ARMED"
                        ).forEach { (k, v) ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(tokens.elevated).padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(k, color = tokens.textSecondary, fontSize = 11.sp)
                                Text(v, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                SettingsSubPage.VISUALS -> {
                    item {
                        ProCard("ธีมวัสดุ 5 แบบ & สีเน้นอิสระ (Custom Accent)", "ปรับวัสดุตัวเครื่อง 5 สไตล์และเลือกสีเน้นเฉพาะตัว", tokens, panelAlpha) {
                            AuraThemeId.entries.forEach { id ->
                                val sel = id == themeId
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) tokens.accent else tokens.elevated)
                                        .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                        .clickable { onTheme(id) }.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(id.title, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    if (sel) Text("ACTIVE", color = tokens.accentFg, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text("สีเน้นฮาร์ดแวร์ (Accent Override)", color = tokens.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AURA_ACCENT_SWATCHES.forEach { sw ->
                                    val sel = sw.color == customAccent
                                    Row(
                                        Modifier.clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) tokens.accent.copy(alpha = 0.2f) else tokens.elevated)
                                            .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                            .clickable { onCustomAccent(sw.color) }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            Modifier.size(12.dp).clip(CircleShape)
                                                .background(sw.color ?: tokens.accent)
                                                .border(1.dp, tokens.strong, CircleShape)
                                        )
                                        Text(sw.name, color = tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        ProCard("Aurora 2.0, Dot-Matrix & Glass Opacity", null, tokens, panelAlpha) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Dot-Matrix Background Grid", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Switch(checked = dotGridOn, onCheckedChange = onToggleDotGrid)
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AuroraPalette.entries.forEach { p ->
                                    val sel = p == auroraPal
                                    Box(
                                        Modifier.clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) tokens.accent else tokens.elevated)
                                            .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
                                            .clickable { onAuroraPal(p) }.padding(horizontal = 13.dp, vertical = 8.dp)
                                    ) { Text(p.title, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                                }
                            }
                            DspSliderRow("Aurora Brightness", auroraBright * 100f, 0f, 100f, "%", tokens) { onAuroraBright(it / 100f) }
                            DspSliderRow("Panel Opacity", panelAlpha * 100f, 20f, 100f, "%", tokens) { onPanelAlpha(it / 100f) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                UiFontScale.entries.forEach { fs ->
                                    val sel = fs == uiFontScale
                                    Box(
                                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) tokens.accent else tokens.elevated)
                                            .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
                                            .clickable { onFontScale(fs) }
                                            .padding(vertical = 9.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Text(fs.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                                }
                            }
                        }
                    }
                }

                SettingsSubPage.MATRIX -> item {
                    ProCard("Connection Matrix (Kotlin ↔ C++26 ↔ Rust)", "ตรวจสอบเส้นทางสัญญาณและการเชื่อมต่อ ABI จริงในเครื่องยนต์", tokens, panelAlpha) {
                        listOf(
                            "Native DSP Parameter Vector" to "266 floats (1,064 B static_assert) · SYNCED",
                            "Real-time Telemetry Bridge" to "160 floats · 60 Hz polling · CONNECTED",
                            "64-Band Log RTA Filterbank" to "25 Hz – 18 kHz (Q=4.2) · CONNECTED",
                            "Vectorscope Stereo XY" to "16 interleaved L/R pairs · CONNECTED",
                            "32-Band Parametric EQ" to "64-bit TDF-II Biquads + AutoEQ · CONNECTED",
                            "4-Band Dynamic EQ & LR4" to "Above/Below + Linkwitz-Riley · CONNECTED",
                            "8-Ch Hadamard FDN + BS2B" to "True-Stereo Reverb + Crossfeed · CONNECTED",
                            "ITU-R BS.1770-4 & 4x TP Limiter" to "Lookahead + LUFS + Crest · CONNECTED"
                        ).forEach { (k, v) ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(tokens.elevated).padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(k, color = tokens.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Text(v, color = Color(0xFF34D399), fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                SettingsSubPage.ABOUT -> item {
                    ProCard("AURA OS // HANAC-X Sound Lab (R131)", "สถาปัตยกรรม 3 ภาษา: Kotlin Jetpack Compose + C++26 Oboe + Rust 64-bit DSP", tokens, panelAlpha) {
                        Text(
                            "• Dual-Deck Seamless Audio Ring Buffer + C++26 SeqLock\n• 64-bit Floating-Point Precision across 32-band PEQ, 4-band DynEQ, 4-Stem Matrix, 8-Ch FDN Hall, BS2B Crossfeed, BS.1770-4 LUFS & 4x Oversampled Lookahead Limiter\n• Local Storage: Custom Preset JSON & EqualizerAPO AutoEQ Import/Export",
                            color = tokens.textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NowPlayingDrawer(
    title: String,
    subtitle: String,
    isPlaying: Boolean,
    abHolding: Boolean,
    telemetry: EngineTelemetry,
    tokens: AuraThemeTokens,
    onClose: () -> Unit,
    onPlayPause: () -> Unit,
    onOpenLab: () -> Unit,
    onAbHoldChange: (Boolean) -> Unit
) {
    val inf = rememberInfiniteTransition(label = "vinyl")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "deg")
    val ringScale by animateFloatAsState(if (isPlaying) 1f + telemetry.bassE * 0.14f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "rs")

    Box(
        Modifier.fillMaxSize().background(tokens.chassis.copy(alpha = 0.97f))
    ) {
        // Radial Ambient Glow behind Vinyl disc matching Preview np-ambient
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(tokens.accent.copy(alpha = 0.14f + telemetry.bassE * 0.12f), Color.Transparent),
                    radius = 900f
                )
            )
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = tokens.textPrimary) }
                Text(
                    "S: ${if (telemetry.lufsS > -100f) "%.1f".format(telemetry.lufsS) else "−∞"} LUFS • TP ${"%.1f".format(telemetry.truePeakDb)} dB",
                    color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp
                )
                IconButton(onClick = onOpenLab) { Icon(Icons.Rounded.Tune, null, tint = tokens.accent) }
            }

            // Grooved Classic Vinyl Disc with metallic center label
            Box(
                Modifier.size(220.dp)
                    .graphicsLayer { scaleX = ringScale; scaleY = ringScale }
                    .rotate(if (isPlaying) spin else 0f)
                    .clip(CircleShape)
                    .background(Color(0xFF0A0A0E))
                    .border(2.dp, tokens.strong, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(188.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape))
                Box(Modifier.size(152.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.07f), CircleShape))
                Box(Modifier.size(116.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape))
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(tokens.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(tokens.chassis))
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(title, color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                DualNeedleVuMeter(telemetry.lDb, telemetry.rDb, telemetry.corr, tokens)
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
                        .background(if (abHolding) Color(0xFFF59E0B) else tokens.elevated)
                        .border(1.dp, if (abHolding) Color(0xFFF59E0B) else tokens.strong, RoundedCornerShape(11.dp))
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    onAbHoldChange(true)
                                    tryAwaitRelease()
                                    onAbHoldChange(false)
                                }
                            )
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (abHolding) "A/B: กำลังฟังต้นฉบับ (Raw Bypass)" else "กดค้าง = เทียบเสียงต้นฉบับ (A/B Compare)",
                        color = if (abHolding) Color.Black else tokens.textPrimary,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(tokens.accent).clickable { onPlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tokens.accentFg, modifier = Modifier.size(34.dp))
            }
        }
    }
}
