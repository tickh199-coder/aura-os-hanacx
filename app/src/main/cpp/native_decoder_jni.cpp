#include <jni.h>
#include <vector>
#define DR_FLAC_IMPLEMENTATION
#define DR_WAV_IMPLEMENTATION
#include "native_decoder.hpp"

extern "C" {

// Takes ownership of [fd]. Returns 0 when the file is not FLAC/WAV/DSD or is damaged (the caller then falls back to MediaCodec).
JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeDecoder_setDsdMaxRate(JNIEnv*, jobject, jint hz) {
    hx::g_dsdMaxOutRate.store(static_cast<uint32_t>(std::max(176400, std::min(hz, 1411200))), std::memory_order_relaxed);
}

JNIEXPORT jlong JNICALL Java_com_hanacx_aura_audio_NativeDecoder_open(JNIEnv*, jobject, jint fd) {
    auto s = hx::openSource(fd);
    return s ? reinterpret_cast<jlong>(s.release()) : 0;
}

// out: [0] sample rate, [1] source channels, [2] bits per sample (1 for DSD), [3] kind (1 FLAC, 2 WAV, 3 DSD, 4 AIFF, 5 ALAC, 6 WavPack)
JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeDecoder_info(JNIEnv* env, jobject, jlong h, jintArray out) {
    auto* s = reinterpret_cast<hx::PcmSource*>(h);
    if (!s || !out || env->GetArrayLength(out) < 4) return JNI_FALSE;
    const char* k = s->kind();
    const jint v[4] = { static_cast<jint>(s->rate()), static_cast<jint>(s->channels()), static_cast<jint>(s->bits()),
                        !std::strcmp(k, "FLAC") ? 1 : !std::strcmp(k, "WAV") ? 2 : !std::strcmp(k, "AIFF") ? 4 : !std::strcmp(k, "ALAC") ? 5 : !std::strcmp(k, "WavPack") ? 6 : 3 };
    env->SetIntArrayRegion(out, 0, 4, v);
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL Java_com_hanacx_aura_audio_NativeDecoder_totalFrames(JNIEnv*, jobject, jlong h) {
    auto* s = reinterpret_cast<hx::PcmSource*>(h);
    return s ? static_cast<jlong>(s->totalFrames()) : 0;
}

JNIEXPORT jlong JNICALL Java_com_hanacx_aura_audio_NativeDecoder_position(JNIEnv*, jobject, jlong h) {
    auto* s = reinterpret_cast<hx::PcmSource*>(h);
    return s ? static_cast<jlong>(s->position()) : 0;
}

JNIEXPORT jboolean JNICALL Java_com_hanacx_aura_audio_NativeDecoder_seek(JNIEnv*, jobject, jlong h, jlong frame) {
    auto* s = reinterpret_cast<hx::PcmSource*>(h);
    return s && s->seek(static_cast<uint64_t>(frame < 0 ? 0 : frame)) ? JNI_TRUE : JNI_FALSE;
}

// Fills [buf] with up to [frames] interleaved stereo frames; returns the number produced (0 = end of file).
JNIEXPORT jint JNICALL Java_com_hanacx_aura_audio_NativeDecoder_read(JNIEnv* env, jobject, jlong h, jfloatArray buf, jint frames) {
    auto* s = reinterpret_cast<hx::PcmSource*>(h);
    if (!s || !buf || frames <= 0) return 0;
    const jsize cap = env->GetArrayLength(buf) / 2;
    const size_t want = static_cast<size_t>(std::min<jint>(frames, cap));
    thread_local std::vector<float> tmp;
    tmp.resize(want * 2);
    const size_t n = s->readStereo(tmp.data(), want);
    if (n > 0) env->SetFloatArrayRegion(buf, 0, static_cast<jsize>(n * 2), tmp.data());
    return static_cast<jint>(n);
}

JNIEXPORT void JNICALL Java_com_hanacx_aura_audio_NativeDecoder_close(JNIEnv*, jobject, jlong h) {
    delete reinterpret_cast<hx::PcmSource*>(h);
}

} // extern "C"
