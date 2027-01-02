package com.hanacx.aura.audio

/**
 * In-app decoders for formats where MediaCodec is lossy or missing: FLAC and WAV (full 24/32-bit, any rate) and DSD (DSF/DSDIFF).
 * [open] takes ownership of the file descriptor and returns 0 when the content is not one of those formats.
 */
object NativeDecoder {
    init { System.loadLibrary("aura_audio") }

    external fun open(fd: Int): Long
    /** Ceiling for DSD->PCM conversion (DSD128 -> 352.8 kHz, DSD256 -> 705.6 kHz ...); takes effect for the next file that is opened. */
    external fun setDsdMaxRate(hz: Int)
    /** out = [sampleRate, channels, bitsPerSample (1 = DSD), kind (1 FLAC, 2 WAV, 3 DSD)] */
    external fun info(handle: Long, out: IntArray): Boolean
    external fun totalFrames(handle: Long): Long
    external fun position(handle: Long): Long
    external fun seek(handle: Long, frame: Long): Boolean
    /** Fills [buf] with interleaved stereo float; returns frames produced, 0 at end of file. */
    external fun read(handle: Long, buf: FloatArray, frames: Int): Int
    external fun close(handle: Long)

    fun kindName(kind: Int) = when (kind) { 1 -> "FLAC"; 2 -> "WAV"; 4 -> "AIFF"; 5 -> "ALAC"; 6 -> "WavPack"; else -> "DSD" }
}
