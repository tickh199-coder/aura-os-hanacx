# AURA OS // HANAC-X (com.hanacx.aura) — development rules

Android app: Kotlin/Compose UI + C++26 (Oboe) engine + Rust 64-bit DSP static lib (`rust/hanacx_dsp`). The owner writes in Thai; reply in Thai, concisely.
The owner has given standing permission to choose upgrades (UI or audio quality/stability), audit, and fix on my own judgement. Say what was chosen and why.

## Workflow
- Work only on branch `claude/phase1-audio-fixes`. Never push to `main`.
- No Kotlin/NDK on the dev box: Kotlin, C++ and CMake are verified only by GitHub Actions
  (`gh run list -R tickh199-coder/aura-os-hanacx --branch claude/phase1-audio-fixes -L 1 --json status,conclusion`; failures: `gh run view <id> --log-failed | grep "e: "`).
- Rust is testable locally: `cd rust/hanacx_dsp && cargo test --release` (20 tests; keep them green). g++ works for standalone C++ harnesses (see `app/src/main/cpp/tests`).
- Commit trailers: `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>` and `Claude-Session: <session url>`.
- Nothing has been verified on a real device by the author: say so when reporting, and prefer changes that add diagnostics for the next report.

## Hard constraints (each one bit us before)
- DSP parameter vector: `DspConfig.toNativeVector()` (AuraState.kt) must stay in lock-step with the `kVec` parser in `audio_engine.cpp` and the `#[repr(C)] HanacxDspParams` in Rust; `sizeof` is asserted in `hanacx_ffi.hpp` and a Rust test. Currently 312 floats / 1244 bytes (last additions after captureLatencyMode: roomLowCutHz, subFocus x2, plugin rack: ensemble x5, tape x4, mid-side x2, ensemble timbre, tape warmth, M/S enhance, rack master/level-match, vocal exciter, dynamic loudness). Telemetry is 192 floats (index map in AuraState.kt `EngineTelemetry`; 123 resonance cut, 124-126 kick-sidechain GR per band, 127 kick hit).
- `auto_preamp_on` is 0 off / 1 safe / 2 balanced.
- Package `com.hanacx.aura.ui` shadows `Text`, `Switch`, `Slider` with local versions: never import material3's there. `SwitchRow` in ThemeAndRadio.kt is private.
- Inside `graphicsLayer {}` use `this.alpha` when a parameter named `alpha` exists. `android.util.LruCache` uses `put/get`. In `NativeAudioBridge.kt` a `private set` must stay directly under its property.
- No `-ffast-math` (NaN/inf guards must survive). No network for pip/npm in the sandbox.

## Audio facts worth remembering
- Engine: Oboe/AAudio, float; integer output formats (16/24/32) are used only by Hi-Res Direct. Resampler is windowed-sinc (measured ~-142 dBc alias at 20 kHz; longer kernel gains ~2 dB for +35% CPU, left alone).
- Hi-Res Direct (`audio/HiResDirect.kt`): forces DSP bypass, opens the stream at the file rate, asks Android 14+ for a bit-perfect mixer on a USB DAC. Not available while capturing other apps (capture is fixed at 48 kHz).
- In-app decoders (`cpp/native_decoder.hpp`): FLAC/WAV via dr_libs, DSF/DSDIFF to 176.4/192 kHz via per-byte-table FIR; AIFF/AIFC (`decoder_aiff.hpp`), ALAC in M4A (`decoder_alac.hpp`, vendored Apple ALAC + own MP4 table reader, stereo only), WavPack (`decoder_wavpack.hpp`, vendored libwavpack); all are sniffed by magic bytes in `openSource`. Anything else (or any failure, e.g. AAC in .m4a) falls back to MediaCodec. APE is not supported. Auto mode (`HiResDirect.autoMode`, default on): Direct follows the USB DAC; manual switch turns it off. Signal-path badge: `HiResDirect.badge/badgeReason` (BIT-PERFECT/DIRECT/CONVERTED/BLUETOOTH/DSP).
- Capture over Bluetooth always echoes (source app + processed copy); recommend System Effect Mode or wired/DAC.
- Radio: reconnect with back-off, `NetWatch`; a station that never played gives up after 4 tries.
- The diagnostic report (Diagnostics.kt) is the main feedback channel: add a line there for anything new that could fail on device.

## USB Audio Direct (own driver, experimental)
- `cpp/usb_audio.hpp`: UAC1/UAC2 descriptor parser + usbfs isochronous output stream (feedback-endpoint clock sync). Host test: `g++ -std=c++20 app/src/main/cpp/tests/usb_desc_test.cpp` (parser + bit-exact packing). The streaming loop itself has NEVER run on a device.
- Kotlin `audio/UsbDirect.kt` (permission, claims audio interfaces with force, runs `usbRun()` on an URGENT_AUDIO thread); `HiResDirect.applyRate` tries it first and falls back to the Android/Oboe path.
- Engine: `startUsb` replaces the Oboe stream; `renderChunk` is called from the USB thread. `sharing_mode_` 2 = direct USB. Oboe stream must be stopped before claiming the DAC (its disconnect handler would reopen).
- Next steps once a report shows the DAC's alternates: native DSD (UAC2 RAW_DATA alt, 32 DSD bits per slot, slot rate = DSD rate/32, so DSD128 = 176.4 kHz) or DoP64; hardware volume via feature unit.

## Backlog (pick by value; owner has not prioritised)
Done: offline banner (radio only); live-stream stall guard (15 s without progress -> drop and reconnect; the stuck MediaExtractor read is abandoned, not interrupted).
1. Offline banner for capture/library-over-network use cases; an on-screen "reconnecting #n" indicator.
2. PEQ page parity with the web prototype: preset pill bar under the graph, 5 tabs, lure/warp buttons; per-skin tuning.
3. APE decoder on demand, DST-compressed DFF, native DSD/DoP (needs DAC diagnostics).
4. Confirm on device: capture latency "low" mode, resonance suppressor, dither, Hi-Res Direct on the owner's USB DAC, Auto-Preamp "balanced", UI zoom default 60%.
