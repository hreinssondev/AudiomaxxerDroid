# Audiomaxxer for Android: privacy policy

*Last updated: 22 December 2026*

Audiomaxxer collects no data. It has no accounts, analytics, ads or tracking, and sends nothing
about you anywhere.

- **Audio** from other apps is processed on your phone, in real time, and played straight back
  through your EQ. It is never recorded, stored or sent.
- **Microphone permission and the screen-recording prompt:** Android asks for these because the Full
  engine uses Android's playback capture to receive the sound other apps play. Audiomaxxer never
  uses the microphone and never captures the screen; only the apps' audio passes through it, and
  only while it is on.
- **DUMP permission** (optional, granted from a computer with `adb`): lets Audiomaxxer read which
  apps are playing audio, so it can apply the EQ to them. This stays on your phone.
- **Installed apps:** used only to show app names in the Engine screen (for example, apps that don't
  allow their sound to be captured). This stays on your phone.
- **Notifications:** Android shows a notification while Audiomaxxer is processing sound.
- **Your settings** (EQs and setups) are stored only on your phone. If Android backup is on, Android
  may include them in your own Google backup.
- **Log:** a small file on your phone notes when the EQ starts, stops or is interrupted, the name of the
  output in use, and the phone's model and Android version. It helps find out why the EQ stopped. It is
  never sent anywhere.
- **AutoEq:** when you use AutoEq, the app downloads the headphone list and corrections from
  GitHub (`raw.githubusercontent.com`). As with any web request, GitHub sees your IP address;
  see [GitHub's privacy statement](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement).
  Nothing about you is sent with it.

Questions: [open an issue](https://github.com/hreinssondev/AudiomaxxerDroid/issues).
