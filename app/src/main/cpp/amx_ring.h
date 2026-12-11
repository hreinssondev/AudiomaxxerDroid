//  amx_ring.h — lock-free single-producer / single-consumer ring of interleaved stereo floats.
//  The capture thread writes; the output callback reads (through the engine's source callbacks).

#ifndef AMX_RING_H
#define AMX_RING_H

#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

typedef struct {
    float *buf;              // interleaved stereo, capFrames * 2
    uint32_t capFrames;      // a power of two
    _Atomic uint64_t w;      // frames written in total (writer)
    _Atomic uint64_t r;      // frames read in total (reader)
    _Atomic uint32_t overflows;
} amx_ring;

static inline int amx_ring_init(amx_ring *rb, uint32_t capFrames) {
    uint32_t c = 1;
    while (c < capFrames) c <<= 1;
    rb->buf = (float *)calloc((size_t)c * 2, sizeof(float));
    rb->capFrames = c;
    atomic_init(&rb->w, 0);
    atomic_init(&rb->r, 0);
    atomic_init(&rb->overflows, 0);
    return rb->buf != NULL;
}

static inline void amx_ring_free(amx_ring *rb) {
    free(rb->buf);
    rb->buf = NULL;
}

/// Reader side.
static inline uint32_t amx_ring_avail(amx_ring *rb) {
    const uint64_t w = atomic_load_explicit(&rb->w, memory_order_acquire);
    const uint64_t r = atomic_load_explicit(&rb->r, memory_order_relaxed);
    return (uint32_t)(w - r);
}

/// Writer side. Writes what fits; the rest is dropped (counted as an overflow).
static inline uint32_t amx_ring_push(amx_ring *rb, const float *in, uint32_t frames) {
    const uint64_t w = atomic_load_explicit(&rb->w, memory_order_relaxed);
    const uint64_t r = atomic_load_explicit(&rb->r, memory_order_acquire);
    const uint32_t space = rb->capFrames - (uint32_t)(w - r);
    if (frames > space) {
        atomic_fetch_add_explicit(&rb->overflows, 1, memory_order_relaxed);
        frames = space;
    }
    const uint32_t mask = rb->capFrames - 1;
    uint32_t start = (uint32_t)(w & mask);
    uint32_t first = rb->capFrames - start;
    if (first > frames) first = frames;
    memcpy(rb->buf + 2 * (size_t)start, in, (size_t)first * 2 * sizeof(float));
    if (frames > first) memcpy(rb->buf, in + 2 * (size_t)first, (size_t)(frames - first) * 2 * sizeof(float));
    atomic_store_explicit(&rb->w, w + frames, memory_order_release);
    return frames;
}

/// Reader side. Copies up to `frames`, zero-fills the rest; returns the frames copied.
static inline uint32_t amx_ring_pull(amx_ring *rb, float *out, uint32_t frames) {
    const uint64_t r = atomic_load_explicit(&rb->r, memory_order_relaxed);
    const uint64_t w = atomic_load_explicit(&rb->w, memory_order_acquire);
    uint32_t n = (uint32_t)(w - r);
    if (n > frames) n = frames;
    const uint32_t mask = rb->capFrames - 1;
    uint32_t start = (uint32_t)(r & mask);
    uint32_t first = rb->capFrames - start;
    if (first > n) first = n;
    memcpy(out, rb->buf + 2 * (size_t)start, (size_t)first * 2 * sizeof(float));
    if (n > first) memcpy(out + 2 * (size_t)first, rb->buf, (size_t)(n - first) * 2 * sizeof(float));
    if (n < frames) memset(out + 2 * (size_t)n, 0, (size_t)(frames - n) * 2 * sizeof(float));
    atomic_store_explicit(&rb->r, r + n, memory_order_release);
    return n;
}

/// Reader side.
static inline void amx_ring_discard(amx_ring *rb, uint32_t frames) {
    const uint64_t r = atomic_load_explicit(&rb->r, memory_order_relaxed);
    const uint64_t w = atomic_load_explicit(&rb->w, memory_order_acquire);
    uint64_t n = w - r;
    if (n > frames) n = frames;
    atomic_store_explicit(&rb->r, r + n, memory_order_release);
}

#endif
