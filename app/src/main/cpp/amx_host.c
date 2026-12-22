//  amx_host.c — see amx_host.h.

#include "amx_host.h"

#include <aaudio/AAudio.h>
#include <android/log.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

#include "amx_design.h"
#include "amx_ring.h"

#define LOG_TAG "amx"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

#define HOST_MAX 4096        // frames per amx_render call
#define RING_FRAMES 65536    // ~1.4 s at 48 kHz

struct amx_host {
    pthread_mutex_t lock;
    amx_ring ring;
    amx_engine *engine;      // replaced only while the stream is closed
    AAudioStream *stream;
    int32_t rate;
    int32_t channels;
    _Atomic int32_t needsRestart;
    int32_t muted;
    int32_t device;          // the chosen output device, 0: Android's choice

    float l[HOST_MAX], r[HOST_MAX];
    float cap[2 * HOST_MAX];  // capture thread only

    // The last parameters, re-designed for each new output rate.
    double bands[AMX_MAX_BIQUADS * 4];
    int32_t bandCount;
    double gainDB;
    int32_t crossfeed;
    double crossfeedHz, crossfeedDB;
    amx_params scratch;
};

// ---- source callbacks for the engine (render thread) ----

static uint32_t src_pull(void *ctx, float *interleaved, uint32_t frames) {
    return amx_ring_pull(&((amx_host *)ctx)->ring, interleaved, frames);
}

static uint32_t src_avail(void *ctx) { return amx_ring_avail(&((amx_host *)ctx)->ring); }

static void src_discard(void *ctx, uint32_t frames) { amx_ring_discard(&((amx_host *)ctx)->ring, frames); }

// ---- AAudio callbacks ----

static aaudio_data_callback_result_t on_data(AAudioStream *s, void *ud, void *audioData, int32_t numFrames) {
    (void)s;
    amx_host *h = (amx_host *)ud;
    float *out = (float *)audioData;
    const int32_t ch = h->channels;
    amx_engine *e = h->engine;
    if (!e || ch <= 0) {
        memset(out, 0, (size_t)numFrames * (size_t)(ch > 0 ? ch : 2) * sizeof(float));
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    while (numFrames > 0) {
        const int32_t n = numFrames > HOST_MAX ? HOST_MAX : numFrames;
        amx_render(e, h->l, h->r, (uint32_t)n);
        if (ch == 2) {
            for (int32_t i = 0; i < n; i++) {
                out[2 * i] = h->l[i];
                out[2 * i + 1] = h->r[i];
            }
        } else if (ch == 1) {
            for (int32_t i = 0; i < n; i++) out[i] = 0.5f * (h->l[i] + h->r[i]);
        } else {
            memset(out, 0, (size_t)n * (size_t)ch * sizeof(float));
            for (int32_t i = 0; i < n; i++) {
                out[ch * i] = h->l[i];
                out[ch * i + 1] = h->r[i];
            }
        }
        out += (size_t)n * (size_t)ch;
        numFrames -= n;
    }
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

static void on_error(AAudioStream *s, void *ud, aaudio_result_t error) {
    (void)s;
    amx_host *h = (amx_host *)ud;
    LOGW("output stream error %d", error);
    atomic_store(&h->needsRestart, 1);
}

// ---- host ----

amx_host *amx_host_create(void) {
    amx_host *h = calloc(1, sizeof(*h));
    if (!h) return NULL;
    pthread_mutex_init(&h->lock, NULL);
    if (!amx_ring_init(&h->ring, RING_FRAMES)) {
        free(h);
        return NULL;
    }
    h->channels = 2;
    atomic_init(&h->needsRestart, 0);
    return h;
}

void amx_host_destroy(amx_host *h) {
    if (!h) return;
    amx_host_stop(h);
    amx_destroy(h->engine);
    amx_ring_free(&h->ring);
    pthread_mutex_destroy(&h->lock);
    free(h);
}

/// Caller holds the lock.
static void apply_locked(amx_host *h) {
    if (!h->engine) return;
    amx_design_params(h->bands, h->bandCount, h->rate, h->gainDB, h->crossfeed, h->crossfeedHz,
                      h->crossfeedDB, &h->scratch);
    amx_set_params(h->engine, &h->scratch);
}

int32_t amx_host_start(amx_host *h) {
    pthread_mutex_lock(&h->lock);
    if (h->stream) {
        const int32_t rate = h->rate;
        pthread_mutex_unlock(&h->lock);
        return rate;
    }

    AAudioStreamBuilder *b = NULL;
    aaudio_result_t res = AAudio_createStreamBuilder(&b);
    if (res != AAUDIO_OK) {
        pthread_mutex_unlock(&h->lock);
        return res;
    }
    AAudioStreamBuilder_setDirection(b, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setDeviceId(b, h->device > 0 ? h->device : AAUDIO_UNSPECIFIED);
    AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setChannelCount(b, 2);
    AAudioStreamBuilder_setSharingMode(b, AAUDIO_SHARING_MODE_SHARED);
    AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setUsage(b, AAUDIO_USAGE_MEDIA);
    AAudioStreamBuilder_setContentType(b, AAUDIO_CONTENT_TYPE_MUSIC);
    // Never capture our own output (it would loop back into the EQ).
    AAudioStreamBuilder_setAllowedCapturePolicy(b, AAUDIO_ALLOW_CAPTURE_BY_NONE);
    AAudioStreamBuilder_setDataCallback(b, on_data, h);
    AAudioStreamBuilder_setErrorCallback(b, on_error, h);

    AAudioStream *s = NULL;
    res = AAudioStreamBuilder_openStream(b, &s);
    AAudioStreamBuilder_delete(b);
    if (res != AAUDIO_OK) {
        LOGW("openStream failed %d", res);
        pthread_mutex_unlock(&h->lock);
        return res;
    }

    const int32_t rate = AAudioStream_getSampleRate(s);
    h->channels = AAudioStream_getChannelCount(s);
    if (!h->engine || h->rate != rate) {
        amx_destroy(h->engine);
        h->rate = rate;
        h->engine = amx_create(AMX_CAPTURE_RATE, rate, 8192);
        if (h->engine) {
            amx_set_source(h->engine, src_pull, src_avail, src_discard, h);
            amx_set_muted(h->engine, h->muted);
            apply_locked(h);
        }
    }
    // Two bursts of buffering: low latency, still safe against an occasional late callback.
    const int32_t burst = AAudioStream_getFramesPerBurst(s);
    if (burst > 0) AAudioStream_setBufferSizeInFrames(s, burst * 2);

    atomic_store(&h->needsRestart, 0);
    res = AAudioStream_requestStart(s);
    if (res != AAUDIO_OK) {
        LOGW("requestStart failed %d", res);
        AAudioStream_close(s);
        pthread_mutex_unlock(&h->lock);
        return res;
    }
    h->stream = s;
    LOGI("output started: %d Hz, %d ch, burst %d, device %d", rate, h->channels, burst,
         AAudioStream_getDeviceId(s));
    pthread_mutex_unlock(&h->lock);
    return rate;
}

void amx_host_stop(amx_host *h) {
    pthread_mutex_lock(&h->lock);
    if (h->stream) {
        AAudioStream_requestStop(h->stream);
        AAudioStream_close(h->stream);
        h->stream = NULL;
    }
    pthread_mutex_unlock(&h->lock);
}

int32_t amx_host_needs_restart(amx_host *h) {
    if (atomic_load(&h->needsRestart)) return 1;
    // Also if it stopped without saying so.
    pthread_mutex_lock(&h->lock);
    const aaudio_stream_state_t st = h->stream ? AAudioStream_getState(h->stream) : AAUDIO_STREAM_STATE_STARTED;
    pthread_mutex_unlock(&h->lock);
    return st != AAUDIO_STREAM_STATE_STARTED && st != AAUDIO_STREAM_STATE_STARTING;
}

int32_t amx_host_device_id(amx_host *h) {
    pthread_mutex_lock(&h->lock);
    const int32_t id = h->stream ? AAudioStream_getDeviceId(h->stream) : 0;
    pthread_mutex_unlock(&h->lock);
    return id;
}

void amx_host_set_device(amx_host *h, int32_t deviceId) {
    pthread_mutex_lock(&h->lock);
    h->device = deviceId > 0 ? deviceId : 0;
    pthread_mutex_unlock(&h->lock);
}

int32_t amx_host_rate(amx_host *h) {
    pthread_mutex_lock(&h->lock);
    const int32_t rate = h->stream ? h->rate : 0;
    pthread_mutex_unlock(&h->lock);
    return rate;
}

void amx_host_push(amx_host *h, const float *interleaved, uint32_t frames) {
    amx_ring_push(&h->ring, interleaved, frames);
}

void amx_host_push16(amx_host *h, const int16_t *in, uint32_t frames) {
    while (frames > 0) {
        const uint32_t n = frames > HOST_MAX ? HOST_MAX : frames;
        for (uint32_t i = 0; i < 2 * n; i++) h->cap[i] = (float)in[i] * (1.0f / 32768.0f);
        amx_ring_push(&h->ring, h->cap, n);
        in += 2 * n;
        frames -= n;
    }
}

void amx_host_set_params(amx_host *h, const double *bands, int32_t count, double gainDB,
                         int32_t crossfeed, double crossfeedHz, double crossfeedDB) {
    pthread_mutex_lock(&h->lock);
    if (count < 0) count = 0;
    if (count > AMX_MAX_BIQUADS) count = AMX_MAX_BIQUADS;
    memcpy(h->bands, bands, (size_t)count * 4 * sizeof(double));
    h->bandCount = count;
    h->gainDB = gainDB;
    h->crossfeed = crossfeed;
    h->crossfeedHz = crossfeedHz;
    h->crossfeedDB = crossfeedDB;
    apply_locked(h);
    pthread_mutex_unlock(&h->lock);
}

void amx_host_set_muted(amx_host *h, int32_t muted) {
    pthread_mutex_lock(&h->lock);
    h->muted = muted;
    if (h->engine) amx_set_muted(h->engine, muted);
    pthread_mutex_unlock(&h->lock);
}

void amx_host_read_meters(amx_host *h, amx_meters *out, int32_t reset) {
    pthread_mutex_lock(&h->lock);
    if (h->engine) {
        amx_read_meters(h->engine, out, reset);
    } else {
        memset(out, 0, sizeof(*out));
    }
    pthread_mutex_unlock(&h->lock);
}
