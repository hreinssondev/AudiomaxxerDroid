# Audiomaxxer for Android

A system-wide equalizer for Android: the Android version of
[Audiomaxxer](https://github.com/hreinssondev/Audiomaxxer) (iPhone). Same EQs, same setups
per output, same DSP code.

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
distortion guard, import of Equalizer APO / AutoEq `ParametricEQ.txt` text, and a *How to use* page (⋯ menu).

**Setups per output.** Each output (phone speaker, wired, Bluetooth, USB) keeps its own setups,
and whenever an output is used, the last setup used on it loads. A new output starts on **Default**
(flat, everything off: nothing applied). Changing anything leaves saved setups as they are: the
change goes into the output's **Last used**, shown with the setup it started from, e.g.
*Last used (2 edit)*; when it sounds the same as a saved setup again, that setup is checked
instead. *Save setup for <output>* saves the settings in use as a new setup; *Setups* lists the
output's setups (tap to load, long-press to rename or delete), then the other outputs' setups and
*Last used*: tap one to use it on the output in use (a saved setup is copied there, a Last used
becomes its Last used; the other output keeps its own). ⋯ → *Saved Setups* shows every
output's. A new install starts with the parametric EQ on. Groups and saved EQs from 0.1.0, and
0.2.0's setups, move over by themselves.

**Change Output.** Tap the status line: with the Full engine, pick the output it plays on (phone
speaker, headphones, Bluetooth, USB) while Audiomaxxer keeps processing; connecting a new output
follows Android again. *Other device…* opens Android's output switcher (Android 14+). The same menu
has the engine and *Stop Audiomaxxer*.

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

Releases: `./release.sh <version> "<notes>"` publishes the APK on GitHub (signed with this Mac's debug key);
`./play.sh` builds the App Bundle for Google Play, signed with the upload key (`~/.android/audiomaxxer-upload.jks`,
password in the macOS Keychain). Store listing, graphics and the Play Console checklist: `PlayStore/`.
Privacy policy: [PRIVACY.md](PRIVACY.md).

## Layout

- `app/src/main/cpp`: `dsp_core.c/h` (unchanged from iOS; its jitter buffer follows bursts from
  the capture, with fades at start and dropout), filter design, the ring
  buffer, the AAudio output host and JNI.
- `app/src/main/java/.../dsp`: models, setups per output, curves, AutoEq, distortion guard, pre-made setups.
- `app/src/main/java/.../audio`: the two engines, session tracking, outputs, the
  foreground service.
- `app/src/main/java/.../ui`: Compose UI and the app model.

## License

MIT
