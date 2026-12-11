//  amx_design.h — turns a band list into engine parameters at a given sample rate.
//
//  Bands come from Kotlin as a flat array, four doubles each: type, frequency (Hz), gain (dB), Q.
//  Types, in this order (FilterType in Kotlin): 0 peak, 1 low shelf, 2 high shelf, 3 low pass,
//  4 high pass. Designing here (not in Kotlin) lets the host redesign them by itself whenever the
//  output's sample rate changes.

#ifndef AMX_DESIGN_H
#define AMX_DESIGN_H

#include "dsp_core.h"

#ifdef __cplusplus
extern "C" {
#endif

enum { AMX_PEAK = 0, AMX_LOW_SHELF, AMX_HIGH_SHELF, AMX_LOW_PASS, AMX_HIGH_PASS };

/// RBJ Audio EQ Cookbook designs, with Q used directly for shelves (as AutoEq does).
amx_biquad amx_design_biquad(int type, double frequency, double gainDB, double q, double sampleRate);

/// Fills `out`: the biquads (at most AMX_MAX_BIQUADS), the linear gain and the crossfeed.
void amx_design_params(const double *bands, int count, double sampleRate, double gainDB,
                       int crossfeed, double crossfeedHz, double crossfeedDB, amx_params *out);

#ifdef __cplusplus
}
#endif

#endif
