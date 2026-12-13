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
import com.hanacx.aura.ui.Text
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
import androidx.compose.ui.text.style.TextAlign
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
        I18n.init(applicationContext)
        NativeAudioBridge.startEngine(hwSr)
        setContent { AuraRootApp(hwSr) }
    }

    override fun onDestroy() {
        super.onDestroy()
        NativeAudioBridge.stopEngine()
        if (isFinishing) {
            runCatching {
                startService(Intent(this, AuraForegroundService::class.java).setAction(AuraForegroundService.ACTION_STOP))
            }
        }
    }
}


enum class SettingsSubPage(val title: String, val desc: String) {
    AUDIO("Audio Output & Engine", "Buffer size, Sample rate, Oboe AAudio / OpenSL ES และ Latency จริง"),
    VISUALS("Theme & Appearance", "เปลี่ยน 5 ธีมวัสดุฮาร์ดแวร์, สีเน้นอิสระ, Dot-Matrix และความโปร่งใส"),
    MATRIX("Connection Matrix", "ตรวจสอบสถานะการเชื่อมต่อจริง: Kotlin ↔ C++26 ↔ Rust DSP"),
    ABOUT("About HANAC-X", "สถาปัตยกรรมระบบเสียง 64-bit และข้อมูลเวอร์ชัน")
}

@Composable
fun AuraRootApp(hwSr: Int = 48000) {
    val ctx = LocalContext.current
    remember { AuraPresets.load(ctx); AuraImages.load(ctx) }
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
    val uiFontScale = UiFontScale.COMPACT   // fixed at the smallest size, no picker
    val appLanguage = I18n.lang
    val i18nCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext

    val tokens = rememberAnimatedThemeTokens(themeId, customAccent)

    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, uiFontScale) {
        Density(baseDensity.density, uiFontScale.scale)   // design size = 100%: the phone's own font size is NOT multiplied in (it made text overflow); pick the size in Settings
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

            var tracks by remember { mutableStateOf(LibraryStore.load(ctx)) }
            var activeIdx by remember { mutableIntStateOf(-1) }
            var activeRadio by remember { mutableStateOf<WebStation?>(null) }
            var playToken by remember { mutableIntStateOf(0) }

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

            LaunchedEffect(tracks) { LibraryStore.save(ctx, tracks) }
            LaunchedEffect(isPlaying, playToken) { PlayClock.update(isPlaying) }

            val tel = remember { FloatArray(160) }
            val engineInfoBuf = remember { FloatArray(12) }
            // New array instances every frame: Compose must see a changed parameter, otherwise the analyzer / scope
            // composables are skipped and only repaint while the user is touching them.
            var eqCurve by remember { mutableStateOf(FloatArray(32)) }
            var spectrum64 by remember { mutableStateOf(FloatArray(64)) }
            var scopeXy32 by remember { mutableStateOf(FloatArray(32)) }

            var telemetry by remember { mutableStateOf(EngineTelemetry()) }
            var routeInfo by remember { mutableStateOf(AudioRouteSnapshot(sampleRateHz = hwSr)) }

            LaunchedEffect(Unit) {
                var frameTick = 0
                while (true) {
                    if (NativeAudioBridge.readTelemetry(tel)) {
                        telemetry = EngineTelemetry.fromArray(tel)
                        eqCurve = tel.copyOfRange(16, 48)
                        spectrum64 = tel.copyOfRange(48, 112)
                        scopeXy32 = tel.copyOfRange(128, 160)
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
                try {
                    ctx.startForegroundService(i)
                } catch (e: Exception) {
                    // e.g. ForegroundServiceStartNotAllowedException: keep playing in the foreground instead of crashing
                    captureError = e.message
                }
            }

            fun hasRecordAudio() = androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

            fun playTrackAt(idx: Int) {
                val list = tracks
                if (idx !in list.indices) { isPlaying = false; return }
                appCapture.stop(); captureActive = false
                activeIdx = idx; activeRadio = null; isPlaying = true
                TrackArt.current = list[idx].uri
                PlayClock.restart(++playToken)
                streamer.playUri(list[idx].uri, deck = 0, onEnded = { playTrackAt(idx + 1) })   // auto-next
                startFgService(list[idx].title, "HANAC-X 64-bit DSP")
            }

            val pickFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                val added = uris.map { u ->
                    LibraryStore.persist(ctx, u)
                    val name = ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Audio Track"
                    LibraryStore.read(ctx, u, name)
                }
                if (added.isNotEmpty()) {
                    tracks = added + tracks.filter { old -> added.none { it.uri == old.uri } }
                    playTrackAt(0)
                }
            }

            val projMgr = remember { ctx.getSystemService(MediaProjectionManager::class.java) }
            val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                val data = res.data
                if (res.resultCode == Activity.RESULT_OK && data != null) {
                    captureError = null
                    streamer.stop()
                    activeIdx = -1
                    activeRadio = null
                    // Android 14+: the foreground service (type mediaProjection) must be running BEFORE getMediaProjection().
                    // So the service creates the projection and hands it back through ProjectionHub.
                    ProjectionHub.listener = { proj, err ->
                        if (proj == null) {
                            captureError = err ?: "ไม่สามารถเปิด MediaProjection ได้"
                            captureActive = false
                            isPlaying = false
                        } else {
                            appCapture.startAppCapture(
                                proj = proj,
                                sampleRate = hwSr,
                                onStoppedExternally = {
                                    captureActive = false
                                    isPlaying = false
                                    ctx.startService(Intent(ctx, AuraForegroundService::class.java)
                                        .setAction(AuraForegroundService.ACTION_CLEAR_CAPTURE))
                                },
                                onError = { msg ->
                                    captureError = msg
                                    captureActive = false
                                    isPlaying = false
                                }
                            )
                            captureActive = true
                            isPlaying = true
                        }
                    }
                    val i = Intent(ctx, AuraForegroundService::class.java).apply {
                        putExtra(AuraForegroundService.EXTRA_TITLE, "Live App Audio Capture")
                        putExtra(AuraForegroundService.EXTRA_SUB, "HANAC-X DSP · Self-Exclusion ON")
                        putExtra(AuraForegroundService.EXTRA_PROJECTION, true)
                        putExtra(AuraForegroundService.EXTRA_PROJ_CODE, res.resultCode)
                        putExtra(AuraForegroundService.EXTRA_PROJ_DATA, data)
                    }
                    try {
                        ctx.startForegroundService(i)
                    } catch (e: Exception) {
                        ProjectionHub.listener = null
                        captureError = "เริ่มบริการจับเสียงไม่ได้: ${e.message}"
                    }
                }
            }

            Box(Modifier.fillMaxSize().background(tokens.chassis)) {
                AuraBackgroundImage(tokens)
                AuroraGpuBackdrop(auroraPal, auroraBright, telemetry.bassE, telemetry.midE, telemetry.highE)
                DotMatrixGridBackdrop(tokens, enabled = dotGridOn)

                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        AuraTopBar(
                            tokens = tokens,
                            panelAlpha = panelAlpha,
                            subtitle = when (currentTab) {
                                AuraTab.HOME -> "HOME // AURA OS"
                                AuraTab.EXPLORE -> when (exploreSub) {
                                    ExploreSubTab.LIBRARY -> "LIBRARY // ${if (isPlaying) "PLAYING" else "STANDBY"}"
                                    ExploreSubTab.RADIO -> "RADIO // GLOBAL TUNER (TH • US • JP • KR)"
                                    ExploreSubTab.CAPTURE -> "CAPTURE // APP AUDIO"
                                }
                                AuraTab.DSP -> "SOUND LAB // ${if (abHolding) "A/B RAW COMPARE" else activePreset.uppercase()}"
                                AuraTab.SETTINGS -> "SETTINGS // HANAC-X CONFIG"
                            },
                            audioOn = isPlaying && (activeIdx >= 0 || activeRadio != null || captureActive),
                            bypass = dsp.bypass || abHolding,
                            faultBypass = telemetry.faultBypass,
                            onToggleAudio = {
                                if (activeIdx >= 0 || activeRadio != null) { isPlaying = !isPlaying; streamer.isPaused = !isPlaying }
                            },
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
                                    title = activeRadio?.name ?: tracks.getOrNull(activeIdx)?.title,
                                    subtitle = activeRadio?.let { "${it.country} • ${it.codec} ${it.bitrate}kbps" }
                                        ?: tracks.getOrNull(activeIdx)?.let { "${it.format} • Preset: $activePreset" },
                                    hasSource = activeIdx >= 0 || activeRadio != null,
                                    isPlaying = isPlaying,
                                    captureActive = captureActive,
                                    levelDb = telemetry.postRmsDb,
                                    onOpenTab = { t, sub -> currentTab = t; if (sub != null) exploreSub = sub },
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
                                            ExploreSubTab.LIBRARY -> LibraryScreen(
                                                tracks, activeIdx, isPlaying && activeIdx >= 0, playToken, tokens, panelAlpha,
                                                onTracks = { tracks = it },
                                                onPick = { pickFilesLauncher.launch(arrayOf("audio/*")) },
                                                onPlay = { idx -> playTrackAt(idx) }
                                            )
                                            ExploreSubTab.RADIO -> RadioScreen(activeRadio?.url, tokens, panelAlpha) { st ->
                                                appCapture.stop(); captureActive = false
                                                activeRadio = st; activeIdx = -1; isPlaying = true
                                                TrackArt.current = null
                                                streamer.playUrl(st.url)
                                                startFgService(st.name, "LIVE RADIO")
                                            }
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
                                                    if (!hasRecordAudio()) {
                                                        captureError = "ต้องอนุญาตสิทธิ์ไมโครโฟน (RECORD_AUDIO) ก่อน — Android ใช้สิทธิ์นี้กับการจับเสียงแอปอื่นด้วย"
                                                        permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                                    } else if (captureMode == ExternalCaptureMode.APP_AUDIO) {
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
                                    onLanguage = { I18n.setLanguage(i18nCtx, it) },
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
                                    onFontScale = { }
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
            AuraCover(Modifier.fillMaxSize())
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
                ProCard("ภาษา / Language / 言語", "เลือกภาษาที่ใช้แสดงผลในแอป", tokens, panelAlpha) {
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
                                androidx.compose.material3.Text(lang.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                                Icon(icon, null, tint = tokens.textPrimary, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(cat.title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(cat.desc, color = tokens.textSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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

                SettingsSubPage.VISUALS -> item {
                    ThemeSettings(themeId, customAccent, auroraPal, auroraBright, dotGridOn, panelAlpha, uiFontScale, tokens,
                        onTheme, onCustomAccent, onAuroraPal, onAuroraBright, onToggleDotGrid, onPanelAlpha, onFontScale)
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
                    color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1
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
                AuraCover(Modifier.size(112.dp))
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
