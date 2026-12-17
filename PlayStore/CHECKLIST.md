# Publishing Audiomaxxer on Google Play

Files: `Audiomaxxer-0.2.0-4.aab`, `icon-512.png`, `feature-1024x500.jpg`, `screenshot-1…5.jpg`,
`fgs-demo.mp4`, and the `listing-*.txt` / `release-notes.txt` texts (all in this folder).

## 1. Create the app
Play Console → **Create app**
- App name: `Audiomaxxer: System-wide EQ`
- Default language: **English (United Kingdom) – en-GB**
- App or game: **App** · Free or paid: **Free**
- Tick the Developer Program Policies and US export laws declarations → **Create app**.

## 2. Store listing (Grow users → Store presence → Main store listing)
- App name: from `listing-title.txt` · Short description: `listing-short.txt` · Full description: `listing-full.txt`
- App icon: `icon-512.png` · Feature graphic: `feature-1024x500.jpg`
- Phone screenshots: `screenshot-1.jpg` … `screenshot-5.jpg`, in that order. Leave tablet ones empty.
- **Store settings**: category **Music & Audio**; contact email (yours, it is shown publicly);
  website `https://github.com/hreinssondev/AudiomaxxerDroid`.

## 3. App content (Policy and programs → App content)
- **Privacy policy**: `https://github.com/hreinssondev/AudiomaxxerDroid/blob/main/PRIVACY.md`
- **App access**: *All or some functionality is restricted* → Add instructions:
  - Name: `Full engine`. No username or password.
  - Instructions: `No account or login. The app runs its Simple engine right away. The Full engine (exact EQ,
    crossfeed) needs a one-time grant from a computer with USB debugging: adb shell pm grant
    com.hreinsson.audiomaxxer android.permission.DUMP — then start Audiomaxxer and allow Android's
    screen-sharing prompt, which Android uses for audio playback capture. Only audio is captured; nothing is
    recorded or sent.`
- **Ads**: No ads.
- **Content rating**: start the questionnaire; category **All other app types**; answer **No** to everything
  (no violence, sexuality, language, drugs, gambling, user interaction or content sharing, location sharing,
  digital purchases, web browsing). Expect Everyone / PEGI 3.
- **Target audience**: tick **13–15, 16–17, 18 and over**; appeals to children: **No**.
- **News app**: No. **Government app**: No. **Financial features**: None. **Health**: None.
- **Advertising ID**: No (the app doesn't use it).
- **Data safety**: Does the app collect or share user data? **No.** (Audio is processed on the phone only, settings
  stay on the phone, the AutoEq download sends nothing about the user.) Then submit.
- **Foreground service permissions** (shows up after the first upload): declare both types.
  - *Media projection*: `Audiomaxxer's Full engine is a system-wide equalizer. After the user starts it and allows
    Android's capture prompt, it captures the audio other apps play (AudioPlaybackCapture), applies the user's EQ and
    plays the result, while the user is in those other apps. It runs only while the user keeps it on and stops from
    the app or its notification. If the service were deferred or interrupted, the sound of every app would stop
    being equalized, or stop, mid-playback.`
  - *Media playback*: `Plays the equalized audio continuously while the user listens in other apps (the Full engine
    plays the processed sound; the Simple engine keeps Android's equalizer effect on the apps' audio). Interrupting it
    stops or cuts the user's audio.`
  - Video link: upload `fgs-demo.mp4` to YouTube as **Unlisted** and paste the link. It shows: start → Android's
    capture prompt → the notification while music plays in another app → Stop, after which the notification is gone.

## 4. Upload and test
- **Testing → Internal testing** (optional, quickest for friends; up to 100, no review): Testers → create an email
  list → Create new release → **App signing: Use Google-generated key** (the default) → upload
  `Audiomaxxer-0.2.0-4.aab` → release notes from `release-notes.txt` → Save → Review → Roll out. Send testers the
  join link; they install from the Play Store.
- **Testing → Closed testing** (needed before production on personal accounts made after 13 Nov 2023):
  create a track → countries: all → testers: an email list or Google Group with **at least 12 people** →
  add the same release (Promote from internal, or upload the .aab) → roll out (Google reviews it, hours to days).
  Keep **12+ testers opted in for 14 days in a row**; they should open and use the app.
- After the 14 days: Dashboard → **Apply for production** (questions about the test) → once approved,
  **Production** → create release → roll out.

## Notes
- **Friends with the GitHub APK** must uninstall it before installing from Play (different signing key); their
  settings don't carry over.
- **Updates**: `./release.sh <version> "<notes>"` bumps the version and makes the GitHub release; then `./play.sh`
  builds the bundle for Play (`build/play/`). Every Play upload needs a higher versionCode.
- **Upload key**: `~/.android/audiomaxxer-upload.jks`, password in the macOS Keychain (`audiomaxxer-upload`).
  Back it up. If it is lost, Play support can register a new upload key; the app signing key stays with Google.
