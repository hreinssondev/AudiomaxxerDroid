//  Host tests for the native DSP (dsp_core + design + ring), run on the Mac:
//      tests/native/run.sh
//  Ported from the iOS app's DSPKit EngineTests, plus the Android-only parts.

#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "amx_design.h"
#include "amx_ring.h"
#include "dsp_core.h"

static int failures = 0, checks = 0;

#define CHECK_NEAR(a, b, tol, what)                                                            \
    do {                                                                                       \
        double _a = (a), _b = (b);                                                             \
        checks++;                                                                              \
        if (!(fabs(_a - _b) <= (tol))) {                                                       \
            failures++;                                                                        \
            printf("FAIL %s:%d %s: %.6f vs %.6f (tol %.6f)\n", __FILE__, __LINE__, what, _a, _b, \
                   (double)(tol));                                                             \
        }                                                                                      \
    } while (0)

#define CHECK(cond, what)                                                \
    do {                                                                 \
        checks++;                                                        \
        if (!(cond)) {                                                   \
            failures++;                                                  \
            printf("FAIL %s:%d %s\n", __FILE__, __LINE__, what);         \
        }                                                                \
    } while (0)

static double db(double x) { return x > 1e-9 ? 20 * log10(x) : -180; }

static void sine(float *x, int n, double f, float amp, double sr) {
    for (int i = 0; i < n; i++) x[i] = amp * (float)sin(2 * M_PI * f * i / sr);
}

static float peak(const float *x, int from, int to) {
    float p = 0;
    for (int i = from; i < to; i++) p = fmaxf(p, fabsf(x[i]));
    return p;
}

/// Amplitude of the f Hz component (whole cycles for an exact bin).
static double amplitude(const float *x, int n, double f, double sr) {
    double re = 0, im = 0;
    for (int k = 0; k < n; k++) {
        const double ph = 2 * M_PI * f * k / sr;
        re += x[k] * cos(ph);
        im -= x[k] * sin(ph);
    }
    return 2 * sqrt(re * re + im * im) / n;
}

static double mag_db(amx_biquad c, double f, double sr) {
    const double w = 2 * M_PI * f / sr;
    const double c1 = cos(w), s1 = sin(w), c2 = cos(2 * w), s2 = sin(2 * w);
    const double nr = c.b0 + c.b1 * c1 + c.b2 * c2, ni = -(c.b1 * s1 + c.b2 * s2);
    const double dr = 1 + c.a1 * c1 + c.a2 * c2, di = -(c.a1 * s1 + c.a2 * s2);
    return 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di));
}

static amx_engine *engine_with(const double *bands, int count, double gainDB, int xf, double xfHz,
                               double xfDB) {
    amx_engine *e = amx_create(48000, 48000, 8192);
    amx_params p;
    amx_design_params(bands, count, 48000, gainDB, xf, xfHz, xfDB, &p);
    amx_set_params(e, &p);
    return e;
}

static void test_design(void) {
    amx_biquad pk = amx_design_biquad(AMX_PEAK, 1000, 6, 1.41, 48000);
    CHECK_NEAR(mag_db(pk, 1000, 48000), 6, 0.01, "peak at centre");
    CHECK_NEAR(mag_db(pk, 20, 48000), 0, 0.05, "peak far away");
    amx_biquad ls = amx_design_biquad(AMX_LOW_SHELF, 105, 6.5, 0.7, 48000);
    CHECK_NEAR(mag_db(ls, 15, 48000), 6.5, 0.15, "low shelf below");
    CHECK_NEAR(mag_db(ls, 105, 48000), 3.25, 0.1, "low shelf at corner");
    CHECK_NEAR(mag_db(ls, 5000, 48000), 0, 0.05, "low shelf above");
    amx_biquad hs = amx_design_biquad(AMX_HIGH_SHELF, 10000, -3, 0.7, 48000);
    CHECK_NEAR(mag_db(hs, 20000, 48000), -3, 0.3, "high shelf");
}

static void test_filters_gain_and_fade(void) {
    const double bands[] = { AMX_PEAK, 1000, 6, 1 };
    amx_engine *e = engine_with(bands, 1, -2, 0, 0, 0);
    const int n = 48000;
    float *l = malloc(n * sizeof(float)), *r = malloc(n * sizeof(float));
    sine(l, n, 1000, 0.25f, 48000);
    memcpy(r, l, n * sizeof(float));
    amx_process(e, l, r, n);
    CHECK_NEAR(peak(l, 24000, n), 0.25 * pow(10, 4.0 / 20), 0.003, "+6 dB filter, -2 dB gain");
    amx_meters m;
    amx_read_meters(e, &m, 1);
    CHECK_NEAR(db(m.eqPeak), db(0.5), 0.1, "eq peak meter");
    free(l); free(r);
    amx_destroy(e);
}

static double bass_db(double f) {
    amx_engine *e = engine_with(NULL, 0, 0, 0, 0, 0);
    const int n = 48000;
    float *l = malloc(n * sizeof(float)), *r = malloc(n * sizeof(float));
    sine(l, n, f, 0.5f, 48000);
    memcpy(r, l, n * sizeof(float));
    amx_process(e, l, r, 24000);  // warm up
    amx_meters m;
    amx_read_meters(e, &m, 1);
    amx_process(e, l + 24000, r + 24000, 24000);
    amx_read_meters(e, &m, 1);
    free(l); free(r);
    amx_destroy(e);
    return db(m.eqBassPeak);
}

static void test_bass_meter(void) {
    CHECK_NEAR(bass_db(50), db(0.5), 0.5, "bass meter passes 50 Hz");
    CHECK(bass_db(2000) < db(0.5) - 40, "bass meter ignores 2 kHz");
}

static void test_no_limiting(void) {
    amx_engine *e = engine_with(NULL, 0, 6, 0, 0, 0);
    const int n = 4800;
    float l[4800], r[4800], x[4800];
    sine(l, n, 200, 0.8f, 48000);
    memcpy(r, l, sizeof(l));
    memcpy(x, l, sizeof(l));
    amx_process(e, l, r, n);
    const float g = (float)pow(10, 6.0 / 20);
    for (int i = 1000; i < n; i += 97) CHECK_NEAR(l[i], x[i] * g, 1e-4, "passed on over full scale");
    amx_meters m;
    amx_read_meters(e, &m, 0);
    CHECK(db(m.outPeak) > 3, "output peak over full scale");
    amx_destroy(e);
}

static void run_xf(int on, double hz, double level, double f, int mono, double *ol, double *or_) {
    amx_engine *e = engine_with(NULL, 0, 0, on, hz, level);
    const int n = 48000;
    float *l = malloc(n * sizeof(float)), *r = malloc(n * sizeof(float));
    sine(l, n, f, 0.25f, 48000);
    if (mono) memcpy(r, l, n * sizeof(float)); else memset(r, 0, n * sizeof(float));
    amx_process(e, l, r, n);
    *ol = amplitude(l + 24000, 24000, f, 48000);
    *or_ = amplitude(r + 24000, 24000, f, 48000);
    free(l); free(r);
    amx_destroy(e);
}

static void test_crossfeed(void) {
    double l, r;
    run_xf(0, 0, 0, 60, 0, &l, &r);
    CHECK_NEAR(l, 0.25, 0.002, "crossfeed off: left as is");
    CHECK(r < 1e-4, "crossfeed off: nothing crosses");
    const double presets[3][2] = { { 700, 4.5 }, { 700, 6 }, { 650, 9.5 } };
    for (int i = 0; i < 3; i++) {
        run_xf(1, presets[i][0], presets[i][1], 60, 0, &l, &r);
        CHECK_NEAR(20 * log10(l / r), presets[i][1], 0.4, "crossfed bass level");
        run_xf(1, presets[i][0], presets[i][1], 10000, 0, &l, &r);
        CHECK(20 * log10(r / l) < -20, "highs barely cross");
        run_xf(1, presets[i][0], presets[i][1], 60, 1, &l, &r);
        CHECK_NEAR(l, 0.25, 0.01, "mono bass keeps its level (L)");
        CHECK_NEAR(r, 0.25, 0.01, "mono bass keeps its level (R)");
    }
}

static void test_ring(void) {
    amx_ring rb;
    CHECK(amx_ring_init(&rb, 1000), "ring init");
    CHECK(rb.capFrames == 1024, "capacity rounds up to a power of two");
    float in[2 * 700], out[2 * 700];
    for (int i = 0; i < 2 * 700; i++) in[i] = (float)i;
    // Wrap around a few times.
    for (int round = 0; round < 5; round++) {
        CHECK(amx_ring_push(&rb, in, 700) == 700, "push");
        CHECK(amx_ring_avail(&rb) == 700, "avail");
        CHECK(amx_ring_pull(&rb, out, 700) == 700, "pull");
        CHECK(memcmp(in, out, sizeof(in)) == 0, "data survives wrap-around");
    }
    CHECK(amx_ring_push(&rb, in, 700) == 700, "push 1");
    CHECK(amx_ring_push(&rb, in, 700) == 324, "push over capacity is cut");
    amx_ring_discard(&rb, 1000);
    CHECK(amx_ring_avail(&rb) == 24, "discard");
    CHECK(amx_ring_pull(&rb, out, 100) == 24, "pull short");
    CHECK(out[2 * 99] == 0 && out[2 * 99 + 1] == 0, "short pull zero-fills");
    amx_ring_free(&rb);
}

// ---- the Full engine's real source: the ring, fed 200 ppm fast ----

static uint32_t rpull(void *c, float *o, uint32_t n) { return amx_ring_pull((amx_ring *)c, o, n); }
static uint32_t ravail(void *c) { return amx_ring_avail((amx_ring *)c); }
static void rdiscard(void *c, uint32_t n) { amx_ring_discard((amx_ring *)c, n); }

static void test_drift_lock_through_ring(void) {
    amx_ring rb;
    amx_ring_init(&rb, 65536);
    amx_engine *e = amx_create(48000, 48000, 8192);
    amx_set_source(e, rpull, ravail, rdiscard, &rb);
    amx_params p;
    amx_design_params(NULL, 0, 48000, 0, 0, 0, 0, &p);
    amx_set_params(e, &p);

    double produced = 0, phase = 0;
    long written = 0;
    float l[256], r[256], chunk[2 * 512];
    const int blocks = 48000 * 120 / 256;
    uint32_t underrunsAfterLock = 0;
    for (int b = 0; b < blocks; b++) {
        produced += 256 * 1.0002;
        int due = (int)(produced - written);
        while (due > 0) {
            const int n = due > 512 ? 512 : due;
            for (int i = 0; i < n; i++) {
                const float v = (float)(0.3 * sin(phase));
                phase += 2 * M_PI * 440 / 48000;
                chunk[2 * i] = v;
                chunk[2 * i + 1] = v;
            }
            amx_ring_push(&rb, chunk, n);
            written += n;
            due -= n;
        }
        amx_render(e, l, r, 256);
        if (b == 48000 * 20 / 256) {
            amx_meters m;
            amx_read_meters(e, &m, 0);
            underrunsAfterLock = m.underruns;
        }
    }
    amx_meters m;
    amx_read_meters(e, &m, 0);
    CHECK(m.receiving, "receiving");
    CHECK(m.underruns == underrunsAfterLock, "no underruns once locked");
    CHECK_NEAR(m.driftPPM, 200, 60, "drift locked");
    CHECK_NEAR(m.bufferedMs, m.targetMs, 15, "buffer at target");
    CHECK_NEAR(m.targetMs, 50, 1, "a smooth link keeps the base latency");
    CHECK(atomic_load(&rb.overflows) == 0, "ring never overflowed");
    amx_destroy(e);
    amx_ring_free(&rb);
}

// ---- bursty source (iOS 940d324: the jitter buffer follows bursts, fades at start and dropout) ----

/// Frames appended by burst_produce, read by the engine through the source callbacks.
typedef struct {
    float *buf;
    long cap, w, r;  // in samples (2 per frame)
    float level;     // 0.5: DC (any step shows); else a 440 Hz sine of this amplitude
    double phase;
} burst_src;

static void burst_init(burst_src *s, long frames) {
    memset(s, 0, sizeof(*s));
    s->cap = 2 * frames;
    s->buf = calloc((size_t)s->cap, sizeof(float));
    s->level = 0.3f;
}

static void burst_produce(burst_src *s, long frames) {
    for (long i = 0; i < frames && s->w + 2 <= s->cap; i++) {
        const float v = s->level == 0.5f ? s->level : (float)(s->level * sin(s->phase));
        s->phase += 2 * M_PI * 440 / 48000;
        s->buf[s->w++] = v;
        s->buf[s->w++] = v;
    }
}

static uint32_t bavail(void *c) { const burst_src *s = c; return (uint32_t)((s->w - s->r) / 2); }

static uint32_t bpull(void *c, float *o, uint32_t n) {
    burst_src *s = c;
    uint32_t a = bavail(c), k = n < a ? n : a;
    memcpy(o, s->buf + s->r, (size_t)k * 2 * sizeof(float));
    memset(o + 2 * k, 0, (size_t)(n - k) * 2 * sizeof(float));
    s->r += 2 * (long)k;
    return k;
}

static void bdiscard(void *c, uint32_t n) {
    burst_src *s = c;
    s->r += 2 * (long)n;
    if (s->r > s->w) s->r = s->w;
}

static amx_engine *burst_engine(burst_src *s) {
    amx_engine *e = amx_create(48000, 48000, 8192);
    amx_set_source(e, bpull, bavail, bdiscard, s);
    amx_params p;
    amx_design_params(NULL, 0, 48000, 0, 0, 0, 0, &p);
    amx_set_params(e, &p);
    return e;
}

/// Smooth 10 ms deliveries, but a 150 ms stall every 3 s: only the first may run dry.
static void test_learns_from_a_stall(void) {
    burst_src s;
    burst_init(&s, 48000 * 13);
    amx_engine *e = burst_engine(&s);
    float l[240], r[240];
    long rendered = 0, due = 0;
    uint32_t afterFirst = 0;
    while (rendered < 48000 * 12) {
        const long t = rendered % (48000 * 3);
        const int stalled = t >= 48000 && t < 48000 + 7200;
        if (!stalled && rendered - due >= 480) { burst_produce(&s, rendered - due); due = rendered; }
        amx_render(e, l, r, 240);
        rendered += 240;
        if (rendered == 48000 * 3) { amx_meters m; amx_read_meters(e, &m, 0); afterFirst = m.underruns; }
    }
    amx_meters m;
    amx_read_meters(e, &m, 0);
    CHECK(afterFirst <= 1, "the first stall runs dry at most once");
    CHECK(m.underruns == afterFirst, "later stalls are absorbed");
    amx_destroy(e);
    free(s.buf);
}

/// 4096-frame bursts while rendering 5 ms blocks: settles within a few bursts, latency bounded.
static void test_bursty_source_settles(void) {
    burst_src s;
    burst_init(&s, 48000 * 11);
    amx_engine *e = burst_engine(&s);
    float l[240], r[240];
    long rendered = 0, bursts = 0;
    uint32_t at2s = 0;
    while (rendered < 48000 * 10) {
        if (rendered / 4096 >= bursts) { burst_produce(&s, 4096); bursts++; }
        amx_render(e, l, r, 240);
        rendered += 240;
        if (rendered / 240 == 48000 * 2 / 240) { amx_meters m; amx_read_meters(e, &m, 0); at2s = m.underruns; }
    }
    amx_meters m;
    amx_read_meters(e, &m, 0);
    CHECK(at2s <= 4, "settles within a few bursts");
    CHECK(m.underruns == at2s, "no underruns once settled");
    CHECK(m.targetMs < 260, "latency stays bounded");
    amx_destroy(e);
    free(s.buf);
}

/// Starting fades in and running dry fades out: no hard steps.
static void test_no_steps_at_start_and_dropout(void) {
    burst_src s;
    burst_init(&s, 48000);
    s.level = 0.5f;
    amx_engine *e = burst_engine(&s);
    burst_produce(&s, 48000);
    const int blocks = 48000 * 3 / 2 / 240;
    float *out = calloc((size_t)blocks * 240, sizeof(float));
    float r[240];
    for (int b = 0; b < blocks; b++) amx_render(e, out + b * 240, r, 240);
    float maxJump = 0;
    for (int i = 1; i < blocks * 240; i++) {
        const float j = fabsf(out[i] - out[i - 1]);
        if (j > maxJump) maxJump = j;
    }
    CHECK(peak(out, 0, blocks * 240) > 0.49f, "it played");
    CHECK(maxJump < 0.05f, "no step bigger than a 5 ms ramp's");
    free(out);
    amx_destroy(e);
    free(s.buf);
}

int main(void) {
    test_design();
    test_filters_gain_and_fade();
    test_bass_meter();
    test_no_limiting();
    test_crossfeed();
    test_ring();
    test_drift_lock_through_ring();
    test_learns_from_a_stall();
    test_bursty_source_settles();
    test_no_steps_at_start_and_dropout();
    printf("%d checks, %d failures\n", checks, failures);
    return failures ? 1 : 0;
}
