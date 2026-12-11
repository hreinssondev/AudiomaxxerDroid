//  amx_design.c — see amx_design.h. Same formulas as BiquadCoefficients.design in the iOS app.

#include "amx_design.h"

#include <math.h>
#include <string.h>

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

amx_biquad amx_design_biquad(int type, double frequency, double gainDB, double q, double sampleRate) {
    double f = frequency;
    if (f < 1) f = 1;
    if (f > sampleRate * 0.499) f = sampleRate * 0.499;
    if (q < 0.01) q = 0.01;
    const double w0 = 2 * M_PI * f / sampleRate;
    const double cw = cos(w0), sw = sin(w0);
    const double alpha = sw / (2 * q);
    const double A = pow(10, gainDB / 40);
    double b0 = 1, b1 = 0, b2 = 0, a0 = 1, a1 = 0, a2 = 0;
    switch (type) {
    case AMX_PEAK:
        b0 = 1 + alpha * A; b1 = -2 * cw; b2 = 1 - alpha * A;
        a0 = 1 + alpha / A; a1 = -2 * cw; a2 = 1 - alpha / A;
        break;
    case AMX_LOW_SHELF: {
        const double s = 2 * sqrt(A) * alpha;
        b0 = A * ((A + 1) - (A - 1) * cw + s);
        b1 = 2 * A * ((A - 1) - (A + 1) * cw);
        b2 = A * ((A + 1) - (A - 1) * cw - s);
        a0 = (A + 1) + (A - 1) * cw + s;
        a1 = -2 * ((A - 1) + (A + 1) * cw);
        a2 = (A + 1) + (A - 1) * cw - s;
        break;
    }
    case AMX_HIGH_SHELF: {
        const double s = 2 * sqrt(A) * alpha;
        b0 = A * ((A + 1) + (A - 1) * cw + s);
        b1 = -2 * A * ((A - 1) + (A + 1) * cw);
        b2 = A * ((A + 1) + (A - 1) * cw - s);
        a0 = (A + 1) - (A - 1) * cw + s;
        a1 = 2 * ((A - 1) - (A + 1) * cw);
        a2 = (A + 1) - (A - 1) * cw - s;
        break;
    }
    case AMX_LOW_PASS:
        b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2;
        a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha;
        break;
    case AMX_HIGH_PASS:
        b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2;
        a0 = 1 + alpha; a1 = -2 * cw; a2 = 1 - alpha;
        break;
    default:
        break;
    }
    amx_biquad c = { b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0 };
    return c;
}

void amx_design_params(const double *bands, int count, double sampleRate, double gainDB,
                       int crossfeed, double crossfeedHz, double crossfeedDB, amx_params *out) {
    memset(out, 0, sizeof(*out));
    if (count < 0) count = 0;
    if (count > AMX_MAX_BIQUADS) count = AMX_MAX_BIQUADS;
    for (int i = 0; i < count; i++) {
        const double *b = bands + 4 * i;
        out->sections[i] = amx_design_biquad((int)b[0], b[1], b[2], b[3], sampleRate);
    }
    out->count = (uint32_t)count;
    out->gain = (float)pow(10, gainDB / 20);
    out->crossfeed = crossfeed ? 1 : 0;
    out->crossfeedHz = (float)crossfeedHz;
    out->crossfeedDB = (float)crossfeedDB;
}
