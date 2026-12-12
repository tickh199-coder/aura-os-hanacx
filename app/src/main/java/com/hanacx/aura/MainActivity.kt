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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.hanacx.aura.audio.*
import com.hanacx.aura.model.*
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
    var auroraPal by remember { mutableStateOf(AuroraPalette.NORTHERN) }
    var auroraBright by remember { mutableFloatStateOf(0.85f) }
    var panelAlpha by remember { mutableFloatStateOf(0.84f) }
    var uiFontScale by remember { mutableStateOf(UiFontScale.STANDARD) }
    val tokens = rememberAnimatedThemeTokens(themeId)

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

            var dsp by remember { mutableStateOf(DspConfig()) }
            var activePreset by remember { mutableStateOf("Studio Reference") }
            var graphLocked by remember { mutableStateOf(false) }
            var selectedPeq by remember { mutableIntStateOf(0) }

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

            LaunchedEffect(dsp) {
                NativeAudioBridge.updateDspVector(dsp.toNativeVector())
            }

            LaunchedEffect(exploreSub, radioCountry) {
                if (exploreSub == ExploreSubTab.RADIO && radioStations.isEmpty()) {
                    radioLoading = true
                    radioStations = RadioBrowserClient.search(radioCountry, radioQuery)
                    radioLoading = false
                }
            }

            val tel = remember { FloatArray(64) }
            var bassE by remember { mutableFloatStateOf(0f) }
            var midE by remember { mutableFloatStateOf(0f) }
            var highE by remember { mutableFloatStateOf(0f) }
            var lDb by remember { mutableFloatStateOf(-60f) }
            var rDb by remember { mutableFloatStateOf(-60f) }
            var corr by remember { mutableFloatStateOf(1f) }
            var lufsM by remember { mutableFloatStateOf(-60f) }
            var lufsS by remember { mutableFloatStateOf(-60f) }
            var lufsI by remember { mutableFloatStateOf(-60f) }
            var preAmpDb by remember { mutableFloatStateOf(0f) }
            var limGrDb by remember { mutableFloatStateOf(0f) }
            val eqCurve = remember { FloatArray(32) }
            val spectrum16 = remember { FloatArray(16) }

            LaunchedEffect(Unit) {
                while (true) {
                    if (NativeAudioBridge.readTelemetry(tel)) {
                        limGrDb = tel[2]; lufsM = tel[5]; lufsS = tel[6]; lufsI = tel[7]
                        corr = tel[8]; lDb = tel[9]; rDb = tel[10]
                        bassE = tel[11]; midE = tel[12]; highE = tel[13]; preAmpDb = tel[14]
                        tel.copyInto(eqCurve, 0, 16, 48)
                        tel.copyInto(spectrum16, 0, 48, 64)
                    }
                    captureLevelDb = if (captureActive) appCapture.inputLevelDb else -60f
                    delay(16)
                }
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
                AuroraGpuBackdrop(auroraPal, auroraBright, bassE, midE, highE)

                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        AuraTopBar(
                            tokens = tokens, panelAlpha = panelAlpha, bypass = dsp.bypass,
                            status = "${currentTab.label} • ${if (dsp.bypass) "BYPASS" else activePreset}",
                            onToggleBypass = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                dsp = dsp.copy(bypass = !dsp.bypass)
                            },
                            onOpenRadio = { currentTab = AuraTab.EXPLORE; exploreSub = ExploreSubTab.RADIO }
                        )
                    },
                    bottomBar = {
                        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnimatedVisibility(
                                visible = activeIdx >= 0 || activeRadio != null || captureActive,
                                enter = slideInVertically { it / 2 } + fadeIn(),
                                exit = slideOutVertically { it / 2 } + fadeOut()
                            ) {
                                val miniTitle = when {
                                    captureActive && captureMode == ExternalCaptureMode.APP_AUDIO -> "Live App Capture → HANAC-X DSP"
                                    captureActive -> "External Mic / Line-In → HANAC-X DSP"
                                    activeRadio != null -> activeRadio!!.name
                                    else -> tracks[activeIdx].title
                                }
                                val miniSub = when {
                                    captureActive && captureMode == ExternalCaptureMode.APP_AUDIO -> "MediaProjection ${hwSr / 1000}kHz • Self-Exclude ON"
                                    captureActive -> "Low-Latency Mic ${hwSr / 1000}kHz • 64-bit DSP"
                                    activeRadio != null -> "LIVE RADIO • ${activeRadio!!.codec} ${activeRadio!!.bitrate}k"
                                    else -> "${tracks[activeIdx].format} • 64-bit Float DSP"
                                }
                                AuraMiniPlayer(
                                    title = miniTitle, subtitle = miniSub, isPlaying = isPlaying,
                                    bassEnergy = bassE,
                                    tokens = tokens, alpha = panelAlpha,
                                    onExpand = { showNowPlaying = true },
                                    onPlayPause = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying }
                                )
                            }
                            AuraBottomNav(currentTab, tokens, panelAlpha) {
                                if (it != currentTab) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentTab = it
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
                                    tokens = tokens, alpha = panelAlpha,
                                    trackCount = tracks.size, currentTrack = tracks.getOrNull(activeIdx),
                                    isPlaying = isPlaying, captureActive = captureActive,
                                    lufsS = lufsS, bassEnergy = bassE,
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
                                                lDb = lDb, rDb = rDb, corr = corr,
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
                                    dsp = dsp, labMode = labMode, activePreset = activePreset,
                                    graphLocked = graphLocked, selectedPeq = selectedPeq,
                                    eqCurve = eqCurve, spectrum16 = spectrum16,
                                    lDb = lDb, rDb = rDb, corr = corr,
                                    lufsM = lufsM, lufsS = lufsS, lufsI = lufsI,
                                    preAmpDb = preAmpDb, limGrDb = limGrDb,
                                    tokens = tokens, alpha = panelAlpha,
                                    onModeChange = { labMode = it },
                                    onUpdateDsp = { dsp = it },
                                    onApplyPreset = { p -> dsp = p.dsp; activePreset = p.name; selectedPeq = 0 },
                                    onToggleLock = { graphLocked = !graphLocked },
                                    onSelectPeq = { selectedPeq = it }
                                )

                                AuraTab.SETTINGS -> SettingsScreen(
                                    themeId = themeId, auroraPal = auroraPal,
                                    auroraBright = auroraBright, panelAlpha = panelAlpha,
                                    uiFontScale = uiFontScale,
                                    tokens = tokens,
                                    onTheme = { themeId = it },
                                    onAuroraPal = { auroraPal = it },
                                    onAuroraBright = { auroraBright = it },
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
                        subtitle = if (captureActive) "${hwSr / 1000}kHz • Self-Exclusion ON" else activeRadio?.let { "${it.codec} ${it.bitrate}kbps" } ?: tracks.getOrNull(activeIdx)?.format ?: "${hwSr / 1000}kHz Float",
                        isPlaying = isPlaying, bassE = bassE, lDb = lDb, rDb = rDb, corr = corr, lufsS = lufsS,
                        tokens = tokens,
                        onClose = { showNowPlaying = false },
                        onPlayPause = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying },
                        onOpenLab = { showNowPlaying = false; currentTab = AuraTab.DSP }
                    )
                }
            }
        }
    }
}

@Composable
fun AuraTopBar(tokens: AuraThemeTokens, panelAlpha: Float, bypass: Boolean, status: String, onToggleBypass: () -> Unit, onOpenRadio: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding()
            .background(tokens.surface.copy(alpha = panelAlpha))
            .border(0.5.dp, tokens.hairline)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(9.dp))
                    .background(tokens.elevated).border(1.dp, tokens.hairline, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) { Text("HX", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            Column {
                Text("AURA OS // HANAC-X", color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(status, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenRadio, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(tokens.elevated)) {
                Icon(Icons.Rounded.Radio, null, tint = tokens.textPrimary, modifier = Modifier.size(18.dp))
            }
            Box(
                Modifier.clip(RoundedCornerShape(9.dp))
                    .background(if (bypass) tokens.elevated else tokens.accent)
                    .clickable { onToggleBypass() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(if (bypass) "BYPASS" else "DSP ON", color = if (bypass) tokens.textMuted else tokens.accentFg, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AuraBottomNav(current: AuraTab, tokens: AuraThemeTokens, alpha: Float, onSelect: (AuraTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(tokens.elevated.copy(alpha = alpha)).border(1.dp, tokens.strong, RoundedCornerShape(22.dp)).padding(6.dp),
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
                    .clickable { onSelect(tab) }
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icons[i], null, tint = fg, modifier = Modifier.size(20.dp))
                Spacer(Modifier.height(3.dp))
                Text(tab.label, color = fg, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
fun AuraMiniPlayer(title: String, subtitle: String, isPlaying: Boolean, bassEnergy: Float, tokens: AuraThemeTokens, alpha: Float, onExpand: () -> Unit, onPlayPause: () -> Unit) {
    val pulse by animateFloatAsState(if (isPlaying) 1f + bassEnergy * 0.08f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "mp")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(tokens.elevated.copy(alpha = alpha)).border(1.dp, tokens.strong, RoundedCornerShape(16.dp))
            .clickable { onExpand() }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(44.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }
                .clip(RoundedCornerShape(11.dp)).background(tokens.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Album, null, tint = tokens.accent, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1)
        }
        IconButton(onClick = onPlayPause, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(tokens.accent)) {
            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tokens.accentFg)
        }
    }
}

@Composable
fun HomeScreen(
    tokens: AuraThemeTokens, alpha: Float, trackCount: Int, currentTrack: LocalTrack?,
    isPlaying: Boolean, captureActive: Boolean, lufsS: Float, bassEnergy: Float,
    onOpenTab: (AuraTab, ExploreSubTab?) -> Unit, onTogglePlay: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.strong, RoundedCornerShape(22.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            captureActive -> "LIVE EXTERNAL CAPTURE"
                            isPlaying -> "NOW PLAYING"
                            else -> "AURA OS // READY"
                        },
                        color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (lufsS > -100f) "%.1f LUFS".format(lufsS) else "−∞ LUFS",
                        color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp
                    )
                }
                Text(
                    if (captureActive) "กำลังประมวลผลเสียงจากภายนอก" else currentTrack?.title ?: "ยังไม่ได้เล่นอะไร",
                    color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    if (captureActive) "Rust 64-bit DSP + Oboe Low-Latency" else currentTrack?.format ?: "เลือกไฟล์เพลง วิทยุ หรือจับเสียงจากแอปอื่นได้ทันที",
                    color = tokens.textSecondary, fontSize = 13.sp
                )
                LiveSignalMeterBar(levelDb = -48f + bassEnergy * 45f, tokens = tokens, label = "ENGINE DYNAMICS")
                Button(
                    onClick = { if (currentTrack != null) onTogglePlay() else onOpenTab(AuraTab.EXPLORE, ExploreSubTab.LIBRARY) },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (currentTrack != null) (if (isPlaying) "หยุดชั่วคราว" else "เล่นต่อ") else "เปิดคลังเพลง", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("คลังเพลง", "$trackCount เพลง", Icons.Rounded.MusicNote, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.LIBRARY) }
                HomeTile("วิทยุ", "คลื่นทั่วโลก", Icons.Rounded.Radio, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.RADIO) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("จับเสียงนอกแอป", "App & Mic Capture", Icons.Rounded.Headphones, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.EXPLORE, ExploreSubTab.CAPTURE) }
                HomeTile("Sound Lab", "Rust DSP 64-bit", Icons.Rounded.Tune, tokens, alpha, Modifier.weight(1f)) { onOpenTab(AuraTab.DSP, null) }
            }
        }
    }
}

@Composable
fun HomeTile(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tokens: AuraThemeTokens, alpha: Float, mod: Modifier, onClick: () -> Unit) {
    Column(
        mod.clip(RoundedCornerShape(18.dp)).background(tokens.surface.copy(alpha = alpha))
            .border(1.dp, tokens.hairline, RoundedCornerShape(18.dp)).clickable { onClick() }.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, tint = tokens.accent, modifier = Modifier.size(24.dp))
        Text(title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = tokens.textSecondary, fontSize = 12.sp)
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

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(tracks) { idx, t ->
                val cur = idx == activeIdx
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (cur) tokens.elevated else tokens.surface.copy(alpha = alpha))
                        .border(1.dp, if (cur) tokens.accent else tokens.hairline, RoundedCornerShape(14.dp))
                        .clickable { onPlay(idx) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.format, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                    Icon(if (cur) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null, tint = tokens.accent)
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
                    Modifier.clip(RoundedCornerShape(99.dp))
                        .background(if (sel) tokens.accent else tokens.surface.copy(alpha = alpha))
                        .border(1.dp, tokens.hairline, RoundedCornerShape(99.dp))
                        .clickable { onSelectCountry(code) }.padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text(label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query, onValueChange = onQueryChange, placeholder = { Text("ค้นหาคลื่นวิทยุ...", fontSize = 13.sp) },
                singleLine = true, modifier = Modifier.weight(1f)
            )
            Button(onClick = onSearch, colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg)) {
                Text("ค้นหา", fontSize = 13.sp)
            }
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = tokens.accent) }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(stations) { _, st ->
                    val cur = st.url == activeUrl
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (cur) tokens.elevated else tokens.surface.copy(alpha = alpha))
                            .border(1.dp, if (cur) tokens.accent else tokens.hairline, RoundedCornerShape(14.dp))
                            .clickable { onPlayStation(st) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
                    ) {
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

@Composable
fun CaptureScreen(
    active: Boolean,
    mode: ExternalCaptureMode,
    inputLevelDb: Float,
    lDb: Float,
    rDb: Float,
    corr: Float,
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
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(tokens.surface.copy(alpha = alpha))
                    .border(1.dp, tokens.strong, RoundedCornerShape(18.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("จับเสียงนอกแอปแบบเรียลไทม์", color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "ส่งเสียงจาก Spotify, YouTube, เกม หรือ Line-In เข้าเครื่องยนต์ C++26 + Rust DSP 64-bit โดยตัดเสียงย้อนกลับอัตโนมัติ (excludeUid)",
                    color = tokens.textSecondary, fontSize = 13.sp
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExternalCaptureMode.entries.forEach { m ->
                        val sel = m == mode
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (sel) tokens.accent else tokens.elevated)
                                .border(1.dp, tokens.hairline, RoundedCornerShape(10.dp))
                                .clickable(enabled = !active) { onSelectMode(m) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(m.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }

                Text(
                    "Pipeline: ${sampleRate / 1000} kHz Stereo · Zero-Click Ramp · Feedback Guard ON",
                    color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp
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
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (active) "หยุดจับเสียงภายนอก" else "เริ่มจับเสียงเข้า HANAC-X DSP", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (active) {
            item {
                DualNeedleVuMeter(lDb, rDb, corr, tokens)
            }
        }
    }
}

@Composable
fun SoundLabScreen(
    dsp: DspConfig, labMode: LabMode, activePreset: String, graphLocked: Boolean, selectedPeq: Int,
    eqCurve: FloatArray, spectrum16: FloatArray,
    lDb: Float, rDb: Float, corr: Float, lufsM: Float, lufsS: Float, lufsI: Float,
    preAmpDb: Float, limGrDb: Float, tokens: AuraThemeTokens, alpha: Float,
    onModeChange: (LabMode) -> Unit, onUpdateDsp: (DspConfig) -> Unit, onApplyPreset: (AuraPreset) -> Unit,
    onToggleLock: () -> Unit, onSelectPeq: (Int) -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LabMode.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { m ->
                            val sel = m == labMode
                            val bg by animateColorAsState(if (sel) tokens.accent else tokens.elevated, tween(180), label = "lmBg")
                            val fg by animateColorAsState(if (sel) tokens.accentFg else tokens.textSecondary, tween(180), label = "lmFg")
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                    .background(bg)
                                    .clickable { onModeChange(m) }.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(m.label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                        }
                    }
                }
            }
        }

        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("LUFS · ITU-R BS.1770-4", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Switch(checked = dsp.loudAutoOn, onCheckedChange = { onUpdateDsp(dsp.copy(loudAutoOn = it)) })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LufsCell("MOMENTARY", lufsM, tokens, Modifier.weight(1f))
                    LufsCell("SHORT-TERM", lufsS, tokens, Modifier.weight(1f))
                    LufsCell("INTEGRATED", lufsI, tokens, Modifier.weight(1f))
                }
            }
        }

        item {
            AnimatedContent(
                targetState = labMode,
                transitionSpec = {
                    (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 20 }) togetherWith fadeOut(tween(150))
                },
                label = "labModeContent"
            ) { mode ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (mode) {
                        LabMode.QUICK -> {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("True PEQ + Live Spectrum • Preamp ${"%.1f".format(preAmpDb)} dB", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Box(
                                        Modifier.clip(RoundedCornerShape(8.dp))
                                            .background(if (graphLocked) tokens.accent else tokens.elevated)
                                            .clickable { onToggleLock() }.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) { Text(if (graphLocked) "ล็อคกราฟ: ON" else "ล็อคกราฟ: OFF", color = if (graphLocked) tokens.accentFg else tokens.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                }
                                InteractivePeqCanvas(dsp.peqBands, eqCurve, spectrum16, selectedPeq.coerceIn(0, (dsp.peqBands.size - 1).coerceAtLeast(0)), graphLocked, tokens, onSelectPeq) { idx, fc, g ->
                                    val next = dsp.peqBands.toMutableList()
                                    if (idx in next.indices) {
                                        next[idx] = next[idx].copy(fc = fc, gainDb = g)
                                        onUpdateDsp(dsp.copy(peqBands = next))
                                    }
                                }
                            }
                            DualNeedleVuMeter(lDb, rDb, corr, tokens)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) { AuraRotaryKnob("Bass", dsp.bassDb, -12f, 12f, 0f, " dB", "${dsp.bassFreq.toInt()} Hz", tokens) { onUpdateDsp(dsp.copy(bassDb = it)) } }
                                Box(Modifier.weight(1f)) { AuraRotaryKnob("Clarity", dsp.clarityDb, 0f, 9f, 0f, " dB", "2.8 kHz", tokens) { onUpdateDsp(dsp.copy(clarityDb = it)) } }
                                Box(Modifier.weight(1f)) { AuraRotaryKnob("Width", dsp.widthPct, 0f, 200f, 100f, "%", "M/S", tokens) { onUpdateDsp(dsp.copy(widthPct = it)) } }
                                Box(Modifier.weight(1f)) { AuraRotaryKnob("Room", dsp.roomMixPct, 0f, 100f, 0f, "%", "8-FDN", tokens) { onUpdateDsp(dsp.copy(roomMixPct = it)) } }
                            }
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Presets ($activePreset)", color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                AuraPresets.ALL.forEach { p ->
                                    val sel = p.name == activePreset
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) tokens.accent.copy(alpha = 0.16f) else tokens.elevated)
                                            .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                            .clickable { onApplyPreset(p) }.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(p.name, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Text(p.desc, color = tokens.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(p.badge, color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                        LabMode.TONE -> DspSlidersCard("Tone & EQ", tokens, alpha) {
                            DspSliderRow("Bass Gain", dsp.bassDb, -12f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(bassDb = it)) }
                            DspSliderRow("Bass Freq", dsp.bassFreq, 40f, 250f, " Hz", tokens) { onUpdateDsp(dsp.copy(bassFreq = it)) }
                            DspSliderRow("Mid (1kHz)", dsp.midDb, -12f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(midDb = it)) }
                            DspSliderRow("Treble (10kHz)", dsp.trebleDb, -12f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(trebleDb = it)) }
                            DspSliderRow("Mud Cut (280Hz)", dsp.mudCutDb, 0f, 6f, " dB", tokens) { onUpdateDsp(dsp.copy(mudCutDb = it)) }
                        }
                        LabMode.VOCAL -> DspSlidersCard("Vocal & Clarity", tokens, alpha) {
                            DspSliderRow("Vocal Clarity (2.8kHz)", dsp.clarityDb, 0f, 9f, " dB", tokens) { onUpdateDsp(dsp.copy(clarityDb = it)) }
                            DspSliderRow("De-esser Depth", dsp.deEsserDepthDb, 0f, 8f, " dB", tokens) { onUpdateDsp(dsp.copy(deEsserDepthDb = it)) }
                            DspSliderRow("De-esser Threshold", dsp.deEsserThreshDb, -36f, -6f, " dB", tokens) { onUpdateDsp(dsp.copy(deEsserThreshDb = it)) }
                        }
                        LabMode.DYNAMICS -> DspSlidersCard("Master Stage & Dynamics (GR: -${"%.1f".format(limGrDb)} dB)", tokens, alpha) {
                            DspSliderRow("Bass Exciter", dsp.exciterPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(exciterPct = it)) }
                            DspSliderRow("Virtual Bass", dsp.vbassPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(vbassPct = it)) }
                            DspSliderRow("Air Exciter (>5kHz)", dsp.airPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(airPct = it)) }
                            DspSliderRow("Glue Compressor", dsp.gluePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(gluePct = it)) }
                            DspSliderRow("3-Band LR4 Amount", dsp.mbPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(mbPct = it)) }
                            DspSliderRow("True-Peak Ceiling", dsp.limiterCeilDb, -6f, -0.1f, " dBFS", tokens) { onUpdateDsp(dsp.copy(limiterCeilDb = it)) }
                        }
                        LabMode.SPATIAL -> DspSlidersCard("Soundstage • 8-Ch FDN Concert Hall • Crossfeed", tokens, alpha) {
                            DspSliderRow("Stereo Width (M/S)", dsp.widthPct, 0f, 200f, "%", tokens) { onUpdateDsp(dsp.copy(widthPct = it)) }
                            DspSliderRow("Stage Distance", dsp.stagePct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(stagePct = it)) }
                            DspSliderRow("Concert Hall Mix", dsp.roomMixPct, 0f, 100f, "%", tokens) { onUpdateDsp(dsp.copy(roomMixPct = it)) }
                            DspSliderRow("Room Size", dsp.roomSizePct, 65f, 150f, "%", tokens) { onUpdateDsp(dsp.copy(roomSizePct = it)) }
                            DspSliderRow("Room Damping", dsp.roomDampingPct, 5f, 80f, "%", tokens) { onUpdateDsp(dsp.copy(roomDampingPct = it)) }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Headphone Crossfeed", color = tokens.textPrimary, fontSize = 13.sp)
                                Switch(checked = dsp.crossfeedOn, onCheckedChange = { onUpdateDsp(dsp.copy(crossfeedOn = it)) })
                            }
                            DspSliderRow("Crossfeed Level", dsp.crossfeedLevelDb, 3f, 12f, " dB", tokens) { onUpdateDsp(dsp.copy(crossfeedLevelDb = it)) }
                        }
                        LabMode.NEURAL -> DspSlidersCard("4-Stem Matrix & Protection", tokens, alpha) {
                            dsp.stems.forEachIndexed { idx, s ->
                                DspSliderRow("${s.label} Gain", s.gainDb, -12f, 6f, " dB", tokens) { g ->
                                    val next = dsp.stems.toMutableList()
                                    next[idx] = next[idx].copy(gainDb = g)
                                    onUpdateDsp(dsp.copy(stems = next))
                                }
                            }
                            Button(onClick = { NativeAudioBridge.rearmDsp() }, colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg)) {
                                Text("Re-arm Rust DSP", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LufsCell(label: String, v: Float, tokens: AuraThemeTokens, mod: Modifier) {
    Column(mod.clip(RoundedCornerShape(10.dp)).background(tokens.elevated).padding(10.dp)) {
        Text(label, color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Text(if (v > -100f) "%.1f".format(v) else "−∞", color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DspSlidersCard(title: String, tokens: AuraThemeTokens, alpha: Float, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(tokens.surface.copy(alpha = alpha)).border(1.dp, tokens.hairline, RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
fun DspSliderRow(label: String, value: Float, min: Float, max: Float, unit: String, tokens: AuraThemeTokens, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = tokens.textPrimary, fontSize = 13.sp)
            Text("${"%.1f".format(value)}$unit", color = tokens.accent, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Slider(value = value, onValueChange = onChange, valueRange = min..max)
    }
}

@Composable
fun SettingsScreen(
    themeId: AuraThemeId, auroraPal: AuroraPalette, auroraBright: Float, panelAlpha: Float,
    uiFontScale: UiFontScale,
    tokens: AuraThemeTokens, onTheme: (AuraThemeId) -> Unit, onAuroraPal: (AuroraPalette) -> Unit,
    onAuroraBright: (Float) -> Unit, onPanelAlpha: (Float) -> Unit, onFontScale: (UiFontScale) -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
        item {
            DspSlidersCard("ธีมวัสดุ 5 แบบ (Smooth Animated Themes)", tokens, panelAlpha) {
                AuraThemeId.entries.forEach { id ->
                    val sel = id == themeId
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (sel) tokens.accent else tokens.elevated)
                            .clickable { onTheme(id) }.padding(13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(id.title, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (sel) Text("ACTIVE", color = tokens.accentFg, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            DspSlidersCard("ขนาดตัวอักษร UI (Dynamic Font Scale)", tokens, panelAlpha) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    UiFontScale.entries.forEach { fs ->
                        val sel = fs == uiFontScale
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (sel) tokens.accent else tokens.elevated)
                                .clickable { onFontScale(fs) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(fs.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }
        item {
            DspSlidersCard("Aurora 2.0 (AGSL GPU) & Transparency", tokens, panelAlpha) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuroraPalette.entries.forEach { p ->
                        val sel = p == auroraPal
                        Box(
                            Modifier.clip(RoundedCornerShape(99.dp))
                                .background(if (sel) tokens.accent else tokens.elevated)
                                .clickable { onAuroraPal(p) }.padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text(p.title, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                    }
                }
                DspSliderRow("Aurora Brightness", auroraBright * 100f, 0f, 100f, "%", tokens) { onAuroraBright(it / 100f) }
                DspSliderRow("Panel Opacity", panelAlpha * 100f, 20f, 100f, "%", tokens) { onPanelAlpha(it / 100f) }
            }
        }
    }
}

@Composable
fun NowPlayingDrawer(
    title: String, subtitle: String, isPlaying: Boolean,
    bassE: Float, lDb: Float, rDb: Float, corr: Float, lufsS: Float,
    tokens: AuraThemeTokens,
    onClose: () -> Unit, onPlayPause: () -> Unit, onOpenLab: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "vinyl")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "deg")
    val ringScale by animateFloatAsState(if (isPlaying) 1f + bassE * 0.14f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "rs")

    Column(
        Modifier.fillMaxSize().background(tokens.chassis.copy(alpha = 0.96f))
            .statusBarsPadding().navigationBarsPadding().padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = tokens.textPrimary) }
            Text(
                "NOW PLAYING • ${if (lufsS > -100f) "%.1f LUFS".format(lufsS) else "−∞ LUFS"}",
                color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp
            )
            IconButton(onClick = onOpenLab) { Icon(Icons.Rounded.Tune, null, tint = tokens.accent) }
        }
        Box(
            Modifier.size(220.dp)
                .graphicsLayer { scaleX = ringScale; scaleY = ringScale }
                .rotate(if (isPlaying) spin else 0f)
                .clip(CircleShape)
                .background(tokens.elevated).border(2.dp, tokens.strong, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(tokens.accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, tint = tokens.accentFg, modifier = Modifier.size(32.dp))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(title, color = tokens.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            DualNeedleVuMeter(lDb, rDb, corr, tokens)
        }
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(tokens.accent).clickable { onPlayPause() },
            contentAlignment = Alignment.Center
        ) {
            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = tokens.accentFg, modifier = Modifier.size(36.dp))
        }
    }
}
