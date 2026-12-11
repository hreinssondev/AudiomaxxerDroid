# Audiomaxxer for Android

A system-wide equalizer for Android: the Android version of
[Audiomaxxer](https://github.com/hreinssondev/Audiomaxxer) (iPhone). Same EQs, same groups,
same DSP code.

## Download

Newest APK: <https://github.com/hreinssondev/AudiomaxxerDroid/releases/latest/download/Audiomaxxer.apk>

Open it on the phone and allow installing from that app when Android asks
(Play Protect may say the app is unknown: **More details → Install anyway**). Android 10 or newer.
New versions install over older ones and keep the settings.

## Two engines

| | **Full** (default) | **Simple** |
|---|---|---|
| How | Captures what apps play (playback capture), runs it through Audiomaxxer's own DSP (the iOS app's `dsp_core.c`), plays the result, and mutes the apps' own sound | Android's built-in DynamicsProcessing effect on each app's audio session |
| EQ | Exact biquads, as on iOS | 96-band approximation of the same curve |
| Crossfeed | Yes (BS2B default / popular / relax) | No |
| Distortion guard | Yes, as on iOS | Approximate (a compressor on the bass) |
| Latency | ~0.1–0.3 s | None |
| Setup | One-time ADB commands (below) | None |

Without the setup the app runs the Simple engine and says how to enable Full.
Apps that forbid capture (some DRM'd players) are not muted, so they play without
EQ in Full mode; the Engine sheet lists them.

### Full engine setup (once)

Enable USB debugging on the phone, connect it, then:

```sh
adb shell pm grant com.hreinsson.audiomaxxer android.permission.DUMP   # find the apps' audio sessions
adb shell appops set com.hreinsson.audiomaxxer PROJECT_MEDIA allow     # optional: skip the capture prompt
```

Both survive reboots; they are lost on uninstall.

## Features

Like the iPhone app: parametric EQ on a draggable graph (up to 16 bands, pinch for Q),
10/32-band graphic EQ, AutoEq (8,000+ headphones), crossfeed, gain ±24 dB with the
distortion guard, saved EQs per kind, groups that follow outputs (Bluetooth, USB, wired),
Pre-made 1, and import of Equalizer APO / AutoEq `ParametricEQ.txt` text.

## Build

Requirements: JDK 17 or newer (Android Studio's bundled one works), Android SDK (platform 37.2, build-tools 37, NDK 28.2, CMake 3.22.1).

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew assembleRelease  # app/build/outputs/apk/release/app-release.apk (3 MB, to share)
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew testDebugUnitTest # model, AutoEq, guard and dump-parser tests
tests/native/run.sh                                                 # DSP tests on the Mac (cc)
adb install -r -g app/build/outputs/apk/debug/app-debug.apk         # -g also grants DUMP
```

Ship a new version (bumps the version, tests, builds, tags and publishes the GitHub release):

```sh
./release.sh 0.1.2 "What changed"
```

Diagnostics while the Full engine runs: `adb logcat -s amx amx.full amx.sessions`.

## Layout

- `app/src/main/cpp`: `dsp_core.c/h` (unchanged from iOS), filter design, the ring
  buffer, the AAudio output host and JNI.
- `app/src/main/java/.../dsp`: models, curves, AutoEq, distortion guard, presets.
- `app/src/main/java/.../audio`: the two engines, session tracking, outputs, the
  foreground service.
- `app/src/main/java/.../ui`: Compose UI and the app model.

## License

MIT
