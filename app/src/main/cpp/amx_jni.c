//  amx_jni.c — JNI for com.hreinsson.audiomaxxer.audio.NativeHost (a Kotlin object).

#include <jni.h>
#include <stdint.h>

#include "amx_host.h"

#define FN(name) Java_com_hreinsson_audiomaxxer_audio_NativeHost_##name
#define HOST(h) ((amx_host *)(intptr_t)(h))

JNIEXPORT jlong JNICALL FN(nCreate)(JNIEnv *env, jobject thiz) {
    (void)env; (void)thiz;
    return (jlong)(intptr_t)amx_host_create();
}

JNIEXPORT void JNICALL FN(nDestroy)(JNIEnv *env, jobject thiz, jlong h) {
    (void)env; (void)thiz;
    amx_host_destroy(HOST(h));
}

JNIEXPORT jint JNICALL FN(nStart)(JNIEnv *env, jobject thiz, jlong h) {
    (void)env; (void)thiz;
    return amx_host_start(HOST(h));
}

JNIEXPORT void JNICALL FN(nStop)(JNIEnv *env, jobject thiz, jlong h) {
    (void)env; (void)thiz;
    amx_host_stop(HOST(h));
}

JNIEXPORT jboolean JNICALL FN(nNeedsRestart)(JNIEnv *env, jobject thiz, jlong h) {
    (void)env; (void)thiz;
    return amx_host_needs_restart(HOST(h)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL FN(nDeviceId)(JNIEnv *env, jobject thiz, jlong h) {
    (void)env; (void)thiz;
    return amx_host_device_id(HOST(h));
}

JNIEXPORT void JNICALL FN(nSetDevice)(JNIEnv *env, jobject thiz, jlong h, jint deviceId) {
    (void)env; (void)thiz;
    amx_host_set_device(HOST(h), deviceId);
}

JNIEXPORT jint JNICALL FN(nRate)(JNIEnv *env, jobject thiz, jlong h) {
    (void)env; (void)thiz;
    return amx_host_rate(HOST(h));
}

/// `buf` is a direct ByteBuffer of interleaved stereo floats.
JNIEXPORT void JNICALL FN(nPush)(JNIEnv *env, jobject thiz, jlong h, jobject buf, jint frames) {
    (void)thiz;
    const float *p = (const float *)(*env)->GetDirectBufferAddress(env, buf);
    if (p && frames > 0) amx_host_push(HOST(h), p, (uint32_t)frames);
}

/// `buf` is a direct ByteBuffer of interleaved stereo 16-bit samples.
JNIEXPORT void JNICALL FN(nPush16)(JNIEnv *env, jobject thiz, jlong h, jobject buf, jint frames) {
    (void)thiz;
    const int16_t *p = (const int16_t *)(*env)->GetDirectBufferAddress(env, buf);
    if (p && frames > 0) amx_host_push16(HOST(h), p, (uint32_t)frames);
}

JNIEXPORT void JNICALL FN(nSetParams)(JNIEnv *env, jobject thiz, jlong h, jdoubleArray bands, jint count,
                                      jdouble gainDB, jboolean crossfeed, jdouble xfHz, jdouble xfDB) {
    (void)thiz;
    jdouble *b = (*env)->GetDoubleArrayElements(env, bands, NULL);
    if (!b) return;
    amx_host_set_params(HOST(h), b, count, gainDB, crossfeed ? 1 : 0, xfHz, xfDB);
    (*env)->ReleaseDoubleArrayElements(env, bands, b, JNI_ABORT);
}

JNIEXPORT void JNICALL FN(nSetMuted)(JNIEnv *env, jobject thiz, jlong h, jboolean muted) {
    (void)env; (void)thiz;
    amx_host_set_muted(HOST(h), muted ? 1 : 0);
}

/// out: inPeak, eqPeak, eqBassPeak, outPeak, underruns, bufferedMs, targetMs, driftPPM, receiving
JNIEXPORT void JNICALL FN(nReadMeters)(JNIEnv *env, jobject thiz, jlong h, jfloatArray out, jboolean reset) {
    (void)thiz;
    amx_meters m;
    amx_host_read_meters(HOST(h), &m, reset ? 1 : 0);
    const jfloat v[9] = { m.inPeak, m.eqPeak, m.eqBassPeak, m.outPeak, (jfloat)m.underruns,
                          m.bufferedMs, m.targetMs, m.driftPPM, (jfloat)m.receiving };
    (*env)->SetFloatArrayRegion(env, out, 0, 9, v);
}
