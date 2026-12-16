//  amx_host.h — the Full engine's native half: captured audio comes in through a ring buffer, the
//  DSP engine (dsp_core) processes it, and an AAudio output stream plays it.
//
//      capture thread (Kotlin AudioRecord) ─► amx_host_push ─► ring
//      AAudio callback ─► amx_render (jitter buffer, drift-correcting resampler, EQ, crossfeed, gain)
//
//  Control calls (start, stop, params, meters) may come from any thread; they share one mutex.
//  The render path takes no lock.

#ifndef AMX_HOST_H
#define AMX_HOST_H

#include <stdint.h>

#include "dsp_core.h"

#ifdef __cplusplus
extern "C" {
#endif

/// Rate of the captured audio (AudioRecord is opened at this rate).
#define AMX_CAPTURE_RATE 48000

typedef struct amx_host amx_host;

amx_host *amx_host_create(void);
void amx_host_destroy(amx_host *h);

/// Opens and starts the output stream on the chosen output device (amx_host_set_device), else
/// where Android plays media. Returns its sample rate,
/// or a negative AAudio error. Creates the DSP engine for that rate (again if it changed).
int32_t amx_host_start(amx_host *h);
void amx_host_stop(amx_host *h);

/// 1 once the output device went away (headphones unplugged, Bluetooth connected…): call
/// stop + start again from a normal thread.
int32_t amx_host_needs_restart(amx_host *h);
int32_t amx_host_device_id(amx_host *h);

/// The output device to open next (an AudioDeviceInfo id; 0: where Android plays media). Takes
/// effect at the next start.
void amx_host_set_device(amx_host *h, int32_t deviceId);
int32_t amx_host_rate(amx_host *h);

/// Capture thread: interleaved stereo at AMX_CAPTURE_RATE.
void amx_host_push(amx_host *h, const float *interleaved, uint32_t frames);
/// The same for 16-bit samples (what Android's capture path delivers natively).
void amx_host_push16(amx_host *h, const int16_t *interleaved, uint32_t frames);

/// See amx_design.h for the band layout.
void amx_host_set_params(amx_host *h, const double *bands, int32_t count, double gainDB,
                         int32_t crossfeed, double crossfeedHz, double crossfeedDB);

/// Silence (keeps processing).
void amx_host_set_muted(amx_host *h, int32_t muted);

/// Zeroes `out` if there is no engine yet. `reset` clears the peaks after reading.
void amx_host_read_meters(amx_host *h, amx_meters *out, int32_t reset);

#ifdef __cplusplus
}
#endif

#endif
