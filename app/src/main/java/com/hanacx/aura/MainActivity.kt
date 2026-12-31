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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import com.hanacx.aura.ui.Text
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
        DiagLog.install(applicationContext)
        HiResDirect.init(applicationContext)
        com.hanacx.aura.audio.UsbDirect.init(applicationContext)
        DiagLog.log("APP", "onCreate (rotation-safe config) SDK ${android.os.Build.VERSION.SDK_INT}")
        NativeAudioBridge.startEngine(hwSr)
        ImpulseResponseStore.scope.launch { ImpulseResponseStore.init(applicationContext) }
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
    AUDIO("Audio Output & Generators", "Buffer size, Sample rate, แหล่งกำเนิดเสียงทดสอบ (Pink Noise / Sine Sweep / 1 kHz) และสถานะ Oboe จริง"),
    VISUALS("Theme & Appearance", "เปลี่ยน 5 ธีมวัสดุฮาร์ดแวร์, สีเน้นอิสระ, Dot-Matrix, รูปพื้นหลัง และรูปปกเพลง"),
    MATRIX("Connection Matrix", "ตรวจสอบสถานะการเชื่อมต่อโค้ดจริง: เชื่อมต่อแล้ว, มีโครงสร้าง, ต้องยืนยัน, แนวคิด"),
    ABOUT("About HANAC-X", "สถาปัตยกรรมระบบเสียง, ส่งออก/นำเข้า AutoEQ และ JSON Config และล้างรูปภาพที่อัปโหลด"),
    DIAG("Diagnostics & Notes · ตรวจระบบ", "ตรวจเส้นทางเสียง ตัวจับเสียง UI/ความลื่นไหล การเล่น + สมุดบันทึกอาการ และปุ่มคัดลอกรายงานให้ Claude อ่าน")
}

@Composable
fun AuraRootApp(hwSr: Int = 48000) {
    val ctx = LocalContext.current
    remember { AuraPresets.load(ctx); AuraImages.load(ctx) }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val streamer = remember { com.hanacx.aura.audio.NetWatch.start(ctx); AuraTrackStreamer(ctx) }
    val appCapture = remember { AuraAppCaptureSession() }

    DisposableEffect(Unit) {
        onDispose {
            streamer.stop()
            appCapture.stop()
        }
    }

    val savedTheme = remember { AuraLook.load(ctx); PeqLook.load(ctx); AuraLook.loadTheme(ctx) }
    var themeId by remember { mutableStateOf(AuraThemeId.entries.firstOrNull { it.name == savedTheme?.theme } ?: AuraThemeId.OLED) }
    var customAccent by remember { mutableStateOf<Color?>(savedTheme?.accent?.let { Color(it) }) }
    var auroraPal by remember { mutableStateOf(AuroraPalette.entries.firstOrNull { it.name == savedTheme?.aurora } ?: AuroraPalette.NORTHERN) }
    var auroraBright by remember { mutableFloatStateOf(savedTheme?.bright ?: 0.85f) }
    var dotGridOn by remember { mutableStateOf(savedTheme?.dot ?: true) }
    var panelAlpha by remember { mutableFloatStateOf(savedTheme?.panel ?: 0.84f) }
    LaunchedEffect(themeId, customAccent, auroraPal, auroraBright, dotGridOn, panelAlpha) {
        kotlinx.coroutines.delay(600)
        AuraLook.saveTheme(ctx, themeId.name, customAccent?.toArgb(), auroraPal.name, auroraBright, dotGridOn, panelAlpha)
    }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var idleDim by remember { mutableStateOf(false) }
    val uiFontScale = UiFontScale.COMPACT   // fixed at the smallest size, no picker
    val appLanguage = I18n.lang
    val i18nCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext

    var radioArt by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(TrackArt.current) { TrackArt.current?.let { TrackArt.ensure(i18nCtx, it); TrackArt.ensureThumb(i18nCtx, it) } }
    val coverArt = radioArt ?: TrackArt.get(TrackArt.current)
    val coverPal = rememberCoverPalette(coverArt, Color.Unspecified)
    val effAccent = if (AuraLook.coverAccent && coverArt != null && coverPal[0] != Color.Unspecified) coverPal[0] else customAccent
    val tokens = rememberAnimatedThemeTokens(themeId, effAccent)

    val baseDensity = LocalDensity.current
    val uiZoom = AuraLook.uiZoom / 100f
    val scaledDensity = remember(baseDensity, uiFontScale, uiZoom) {
        Density(baseDensity.density * uiZoom, uiFontScale.scale)   // design size = 100%: the phone's own font size is NOT multiplied in (it made text overflow); pick the size in Settings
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

            val restored = remember { AuraPresetStorage.loadSession(ctx) }
            var dsp by remember { mutableStateOf(restored?.first ?: DspConfig()) }
            var activePreset by remember { mutableStateOf(restored?.second ?: "Studio Reference") }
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
            val radioLogoNow = rememberRadioLogo(activeRadio?.icon, activeRadio?.url ?: "")
            LaunchedEffect(radioLogoNow, activeRadio) { radioArt = if (activeRadio != null) radioLogoNow else null }
            var playToken by remember { mutableIntStateOf(0) }

            var isPlaying by remember { mutableStateOf(false) }
            var testSignal by remember { mutableStateOf(0) }
            var captureActive by remember { mutableStateOf(false) }
            var captureT0 by remember { mutableLongStateOf(0L) }
            var captureSilentWarned by remember { mutableStateOf(false) }
            var captureMode by remember { mutableStateOf(ExternalCaptureMode.APP_AUDIO) }
            var captureLevelDb by remember { mutableFloatStateOf(-60f) }
            var captureError by remember { mutableStateOf<String?>(null) }
            var showNowPlaying by remember { mutableStateOf(false) }
            var shuffleOn by remember { mutableStateOf(false) }
            var sleepMin by remember { mutableIntStateOf(0) }
            LaunchedEffect(sleepMin) {
                if (sleepMin > 0) {
                    delay(sleepMin * 60_000L)
                    streamer.isPaused = true; isPlaying = false; sleepMin = 0
                }
            }

            var pendingCaptureStart by remember { mutableStateOf(false) }
            var captureStartTick by remember { mutableIntStateOf(0) }
            val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
                DiagLog.log("CAPTURE", "permission result: ${granted.entries.joinToString { it.key.substringAfterLast('.') + "=" + it.value }}")
                if (pendingCaptureStart && granted[Manifest.permission.RECORD_AUDIO] == true) { pendingCaptureStart = false; captureStartTick++ }
            }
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

            // App-audio capture: the source app keeps playing its own copy, and our delayed copy comb-filters against it,
            // which thins the low end. Compensate automatically with a bass lift (kept on top of the user's own setting, capped at +12 dB).
            val captureComp = captureActive && captureMode == ExternalCaptureMode.APP_AUDIO
            val directOn by HiResDirect.enabled
            val effectiveDsp = remember(dsp, abHolding, abLoudnessMatch, abLockedDeltaDb, captureComp, directOn) {
                val base = if (!abHolding) {
                    if (captureComp) dsp.copy(bassDb = (dsp.bassDb + 8f).coerceAtMost(12f).coerceAtLeast(dsp.bassDb))
                    else dsp
                }
                else dsp.copy(
                    bypass = true,
                    monitorGainDb = if (abLoudnessMatch) (dsp.monitorGainDb + abLockedDeltaDb).coerceIn(-12f, 6f) else dsp.monitorGainDb
                )
                if (directOn) base.copy(bypass = true) else base   // Hi-Res Direct: nothing between the decoder and the DAC
            }
            LaunchedEffect(effectiveDsp) {
                NativeAudioBridge.updateDspVector(effectiveDsp.toNativeVector())
            }
            // Auto-save the tuning (debounced) so settings survive the process being killed.
            LaunchedEffect(dsp, activePreset) {
                kotlinx.coroutines.delay(700)
                AuraPresetStorage.saveSession(ctx, dsp, activePreset)
            }
            // System-effect mode: mirror the tuning into other apps' audio sessions (debounced).
            LaunchedEffect(effectiveDsp) {
                kotlinx.coroutines.delay(90)
                SystemEffectHost.update(effectiveDsp)
            }

            LaunchedEffect(tracks) { LibraryStore.save(ctx, tracks) }
            LaunchedEffect(isPlaying, playToken) { PlayClock.update(isPlaying) }

            val tel = remember { FloatArray(192) }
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
                        LiveSpectrum.pre = tel.copyOfRange(160, 192)
                    }
                    if (frameTick % 15 == 0) {
                        routeInfo = readAudioRouteSnapshot(ctx, engineInfoBuf)
                    }
                    frameTick++
                    captureLevelDb = if (captureActive) appCapture.inputLevelDb else -60f
                    if (captureActive && captureMode == ExternalCaptureMode.APP_AUDIO && captureError == null && System.currentTimeMillis() - captureT0 > 6000 && captureLevelDb <= -59f && !captureSilentWarned) {
                        captureSilentWarned = true
                        // Only a capture that has NEVER heard anything is an error; a source app that was merely paused mid-session is not.
                        if (appCapture.captureEverHadAudio()) DiagLog.log("CAPTURE", "source went quiet for 6s (paused?): ${appCapture.captureStats()}")
                        else captureError = "จับเสียงอยู่แต่ไม่ได้ยินอะไรเลย 6 วินาที — เปิดเพลงในแอปต้นทางก่อน และบางแอป (เช่น Netflix, บางแอปสตรีมมิ่ง) ห้ามจับเสียงตามนโยบาย ลองกับเครื่องเล่น/เบราว์เซอร์/YouTube แทน"
                        if (captureError != null) DiagLog.log("CAPTURE", "silent for 6s: ${appCapture.captureStats()}")
                    }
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
                        loudAutoOn = p.dsp.loudAutoOn || dsp.loudAutoOn,
                        subFocusPct = if (p.dsp.subFocusPct > 0f) p.dsp.subFocusPct else dsp.subFocusPct, subFocusHz = if (p.dsp.subFocusPct > 0f) p.dsp.subFocusHz else dsp.subFocusHz,
                        ensMixPct = if (p.dsp.ensMixPct > 0f) p.dsp.ensMixPct else dsp.ensMixPct, ensVoices = if (p.dsp.ensMixPct > 0f) p.dsp.ensVoices else dsp.ensVoices,
                        tapeMixPct = if (p.dsp.tapeMixPct > 0f) p.dsp.tapeMixPct else dsp.tapeMixPct, tapeDrivePct = if (p.dsp.tapeMixPct > 0f) p.dsp.tapeDrivePct else dsp.tapeDrivePct,
                        voxExcPct = if (p.dsp.voxExcPct > 0f) p.dsp.voxExcPct else dsp.voxExcPct,
                        loudPct = if (p.dsp.loudPct > 0f) p.dsp.loudPct else dsp.loudPct, loudPhon = if (p.dsp.loudPct > 0f) p.dsp.loudPhon else dsp.loudPhon,
                        msEnhancePct = if (p.dsp.msEnhancePct > 0f) p.dsp.msEnhancePct else dsp.msEnhancePct,
                        kickOn = p.dsp.kickOn || dsp.kickOn, resoOn = p.dsp.resoOn || dsp.resoOn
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

            fun nextIndex(cur: Int, wrap: Boolean): Int {
                val n = tracks.size
                if (n == 0) return -1
                if (shuffleOn && n > 1) { var r: Int; do { r = (0 until n).random() } while (r == cur); return r }
                return if (cur + 1 < n) cur + 1 else if (wrap) 0 else n
            }

            var captureIntent by remember { mutableIntStateOf(0) }   // bumped whenever the user picks another source; aborts a capture still waiting for its projection
            fun playTrackAt(idx: Int) {
                captureIntent++
                val list = tracks
                if (idx !in list.indices) { isPlaying = false; return }
                appCapture.stop(); captureActive = false
                activeIdx = idx; activeRadio = null; isPlaying = true
                DiagLog.log("PLAY", "track #$idx ${list[idx].title} (${list[idx].format})")
                TrackArt.current = list[idx].uri
                PlayClock.restart(++playToken)
                streamer.playUri(list[idx].uri, deck = 0, onEnded = { playTrackAt(nextIndex(idx, false)) })   // auto-next
                startFgService(list[idx].title, "HANAC-X 64-bit DSP")
            }

            val pickFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                val okExt = setOf("flac", "wav", "mp3", "m4a", "aac", "ogg", "opus", "dsf", "dff", "wma", "mka", "amr", "3gp", "aif", "aiff", "mp4")
                val added = uris.mapNotNull { u ->
                    val name = ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Audio Track"
                    val mime = ctx.contentResolver.getType(u).orEmpty()
                    // "octet-stream" is how many phones label .dsf/.dff, so those are kept by extension only
                    if (!mime.startsWith("audio/") && name.substringAfterLast('.', "").lowercase() !in okExt) return@mapNotNull null
                    LibraryStore.persist(ctx, u)
                    LibraryStore.read(ctx, u, name)
                }
                // a file already in the library under another URI (same name and size) is not added a second time
                val fresh = added.dedupe().filter { a -> tracks.none { it.uri != a.uri && it.dupKey == a.dupKey } }
                if (fresh.isNotEmpty()) {
                    val added = fresh
                    tracks = added + tracks.filter { old -> added.none { it.uri == old.uri } }
                    playTrackAt(0)
                }
            }

            val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
                if (tree != null) scope.launch {
                    LibraryStore.persist(ctx, tree)
                    val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LibraryStore.scan(ctx, tree) }
                    tracks = (tracks + found).dedupe()
                }
            }

            val projMgr = remember { ctx.getSystemService(MediaProjectionManager::class.java) }
            val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                val data = res.data
                DiagLog.log("CAPTURE", "screen-capture dialog result code=${res.resultCode} data=${data != null}")
                if (res.resultCode != Activity.RESULT_OK || data == null) captureError = "ยกเลิกการอนุญาตจับเสียง — ในหน้าต่างระบบให้เลือก “แชร์ทั้งหน้าจอ / Entire screen” แล้วกดเริ่ม"
                if (res.resultCode == Activity.RESULT_OK && data != null) {
                    captureError = null
                    val myIntent = ++captureIntent
                    streamer.stop()
                    activeIdx = -1
                    activeRadio = null
                    // Android 14+: the foreground service (type mediaProjection) must be running BEFORE getMediaProjection().
                    // So the service creates the projection and hands it back through ProjectionHub.
                    ProjectionHub.listener = { proj, err ->
                        if (proj == null) {
                            captureError = err ?: "ไม่สามารถเปิด MediaProjection ได้"
                            DiagLog.log("CAPTURE", "projection failed: ${captureError}")
                            captureActive = false
                            isPlaying = false
                        } else if (myIntent != captureIntent) {
                            // the user started a track / station while the system was still handing over the projection
                            DiagLog.log("CAPTURE", "projection arrived after the source changed - discarded")
                            runCatching { proj.stop() }
                            ctx.startService(Intent(ctx, AuraForegroundService::class.java).setAction(AuraForegroundService.ACTION_CLEAR_CAPTURE))
                        } else {
                            streamer.stop()
                            appCapture.startAppCapture(
                                proj = proj,
                                sampleRate = hwSr,
                                onStoppedExternally = {
                                    DiagLog.log("CAPTURE", "stopped externally")
                                    captureActive = false
                                    isPlaying = false
                                    ctx.startService(Intent(ctx, AuraForegroundService::class.java)
                                        .setAction(AuraForegroundService.ACTION_CLEAR_CAPTURE))
                                },
                                onError = { msg ->
                                    DiagLog.log("CAPTURE", "error: $msg")
                                    captureError = msg
                                    captureActive = false
                                    isPlaying = false
                                }
                            )
                            captureActive = true
                            isPlaying = true
                            captureT0 = System.currentTimeMillis()
                            DiagLog.log("CAPTURE", "app capture started @${hwSr}Hz")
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

            fun playRadio(st: WebStation) {
                captureIntent++
                appCapture.stop(); captureActive = false
                activeRadio = st; activeIdx = -1; isPlaying = true
                DiagLog.log("PLAY", "radio ${st.name} ${st.codec} ${st.bitrate}kbps")
                TrackArt.current = null
                streamer.playUrl(st.url) {
                    if (activeRadio?.url != st.url) return@playUrl   // stale failure from a station the user already left
                    isPlaying = false
                    android.widget.Toast.makeText(ctx, "สถานี “${st.name}” เล่นไม่ได้ (ไม่มีสัญญาณหรือรูปแบบไม่รองรับ) ลองสถานีอื่น", android.widget.Toast.LENGTH_LONG).show()
                }
                startFgService(st.name, "LIVE RADIO")
            }
            fun stepRadio(dir: Int) {
                val q = RadioQueue.list
                val cur = activeRadio ?: return
                if (q.size < 2) return
                val i = q.indexOfFirst { it.url == cur.url }
                val n = if (i < 0) 0 else ((i + dir) % q.size + q.size) % q.size
                playRadio(q[n])
            }
            fun doStartCapture() {
                captureError = null
                captureSilentWarned = false
                DiagLog.log("CAPTURE", "start pressed mode=${captureMode.name} micPerm=${hasRecordAudio()} sdk=${Build.VERSION.SDK_INT}")
                if (!hasRecordAudio()) {
                    pendingCaptureStart = true
                    captureError = "ต้องอนุญาตสิทธิ์ไมโครโฟน (RECORD_AUDIO) ก่อน — Android ใช้สิทธิ์นี้กับการจับเสียงแอปอื่นด้วย กดอนุญาตแล้วระบบจะเริ่มให้เอง"
                    permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                } else if (captureMode == ExternalCaptureMode.APP_AUDIO) {
                    val intent = try {
                        if (Build.VERSION.SDK_INT >= 34) projMgr?.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
                        else projMgr?.createScreenCaptureIntent()
                    } catch (e: Exception) { DiagLog.log("CAPTURE", "intent error: ${e.message}"); projMgr?.createScreenCaptureIntent() }
                    if (intent != null) {
                        try { captureLauncher.launch(intent) } catch (e: Exception) {
                            captureError = "เปิดหน้าต่างขออนุญาตจับเสียงไม่ได้: ${e.message}"
                            DiagLog.log("CAPTURE", "launch failed: ${e.message}")
                        }
                    } else {
                        captureError = "อุปกรณ์นี้ไม่รองรับการจับเสียงจากแอปอื่น"
                    }
                } else {
                    captureIntent++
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
            }
            LaunchedEffect(captureStartTick) { if (captureStartTick > 0) doStartCapture() }

            LaunchedEffect(Unit) {
                while (true) {
                    kotlinx.coroutines.delay(1000)
                    idleDim = AuraLook.idleOn && themeId == AuraThemeId.OLED && System.currentTimeMillis() - lastTouch > AuraLook.idleSec * 1000L
                }
            }
            val dimA by androidx.compose.animation.core.animateFloatAsState(if (idleDim) 0.72f else 0f, androidx.compose.animation.core.tween(900), label = "idleDim")
            Box(
                Modifier.fillMaxSize().background(tokens.chassis)
                    .drawWithContent { drawContent(); if (dimA > 0.002f) drawRect(Color.Black.copy(alpha = dimA)) }
                    .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); lastTouch = System.currentTimeMillis(); if (idleDim) idleDim = false }
                    }
                }
            ) {
                AuraBackgroundImage(tokens)
                val reactK = if (AuraLook.reactive) AuraLook.pulse / 60f else 0f
                val auroraCols = when (auroraPal) {
                    AuroraPalette.ACCENT -> listOf(tokens.accent, tokens.accent.hueShift(35f), tokens.accent.hueShift(-30f, 0.6f))
                    AuroraPalette.COVER -> if (coverArt != null && coverPal[0] != Color.Unspecified) coverPal else null
                    else -> null
                }
                AuroraGpuBackdrop(auroraPal, auroraBright, telemetry.bassE * reactK, telemetry.midE * reactK, telemetry.highE * reactK, auroraCols)
                DotMatrixGridBackdrop(tokens, enabled = dotGridOn)

                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                      Column {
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
                            bypass = dsp.bypass || abHolding || directOn,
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
                        // Streaming with no network: say so (the player is retrying by itself and resumes the moment the network returns).
                        val netOnline = com.hanacx.aura.audio.NetWatch.online
                        AnimatedVisibility(visible = !netOnline && activeRadio != null) {
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(10.dp)).background(Color(0xFFF59E0B).copy(alpha = 0.18f))
                                    .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("ออฟไลน์ — สถานีวิทยุรอสัญญาณเน็ต จะเล่นต่อเองเมื่อกลับมา", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                      }
                    },
                    bottomBar = {
                        Column(Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnimatedVisibility(
                                visible = (activeIdx >= 0 || activeRadio != null || captureActive) && !showNowPlaying,
                                enter = slideInVertically { it / 2 } + fadeIn(),
                                exit = slideOutVertically { it / 2 } + fadeOut()
                            ) {
                                val miniTitle = when {
                                    captureActive && captureMode == ExternalCaptureMode.APP_AUDIO -> "Live App Capture → HANAC-X DSP"
                                    captureActive -> "External Mic / Line-In → HANAC-X DSP"
                                    activeRadio != null -> activeRadio?.name ?: ""
                                    else -> tracks.getOrNull(activeIdx)?.title ?: "HANAC-X DSP"
                                }
                                val miniSub = when {
                                    captureActive && captureMode == ExternalCaptureMode.APP_AUDIO -> "MediaProjection ${routeInfo.sampleRateHz / 1000}kHz • Self-Exclude ON"
                                    captureActive -> "Low-Latency Mic ${routeInfo.sampleRateHz / 1000}kHz • 64-bit DSP"
                                    activeRadio != null -> "LIVE RADIO • ${activeRadio?.codec ?: ""} ${activeRadio?.bitrate ?: 0}k"
                                    else -> "${tracks.getOrNull(activeIdx)?.format ?: "PCM"} • ${routeInfo.routeKind} ${routeInfo.sampleRateHz / 1000}kHz"
                                }
                                val miniLive = captureActive || activeRadio != null || activeIdx < 0
                                val miniRadioLogo = rememberRadioLogo(activeRadio?.icon, activeRadio?.url ?: "")
                                WebMiniPlayer(
                                    title = miniTitle,
                                    subtitle = if (!miniLive) listOfNotNull(tracks.getOrNull(activeIdx)?.artist?.takeIf { it.isNotBlank() }, tracks.getOrNull(activeIdx)?.format).joinToString(" • ").ifEmpty { miniSub } else miniSub,
                                    art = if (activeRadio != null) miniRadioLogo else if (!miniLive) (TrackArt.get(tracks.getOrNull(activeIdx)?.uri) ?: AuraImages.get(AuraImageKind.COVER)) else null,
                                    showSkip = !miniLive || (activeRadio != null && RadioQueue.list.size > 1),
                                    isPlaying = isPlaying,
                                    live = miniLive,
                                    playToken = playToken,
                                    durationMs = streamer.durationMs,
                                    bassEnergy = telemetry.bassE,
                                    tokens = tokens,
                                    alpha = panelAlpha,
                                    onExpand = { showNowPlaying = true },
                                    onPlayPause = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying },
                                    onPrev = {
                                        if (activeRadio != null) stepRadio(-1)
                                        else if (PlayClock.nowMs() > 3000L || activeIdx <= 0) { streamer.seekTo(0); PlayClock.seekTo(0) }
                                        else playTrackAt(activeIdx - 1)
                                    },
                                    onNext = { if (activeRadio != null) stepRadio(1) else { val n = nextIndex(activeIdx, true); if (n in tracks.indices) playTrackAt(n) } },
                                    onSeek = { ms -> streamer.seekTo(ms); PlayClock.seekTo(ms) }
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
                                    onTogglePlay = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying },
                                    artist = if (activeRadio == null) tracks.getOrNull(activeIdx)?.artist ?: "" else null,
                                    art = if (activeRadio == null && activeIdx >= 0) (TrackArt.get(tracks.getOrNull(activeIdx)?.uri) ?: AuraImages.get(AuraImageKind.COVER)) else null,
                                    playToken = playToken,
                                    durationMs = streamer.durationMs,
                                    trackCount = tracks.size,
                                    onSeek = { ms -> streamer.seekTo(ms); PlayClock.seekTo(ms) },
                                    onPrev = {
                                        if (PlayClock.nowMs() > 3000L || activeIdx <= 0) { streamer.seekTo(0); PlayClock.seekTo(0) }
                                        else playTrackAt(activeIdx - 1)
                                    },
                                    onNext = { val n = nextIndex(activeIdx, true); if (n in tracks.indices) playTrackAt(n) }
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
                                                onPick = { pickFilesLauncher.launch(arrayOf("audio/*", "application/octet-stream", "audio/x-dsf", "audio/dsf", "audio/x-dff", "application/x-dsf")) },
                                                onPlay = { idx -> playTrackAt(idx) }
                                            )
                                            ExploreSubTab.RADIO -> RadioScreen(activeRadio?.url, tokens, panelAlpha) { st -> playRadio(st) }
                                            ExploreSubTab.CAPTURE -> CaptureScreen(
                                                active = captureActive,
                                                mode = captureMode,
                                                inputLevelDb = captureLevelDb,
                                                telemetry = telemetry,
                                                routeInfo = routeInfo,
                                                trimDb = dsp.manualTrimDb,
                                                sampleRate = hwSr,
                                                errorMsg = captureError,
                                                bypass = dsp.bypass,
                                                onBypass = { dsp = dsp.copy(bypass = it) },
                                                onOpenLab = { currentTab = AuraTab.DSP },
                                                tokens = tokens,
                                                alpha = panelAlpha,
                                                onSelectMode = { captureMode = it },
                                                onTrimChange = { dsp = dsp.copy(manualTrimDb = it) },
                                                latencyMode = dsp.captureLatencyMode,
                                                onLatencyMode = { dsp = dsp.copy(captureLatencyMode = it) },
                                                onStart = { doStartCapture() },
                                                onStop = {
                                                    DiagLog.log("CAPTURE", "stopped by user: ${appCapture.captureStats()}")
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
                                    onFontScale = { },
                                    testSignal = if (isPlaying && activeIdx < 0 && activeRadio == null) testSignal else 0,
                                    onTestSignal = { k ->
                                        testSignal = k
                                        if (k == 0) { streamer.stop(); isPlaying = false }
                                        else { captureIntent++; appCapture.stop(); captureActive = false; activeRadio = null; activeIdx = -1; streamer.playTestSignal(k, hwSr); isPlaying = true }
                                    },
                                    onOpenAutoEq = { showAutoEqDialog = true },
                                    onClearImages = { AuraImageKind.entries.forEach { AuraImages.clear(ctx, it) } },
                                    onSystemEffect = { on ->
                                        if (on) {
                                            SystemEffectHost.start(ctx)
                                            SystemEffectHost.update(effectiveDsp)
                                            startFgService("System Effect Mode", "EQ ระดับระบบสำหรับแอปอื่น")
                                        } else {
                                            SystemEffectHost.stop()
                                            if (!isPlaying) ctx.startService(Intent(ctx, AuraForegroundService::class.java).setAction(AuraForegroundService.ACTION_STOP))
                                        }
                                    },
                                    diag = DiagInput(
                                        routeInfo = routeInfo, telemetry = telemetry, dsp = dsp, isPlaying = isPlaying,
                                        source = when {
                                            captureActive -> "capture"
                                            activeRadio != null -> "radio:${activeRadio?.name}"
                                            activeIdx >= 0 -> "library:${tracks.getOrNull(activeIdx)?.title} (${tracks.getOrNull(activeIdx)?.format})"
                                            testSignal != 0 -> "test-signal"
                                            else -> "none"
                                        },
                                        captureActive = captureActive, captureMode = captureMode.name,
                                        captureLevelDb = captureLevelDb, testSignal = testSignal
                                    )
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
                    NowPlayingScreen(
                        title = if (captureActive) {
                            if (captureMode == ExternalCaptureMode.APP_AUDIO) "Live App Capture" else "Mic / Line-In Live"
                        } else activeRadio?.name ?: tracks.getOrNull(activeIdx)?.title ?: "HANAC-X DSP",
                        subtitle = if (captureActive) "${routeInfo.sampleRateHz / 1000}kHz • Self-Exclusion ON"
                        else activeRadio?.let { "${it.codec} ${it.bitrate}kbps" }
                            ?: "${tracks.getOrNull(activeIdx)?.format ?: "READY"} • ${routeInfo.routeKind} ${"%.1f".format(routeInfo.latencyMs)}ms",
                        track = tracks.getOrNull(activeIdx).takeIf { activeRadio == null && !captureActive },
                        isRadio = activeRadio != null || captureActive || activeIdx < 0,
                        radioIcon = activeRadio?.icon,
                        radioStreamUrl = activeRadio?.url ?: "",
                        isPlaying = isPlaying,
                        playToken = playToken,
                        durationMs = streamer.durationMs,
                        shuffleOn = shuffleOn,
                        sleepMin = sleepMin,
                        abHolding = abHolding,
                        telemetry = telemetry,
                        tokens = tokens,
                        onClose = { showNowPlaying = false },
                        onPlayPause = { isPlaying = !isPlaying; streamer.isPaused = !isPlaying },
                        onPrev = {
                            if (PlayClock.nowMs() > 3000L || activeIdx <= 0) { streamer.seekTo(0); PlayClock.seekTo(0) }
                            else playTrackAt(activeIdx - 1)
                        },
                        onNext = { val n = nextIndex(activeIdx, true); if (n in tracks.indices) playTrackAt(n) },
                        onShuffle = { shuffleOn = !shuffleOn },
                        onSeek = { ms -> streamer.seekTo(ms); PlayClock.seekTo(ms) },
                        onSleep = { sleepMin = when (sleepMin) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 } },
                        onOpenLab = { showNowPlaying = false; currentTab = AuraTab.DSP },
                        onOpenVisuals = { showNowPlaying = false; currentTab = AuraTab.SETTINGS; settingsSub = SettingsSubPage.VISUALS },
                        onAddSongs = { pickFilesLauncher.launch(arrayOf("audio/*", "application/octet-stream", "audio/x-dsf", "audio/dsf", "audio/x-dff", "application/x-dsf")) },
                        onScanFolder = { folderLauncher.launch(null) },
                        onLyricsFile = { u ->
                            LibraryStore.persist(ctx, u)
                            val cur = tracks.getOrNull(activeIdx)
                            if (cur != null) tracks = tracks.map { if (it.uri == cur.uri) it.copy(lrc = u) else it }
                        },
                        onCover = { u -> AuraImages.set(ctx, AuraImageKind.COVER, u) },
                        route = routeInfo,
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

private data class SupportedApp(val name: String, val pkg: String)
private val CAPTURE_APPS = listOf(
    SupportedApp("Spotify", "com.spotify.music"), SupportedApp("YouTube Music", "com.google.android.apps.youtube.music"),
    SupportedApp("YouTube", "com.google.android.youtube"), SupportedApp("Apple Music", "com.apple.android.music"),
    SupportedApp("Amazon Music", "com.amazon.mp3"), SupportedApp("Deezer", "deezer.android.app"),
    SupportedApp("SoundCloud", "com.soundcloud.android"), SupportedApp("TIDAL", "com.aspiro.tidal"),
    SupportedApp("JOOX", "com.tencent.ibg.joox"), SupportedApp("Brave", "com.brave.browser"),
    SupportedApp("Chrome", "com.android.chrome"), SupportedApp("Netflix", "com.netflix.mediaclient"),
    SupportedApp("VLC", "org.videolan.vlc"), SupportedApp("Poweramp", "com.maxmpz.audioplayer")
)
private data class ShieldRow(val title: String, val sub: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

/** Capture page laid out like the web build (hero ring + consent, live card, supported apps, protection list). */
@OptIn(ExperimentalLayoutApi::class)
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
    bypass: Boolean,
    tokens: AuraThemeTokens,
    alpha: Float,
    onSelectMode: (ExternalCaptureMode) -> Unit,
    onTrimChange: (Float) -> Unit,
    latencyMode: Int,
    onLatencyMode: (Int) -> Unit,
    onBypass: (Boolean) -> Unit,
    onOpenLab: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    var consent by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var showBlocked by remember { mutableStateOf(false) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (active) {
            startedAt = System.currentTimeMillis()
            while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(500) }
        }
    }
    val level = ((inputLevelDb + 60f) / 60f).coerceIn(0f, 1f)
    val phase by androidx.compose.animation.core.rememberInfiniteTransition(label = "ring").animateFloat(
        0f, (Math.PI * 2).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)), label = "ringPhase"
    )
    val title = when {
        active -> "กำลังปรับเสียงสด"
        !consent -> "ยอมรับเงื่อนไขก่อนเริ่ม"
        else -> "พร้อมจับเสียง"
    }
    val sub = when {
        active -> "เสียงจากแอปอื่นกำลังผ่าน DSP ของ AURA"
        errorMsg != null -> errorMsg
        else -> "เปิดเพลงในแอปอื่นไว้ แล้วกดปุ่มกลางวงแหวน"
    }
    val warn = Color(0xFFF59E0B)

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text("จับเสียงแอปอื่น", color = tokens.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("เล่นเพลงจากแอปอื่น แล้วปรับเสียงในนี้แบบสด", color = tokens.textSecondary, fontSize = 11.sp)
            }
        }
        if (note != null) {
            item {
                val shape = RoundedCornerShape(14.dp)
                Row(Modifier.fillMaxWidth().clip(shape).background(tokens.surface.copy(alpha = alpha)).border(1.dp, warn.copy(alpha = 0.55f), shape).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, null, tint = warn, modifier = Modifier.size(18.dp))
                    Text(note!!, color = tokens.textPrimary, fontSize = 12.sp)
                }
            }
        }
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = active, paddingValues = PaddingValues(16.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth(0.74f).widthIn(max = 280.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            val k = size.minDimension / 240f
                            val c = center
                            drawCircle(tokens.hairline, 68f * k, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * k))
                            for (i in 0 until 64) {
                                val ang = i / 64f * (Math.PI * 2).toFloat() - (Math.PI / 2).toFloat()
                                val dir = Offset(kotlin.math.cos(ang), kotlin.math.sin(ang))
                                val len = (3f + 5f * kotlin.math.abs(kotlin.math.sin(i * 0.42f))) * k
                                val wave = if (active) (0.55f + 0.45f * kotlin.math.sin(i * 0.42f + phase)) * level else 0f
                                val ext = len + wave * 14f * k
                                val a = if (active) (0.35f + 0.65f * (wave * 1.4f).coerceIn(0f, 1f)) else 0.28f
                                drawLine(tokens.accent.copy(alpha = a), c + dir * (80f * k), c + dir * (80f * k + ext), 2.6f * k, androidx.compose.ui.graphics.StrokeCap.Round)
                            }
                        }
                        Box(
                            Modifier.fillMaxSize(0.36f).clip(CircleShape)
                                .background(tokens.accent.copy(alpha = if (!active && !consent) 0.42f else 1f))
                                .clickable {
                                    if (active) { note = null; onStop() }
                                    else if (!consent) note = "ติ๊กยอมรับเงื่อนไขก่อน จึงจะขออนุญาตจับเสียงได้"
                                    else { note = null; onStart() }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(if (active) Icons.Rounded.Stop else Icons.Rounded.PowerSettingsNew, if (active) "หยุดจับเสียง" else "ขออนุญาตและเริ่มจับเสียง",
                                tint = tokens.accentFg, modifier = Modifier.size(34.dp))
                        }
                    }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ความหน่วงตอนจับเสียง (ต่ำ = เอคโค่กับแอปต้นทางน้อยลง แต่เสี่ยงสะดุด)", color = tokens.textMuted, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1 to "ต่ำ 16–48 ms", 0 to "สมดุล 24–90", 2 to "เสถียร 40–140").forEach { (m, label) ->
                            val on = latencyMode == m
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) tokens.accent.copy(0.18f) else tokens.elevated)
                                    .border(1.dp, if (on) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                    .clickable { onLatencyMode(m) }.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(label, color = if (on) tokens.accent else tokens.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(sub, color = if (errorMsg != null && !active) Color(0xFFE5484D) else tokens.textSecondary, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                if (!active) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExternalCaptureMode.entries.forEach { m ->
                            val sel = m == mode
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (sel) tokens.accent else tokens.elevated)
                                    .border(1.dp, if (sel) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                    .clickable { onSelectMode(m) }.padding(vertical = 9.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(m.label, color = if (sel) tokens.accentFg else tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                        }
                    }
                    val cShape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier.fillMaxWidth().clip(cShape)
                            .background(if (consent) tokens.accent.copy(alpha = 0.08f) else Color.Transparent)
                            .border(1.dp, if (consent) tokens.accent.copy(alpha = 0.55f) else tokens.hairline, cShape)
                            .clickable { consent = !consent; note = null }.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (consent) tokens.accent else Color.Transparent)
                                .border(1.5.dp, if (consent) tokens.accent else tokens.textMuted, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) { if (consent) Icon(Icons.Rounded.Check, null, tint = tokens.accentFg, modifier = Modifier.size(16.dp)) }
                        Text("ฉันยินยอมให้ AURA OS รับเสียงที่กำลังเล่นจากแอปอื่น เพื่อนำมาปรับแต่งในเครื่องนี้เท่านั้น", color = tokens.textPrimary, fontSize = 12.sp)
                    }
                }
                Text(
                    "ไม่อ่านหน้าจอหรือข้อความ · ไม่บันทึก · ไม่อัปโหลด\nAndroid จะขอสิทธิ์จับเสียงจากระบบก่อนเริ่มทุกครั้ง",
                    color = tokens.textMuted, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth()
                )
            }
        }
        if (active) {
            item {
                AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = false, paddingValues = PaddingValues(16.dp)) {
                    val sec = ((now - startedAt) / 1000).coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth()) {
                        listOf(
                            "%d:%02d".format(sec / 60, sec % 60) to "เวลา",
                            (if (inputLevelDb <= -90f) "-∞" else "%.1f".format(inputLevelDb)) to "ระดับ dB",
                            "%.1f".format(sampleRate / 1000f) to "kHz"
                        ).forEach { (v, l) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(v, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(l, color = tokens.textSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                    LiveSignalMeterBar(levelDb = inputLevelDb, tokens = tokens, label = "CAPTURE INPUT LEVEL")
                    val segShape = RoundedCornerShape(14.dp)
                    Row(Modifier.fillMaxWidth().clip(segShape).background(tokens.hairline).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(false to "เสียงที่แต่งแล้ว", true to "เสียงต้นฉบับ").forEach { (v, l) ->
                            val on = bypass == v
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) tokens.surface else Color.Transparent)
                                    .clickable { onBypass(v) }.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(l, color = if (on) tokens.textPrimary else tokens.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tokens.elevated).clickable { onOpenLab() }.padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Tune, null, tint = tokens.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("ปรับ EQ ใน Sound Lab", color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Pipeline: ${sampleRate / 1000} kHz → ${routeInfo.routeKind} (${"%.1f".format(routeInfo.latencyMs)} ms)", color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                }
            }
            item { DualNeedleVuMeter(telemetry.lDb, telemetry.rDb, telemetry.corr, tokens) }
        }
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = false, paddingValues = PaddingValues(16.dp)) {
                Text("แอปที่จับเสียงได้", color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("ตัวอย่างที่รองรับ — แอปเสียงและวิดีโอทั่วไป", color = tokens.textSecondary, fontSize = 11.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CAPTURE_APPS.forEach { a ->
                        var h = 0
                        for (ch in a.pkg) h = (h * 31 + ch.code) % 360
                        Row(
                            Modifier.clip(CircleShape).border(1.dp, tokens.hairline, CircleShape).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.hsv(h.toFloat(), 0.42f, 0.45f)), contentAlignment = Alignment.Center) {
                                Text(a.name.take(1).uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(a.name, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        item {
            AuraGlassCard(tokens = tokens, alpha = alpha, activeGlow = false, paddingValues = PaddingValues(16.dp)) {
                Row(Modifier.fillMaxWidth().clickable { showBlocked = !showBlocked }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tokens.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = tokens.accent, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("ปกป้องให้อัตโนมัติ", color = tokens.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("แอปการเงินและข้อมูลส่วนตัวจะไม่ถูกจับเสียง", color = tokens.textSecondary, fontSize = 11.sp)
                    }
                    Icon(if (showBlocked) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = tokens.textMuted)
                }
                if (showBlocked) {
                    listOf(
                        ShieldRow("การเงิน", "แอปธนาคาร วอลเล็ต คริปโต หุ้น", Icons.Rounded.AccountBalance),
                        ShieldRow("ข้อมูลยืนยันตัวตน", "รหัสผ่าน OTP ยืนยันตัวตน ราชการ", Icons.Rounded.Key),
                        ShieldRow("การสื่อสารส่วนตัว", "โทร แชต ประชุมออนไลน์", Icons.Rounded.ChatBubble),
                        ShieldRow("ความปลอดภัยของเครื่อง", "ควบคุมระยะไกล VPN แอปเสี่ยง", Icons.Rounded.GppMaybe)
                    ).forEach { r ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFFEF4444).copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                                Icon(r.icon, null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                            }
                            Column {
                                Text(r.title, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(r.sub, color = tokens.textSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("แอปติดตั้งนอกสโตร์", "แชร์ทั้งหน้าจอ").forEach {
                            Text(it, color = tokens.textSecondary, fontSize = 10.sp,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(tokens.elevated).padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }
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
    onFontScale: (UiFontScale) -> Unit,
    testSignal: Int = 0,
    onTestSignal: (Int) -> Unit = {},
    onOpenAutoEq: () -> Unit = {},
    onClearImages: () -> Unit = {},
    onSystemEffect: (Boolean) -> Unit = {},
    diag: DiagInput? = null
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
                    SettingsSubPage.DIAG -> Icons.Rounded.BugReport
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
                SettingsSubPage.AUDIO -> {
                item {
                    HiResDirectCard(tokens, panelAlpha)
                }
                item {
                    SystemEffectCard(tokens, panelAlpha, onSystemEffect)
                }
                item {
                    ProCard("Test Signal Generators", "แหล่งกำเนิดเสียงสำหรับวัดและทดสอบระบบ ผ่าน DSP และ Limiter เส้นทางเดียวกับเพลง", tokens, panelAlpha) {
                        val gens = listOf(
                            Triple(1, "Pink Noise", "สเปกตรัมเรียบแบบ 1/f ≈ −18 dBFS RMS"),
                            Triple(2, "Sine Sweep", "ไล่ความถี่ 20 Hz → 20 kHz (log) วนซ้ำ"),
                            Triple(3, "1 kHz Tone", "ไซน์ −20 dBFS สำหรับเช็กระดับ/ซ้าย-ขวา")
                        )
                        gens.forEach { (id, name, desc) ->
                            val on = testSignal == id
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (on) tokens.accent.copy(alpha = 0.16f) else tokens.elevated)
                                    .border(1.dp, if (on) tokens.accent else tokens.hairline, RoundedCornerShape(10.dp))
                                    .clickable { onTestSignal(if (on) 0 else id) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(name, color = tokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(desc, color = tokens.textSecondary, fontSize = 11.sp)
                                }
                                Text(if (on) "PLAYING" else "START", color = if (on) tokens.accent else tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (testSignal != 0) {
                            Text("ลดระดับเสียงก่อนเล่นนาน ๆ — สัญญาณทดสอบดังต่อเนื่อง", color = tokens.textMuted, fontSize = 10.sp)
                        }
                    }
                }
                item {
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
                }

                SettingsSubPage.VISUALS -> item {
                    ThemeSettings(themeId, customAccent, auroraPal, auroraBright, dotGridOn, panelAlpha, uiFontScale, tokens,
                        onTheme, onCustomAccent, onAuroraPal, onAuroraBright, onToggleDotGrid, onPanelAlpha, onFontScale)
                }

                SettingsSubPage.MATRIX -> {
                    item {
                        ProCard("Connection Matrix", "สถานะจริงของแต่ละฟังก์ชันใน Kotlin ↔ C++26 ↔ Rust DSP", tokens, panelAlpha) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                MatrixStatus.entries.forEach { st ->
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MatrixBadge(st, tokens)
                                        Text(st.desc, color = tokens.textSecondary, fontSize = 10.sp, lineHeight = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                    items(MATRIX_ITEMS) { m ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tokens.surface.copy(alpha = panelAlpha))
                                .border(1.dp, tokens.hairline, RoundedCornerShape(12.dp)).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.group.uppercase(), color = tokens.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                                Text(m.name, color = tokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(m.hook, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                            }
                            MatrixBadge(m.status, tokens)
                        }
                    }
                }

                SettingsSubPage.DIAG -> {
                    item { if (diag != null) DiagnosticsPage(diag, tokens, panelAlpha) }
                }
                SettingsSubPage.ABOUT -> {
                    item {
                        ProCard("AURA OS // HANAC-X", "สถาปัตยกรรม 3 ภาษา: Kotlin Jetpack Compose + C++26 Oboe + Rust 64-bit DSP", tokens, panelAlpha) {
                            listOf(
                                "System Core" to "AURA OS // HANAC-X",
                                "Input Pipeline" to "PCM → Float32 Stereo → Ring → Rust DSP",
                                "Advanced Chain" to "Mud Cut + PEQ 32 + Dynamic EQ + De-esser",
                                "Room Reverb Model" to "8-ch Hadamard FDN + IR convolver",
                                "Parallel Observer" to "8-Metric Telemetry (Non-PCM)"
                            ).forEach { (k, v) ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(k, color = tokens.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                                    Text(v, color = tokens.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
                                }
                            }
                            Button(
                                onClick = onOpenAutoEq,
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentFg),
                                shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                            ) { Text("AutoEQ / JSON Config", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            var confirmClear by remember { mutableStateOf(false) }
                            Button(
                                onClick = { if (confirmClear) { onClearImages(); confirmClear = false } else confirmClear = true },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.elevated, contentColor = Color(0xFFF87171)),
                                shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                            ) { Text(if (confirmClear) "แตะอีกครั้งเพื่อยืนยันการล้างรูป" else "ล้างรูปภาพที่อัปโหลดทั้งหมด", fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                        }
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


enum class MatrixStatus(val label: String, val desc: String) {
    CONNECTED("เชื่อมต่อแล้ว", "ควบคุมและประมวลผลใน Rust DSP จริง"),
    WIRED("มีโครงสร้าง", "มีโมดูลใน DSP แล้ว ควรตรวจการตอบสนองบนเครื่องจริง"),
    UNVERIFIED("ต้องยืนยัน", "ยังไม่มีผลทดสอบบนฮาร์ดแวร์จริง"),
    CONCEPT("แนวคิด", "ยังเป็นแนวคิดหรือ UI อย่างเดียว ยังไม่มี DSP รองรับ")
}
data class MatrixItem(val group: String, val name: String, val status: MatrixStatus, val hook: String)

/** Same 17 rows as the web build, with the hooks and statuses of the real Android engine. */
val MATRIX_ITEMS = listOf(
    MatrixItem("Tone & EQ", "Bass Gain & Bass Frequency (40–250 Hz)", MatrixStatus.CONNECTED, "Rust biquad low-shelf (64-bit TDF-II)"),
    MatrixItem("Tone & EQ", "Mid (1 kHz) & Treble (10 kHz)", MatrixStatus.CONNECTED, "Rust biquad peaking + high-shelf"),
    MatrixItem("Tone & EQ", "Mud Cut (280 Hz, 0–6 dB)", MatrixStatus.CONNECTED, "Rust biquad peaking cut"),
    MatrixItem("Tone & EQ", "True PEQ up to 32 points / 1/3-octave 31 band", MatrixStatus.CONNECTED, "Rust 32 × biquad with glide + AutoEQ"),
    MatrixItem("Vocal & Clarity", "Vocal Clarity (2.8 kHz Presence)", MatrixStatus.CONNECTED, "Rust biquad peaking"),
    MatrixItem("Vocal & Clarity", "De-esser & De-esser Depth (0–8 dB)", MatrixStatus.CONNECTED, "Rust 6.5 kHz dynamic attenuation"),
    MatrixItem("Vocal & Clarity", "Sibilance Guard & Transient Preservation", MatrixStatus.WIRED, "De-esser 6.5 kHz stronger/earlier + Glue attack/clip scaling"),
    MatrixItem("Bass & Dynamics", "Bass Enhancement & Monitor Gain", MatrixStatus.CONNECTED, "Rust harmonic sub generator + output gain"),
    MatrixItem("Bass & Dynamics", "Loudness Match (Auto-Gain Compensation)", MatrixStatus.CONNECTED, "Rust inverse-EQ energy compensation"),
    MatrixItem("Bass & Dynamics", "Lookahead True-Peak Limiter & Fault Auto-Bypass", MatrixStatus.CONNECTED, "Rust 4× TP limiter + FTZ guard + rearm"),
    MatrixItem("Spatial & Room", "Stereo Width (0–200% Mid/Side)", MatrixStatus.CONNECTED, "Rust M/S matrix"),
    MatrixItem("Spatial & Room", "Room Mix, Early/Late Reflections, Size & Damping", MatrixStatus.CONNECTED, "Rust 8-ch Hadamard FDN"),
    MatrixItem("Spatial & Room", "Impulse-Response Convolver (WAV)", MatrixStatus.WIRED, "Rust partitioned FFT convolver, 4 s cap"),
    MatrixItem("Spatial & Room", "Stage & Depth Positioning", MatrixStatus.UNVERIFIED, "Haas cross-delay + pre-delay offset"),
    MatrixItem("Spatial & Room", "Spatial Height Elevation", MatrixStatus.UNVERIFIED, "Spectral height cue (no HRTF)"),
    MatrixItem("Neural Observer", "8-Metric Parallel Telemetry & Best Sound Master", MatrixStatus.CONNECTED, "Live spectrum / telemetry sidechain (non-PCM)"),
    MatrixItem("Neural Observer", "Neural Insight Hints (permission gated)", MatrixStatus.WIRED, "Advisory engine from the real 64-band RTA"),
    MatrixItem("Radio Module", "Global Radio Browser API & Direct Stream DSP", MatrixStatus.CONNECTED, "Radio tab + MediaCodec → Rust DSP")
)

@Composable
fun MatrixBadge(st: MatrixStatus, tokens: AuraThemeTokens) {
    val c = when (st) { MatrixStatus.CONNECTED -> Color(0xFF34D399); MatrixStatus.WIRED -> tokens.accent; MatrixStatus.UNVERIFIED -> Color(0xFFFBBF24); MatrixStatus.CONCEPT -> tokens.textMuted }
    Box(Modifier.clip(RoundedCornerShape(7.dp)).background(c.copy(alpha = 0.16f)).border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(st.label, color = c, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}
