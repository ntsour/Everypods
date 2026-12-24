<p align="center">
  <img src="./imgs/banner.png" alt="EveryPods: your AirPods, on every device. Android, Mac and Windows." width="100%" />
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=io.automated.ventures.everypods"><b>Get it on Google Play</b></a> ·
  <a href="./downloads/mac"><b>Download for Mac</b></a> ·
  <a href="./downloads/windows"><b>Download for Windows</b></a> ·
  <a href="./docs/guide"><b>Help and guides</b></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-13%2B-02DBA8?style=flat-square&labelColor=0B0B0B" alt="Android 13 or newer" />
  <img src="https://img.shields.io/badge/macOS-13%2B%20Apple%20silicon-02DBA8?style=flat-square&labelColor=0B0B0B" alt="macOS 13 or newer, Apple silicon" />
  <img src="https://img.shields.io/badge/Windows-10%201803%2B-02DBA8?style=flat-square&labelColor=0B0B0B" alt="Windows 10 1803 or newer" />
  <img src="https://img.shields.io/badge/Android%20app-GPLv3-02DBA8?style=flat-square&labelColor=0B0B0B" alt="Android app licensed under GPLv3" />
</p>

# EveryPods

EveryPods gives AirPods the controls they lack on Android, and moves them
between your Android phones, Mac and Windows PC for you. No root, no account,
no ads.

| | Android | Mac | Windows |
| --- | --- | --- | --- |
| What it does | Controls the AirPods and hands them over | Hands them over | Hands them over |
| Get it | [Google Play](https://play.google.com/store/apps/details?id=io.automated.ventures.everypods) | [`downloads/mac`](./downloads/mac) | [`downloads/windows`](./downloads/windows) |
| Needs | Android 13 or newer | Apple silicon, macOS 13 or newer | 64-bit Windows 10 (1803) or newer, Bluetooth |
| Guide | [Android guide](./docs/guide/android.md) | [Mac guide](./docs/guide/mac.md) | [Windows guide](./docs/guide/windows.md) |
| Source code | In this repository, GPLv3 | Not published | Not published |

## On your Android phone

<p align="center">
  <img src="./imgs/screenshots/android-home.png" width="24%" alt="Home screen with battery and listening modes" />
  <img src="./imgs/screenshots/android-stem-controls.png" width="24%" alt="Stem press actions for each bud" />
  <img src="./imgs/screenshots/android-head-gestures.png" width="24%" alt="Head gesture settings" />
  <img src="./imgs/screenshots/android-gym-timer.png" width="24%" alt="Gym timer" />
</p>

- **Listening modes:** noise cancellation, transparency, adaptive and off, from
  the app, a widget or Quick Settings.
- **Stem and head controls:** choose what each press does on each bud, and nod,
  shake or tilt your head to control music and calls.
- **Calls:** answer, decline, mute and hang up from the AirPods, and hear who is
  calling. Works with phone calls, Teams, WhatsApp and Viber.
- **Battery and ear detection:** levels for each bud and the case, low-battery
  announcements, and playback that pauses when you take a bud out.
- **Gym Mode:** separate controls for workouts, timers, and optional automatic
  start at your saved gyms.
- **Heart rate (experimental):** with AirPods Pro 3, shown or spoken, and shared
  with workout apps if you want.
- **Wi-Fi playback:** play sound from one Android device through AirPods
  connected to another.
- **Spoken notifications:** read aloud by Android's voice or ElevenLabs.

## Between your devices

<p align="center">
  <img src="./imgs/screenshots/mac-overview.png" width="49%" alt="EveryPods for Mac showing which device has the AirPods" />
  <img src="./imgs/screenshots/windows-overview.png" width="49%" alt="EveryPods for Windows showing which device has the AirPods" />
</p>

- Start a video on the computer, and the AirPods come over from the phone.
- Start music or take a call on the phone, and they go back.
- During a call on the computer they stay there, and the phones are told not to
  take them.
- See which device has the AirPods, and choose which apps can take them.

[Set up handover](./docs/guide/handover.md) takes a few minutes for each pair of
devices.

## Which AirPods work

AirPods Pro 2 are the main tested model. What you can control depends on the
AirPods model and firmware, the Android version and the phone maker.

| Model | Handover and battery | Listening modes | Head gestures | Stem actions | Heart rate |
| --- | :-: | :-: | :-: | :-: | :-: |
| AirPods 1 and 2 | ✓ | | | | |
| AirPods 3, AirPods 4 | ✓ | | ✓ | | |
| AirPods 4 (ANC), AirPods 5 | ✓ | ✓ | ✓ | ✓ | |
| AirPods Pro 1 | ✓ | ✓ | | | |
| AirPods Pro 2 | ✓ | ✓ | ✓ | ✓ | |
| AirPods Pro 3 | ✓ | ✓ | ✓ | ✓ | ✓ |

The table lists what the app offers for each model. Not every model has been
tested on real hardware.

## Help

- [All guides](./docs/guide): Android, Mac, Windows and handover
- [Troubleshooting](./docs/guide/troubleshooting.md) and [FAQ](./docs/guide/faq.md)
- [What changed in each version](./CHANGELOG.md)
- Email [automated.ventures.apps@gmail.com](mailto:automated.ventures.apps@gmail.com)
  or [open an issue](https://github.com/ntsour/Everypods/issues/new/choose).
  Please don't post logs or Bluetooth addresses in public issues.

## Build the Android app

You need Java 21, Android SDK 37 and NDK 30.0.14904198.

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

See [CONTRIBUTING.md](./CONTRIBUTING.md) to propose a change and
[docs/dev](./docs/dev) for design notes. The Mac and Windows apps can't be
built from this repository.

## Privacy and security

EveryPods has no ads or analytics. Read the
[privacy policy](https://ntsour.github.io/Everypods/privacy/), and report
vulnerabilities privately as described in [SECURITY.md](./SECURITY.md).

## License and credits

The Android app is released under the [GNU GPL v3.0](./LICENSE). It is derived
in part from [LibrePods](https://github.com/librepods-org/librepods); see
[NOTICE](./NOTICE) and [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).

EveryPods is an independent project, not affiliated with or endorsed by Apple.
AirPods, Mac and macOS are trademarks of Apple Inc. Android is a trademark of
Google LLC. Windows is a trademark of Microsoft Corporation.
