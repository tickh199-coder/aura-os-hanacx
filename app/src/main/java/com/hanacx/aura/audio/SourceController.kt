package com.hanacx.aura.audio

import android.media.projection.MediaProjection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class SourceKind { NONE, TRACK, RADIO, APP_CAPTURE, MIC_CAPTURE, TEST_SIGNAL }

/**
 * The single owner of "what is feeding the audio engine right now".
 *
 * Library tracks, radio, test signals, app capture and mic capture all push into the same deck, so two of them must never be
 * active together. Every change of source goes through one of the `enter*` / `commit*` / `stop*` functions here; each one
 * stops whatever was running, bumps [epoch] (so late callbacks from the old source can recognise they are stale) and records
 * the new [kind]. UI code reads [kind] / [captureActive] and never starts or stops the engine sources itself.
 */
class SourceController(
    private val streamer: AuraTrackStreamer,
    private val capture: AuraAppCaptureSession
) {
    var kind by mutableStateOf(SourceKind.NONE)
        private set

    /** Bumped on every source change. A token taken earlier is valid only while it still equals [epoch]. */
    var epoch = 0
        private set

    val captureActive: Boolean get() = kind == SourceKind.APP_CAPTURE || kind == SourceKind.MIC_CAPTURE

    fun isCurrent(token: Int) = token == epoch

    private fun switchTo(k: SourceKind): Int {
        capture.stop()          // no-op when nothing is being captured; releases projection / AudioRecord otherwise
        kind = k
        return ++epoch
    }

    /** A library track is about to start (the caller then calls streamer.playUri, which replaces the old decoder). */
    fun enterTrack(): Int = switchTo(SourceKind.TRACK)

    fun enterRadio(): Int = switchTo(SourceKind.RADIO)

    fun enterTest(): Int = switchTo(SourceKind.TEST_SIGNAL)

    /** Stop every source (test signal off, sleep, etc.). */
    fun stopAll() {
        streamer.stop()
        capture.stop()
        kind = SourceKind.NONE
        epoch++
    }

    /**
     * The user confirmed the system capture dialog. The projection arrives later (the foreground service must start first),
     * so we reserve a token now and only commit if no other source was chosen in the meantime.
     */
    fun reserveCapture(): Int {
        streamer.stop()
        capture.stop()
        kind = SourceKind.NONE
        return ++epoch
    }

    /**
     * The projection has arrived. Returns false (and releases the projection) when the user already picked another source.
     */
    fun commitAppCapture(
        token: Int,
        proj: MediaProjection,
        sampleRate: Int,
        onStoppedExternally: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (token != epoch) { runCatching { proj.stop() }; return false }
        streamer.stop()
        kind = SourceKind.APP_CAPTURE
        capture.startAppCapture(
            proj = proj,
            sampleRate = sampleRate,
            onStoppedExternally = { if (token == epoch) { kind = SourceKind.NONE; onStoppedExternally() } },
            onError = { msg -> if (token == epoch) { kind = SourceKind.NONE; onError(msg) } }
        )
        return true
    }

    fun startMic(sampleRate: Int, onError: (String) -> Unit) {
        streamer.stop()
        capture.stop()
        val token = ++epoch
        kind = SourceKind.MIC_CAPTURE
        capture.startMicOrLineCapture(sampleRate) { msg -> if (token == epoch) { kind = SourceKind.NONE; onError(msg) } }
    }

    /** The user pressed Stop on the capture card. */
    fun stopCapture() {
        capture.stop()
        if (captureActive) kind = SourceKind.NONE
        epoch++
    }

    fun release() {
        streamer.stop()
        capture.stop()
        kind = SourceKind.NONE
        epoch++
    }
}
