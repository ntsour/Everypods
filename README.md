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
  <img src="https://img.shields.io/badge/Root-not%20needed-02DBA8?style=flat-square&labelColor=0B0B0B" alt="No root needed" />
  <img src="https://img.shields.io/badge/Android-13%2B-02DBA8?style=flat-square&labelColor=0B0B0B" alt="Android 13 or newer" />
  <img src="https://img.shields.io/badge/macOS-13%2B%20Apple%20silicon-02DBA8?style=flat-square&labelColor=0B0B0B" alt="macOS 13 or newer, Apple silicon" />
  <img src="https://img.shields.io/badge/Windows-10%201803%2B-02DBA8?style=flat-square&labelColor=0B0B0B" alt="Windows 10 1803 or newer" />
  <img src="https://img.shields.io/badge/Android%20app-GPLv3-02DBA8?style=flat-square&labelColor=0B0B0B" alt="Android app licensed under GPLv3" />
</p>

# EveryPods

**More than AirPods do on an iPhone. On Android, with no root.**

Control music, calls and workouts with your head. Mute Teams or WhatsApp from
the stem. See and share your heart rate. Move your AirPods between Android, Mac
and Windows. No account and no ads.

| | Android | Mac | Windows |
| --- | --- | --- | --- |
| What it does | Controls the AirPods and hands them over | Hands them over | Hands them over |
| Get it | [Google Play](https://play.google.com/store/apps/details?id=io.automated.ventures.everypods) | [`downloads/mac`](./downloads/mac) | [`downloads/windows`](./downloads/windows) |
| Needs | Android 13 or newer, no root. [Full control](#which-android-phones-work) needs a supported phone | Apple silicon, macOS 13 or newer | 64-bit Windows 10 (1803) or newer, Bluetooth |
| Guide | [Android guide](./docs/guide/android.md) | [Mac guide](./docs/guide/mac.md) | [Windows guide](./docs/guide/windows.md) |
| Source code | In this repository, GPLv3 | Not published | Not published |

## On your Android phone

<p align="center">
  <img src="./imgs/screenshots/android-home.png" width="24%" alt="Home screen with battery and listening modes" />
  <img src="./imgs/screenshots/android-stem-controls.png" width="24%" alt="Stem press actions for each bud" />
  <img src="./imgs/screenshots/android-head-gestures.png" width="24%" alt="Head gesture settings" />
  <img src="./imgs/screenshots/android-gym-timer.png" width="24%" alt="Gym timer" />
</p>

- **Head gestures you design:** nod, shake or tilt to control music, calls and
  gym timers. Pick the action for each one, tune how much movement it needs, and
  use separate settings for the gym.
- **Calls, including Teams, WhatsApp and Viber:** answer, decline, mute, unmute
  and hang up from the AirPods. Mute stays in sync with Teams, and a beep reminds
  you when you're still muted.
- **Heart rate from AirPods Pro 3:** see it live, hear it on request, and share it
  as a standard Bluetooth sensor or with the Wahoo app.
- **Gym Mode:** its own stem and head controls, a countdown, stopwatch and HIIT
  timer, and an automatic start when you arrive at your gym.
- **Spoken notifications:** hear messages and who is calling, from the apps you
  choose, in Android's voice or an ElevenLabs voice.
- **Your sound:** noise cancellation, transparency, adaptive audio, a schedule that
  switches between them by time of day, and a three-band equalizer.
- **Wi-Fi playback:** play one phone's sound through AirPods connected to another.

[See every feature](#all-features), or read the
[Android guide](./docs/guide/android.md).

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

## Which Android phones work

EveryPods never needs root. How much it can control depends on the Bluetooth
software in your phone:

| | Full control | Basic mode |
| --- | --- | --- |
| **Phones** | Any phone with Android 17 or newer; Google Pixel, OnePlus and OPPO with Android 16 | Other phones with Android 13 to 16 |
| **What you get** | Every feature your AirPods support | Handover, battery, spoken notifications, Wi-Fi playback and more |
| **Root** | Not needed | Not needed |

Older Android versions have a
[Bluetooth bug](https://www.androidauthority.com/android-bug-breaking-airpods-app-3623860/)
that blocks commands to the AirPods. Android 17 fixes it for all phones. On a
Pixel with Android 16, install the latest updates: the fix came with QPR3. When
your phone gets the fix, the rest of the features become available.

## All features

★ goes beyond what Apple offers for AirPods on an iPhone, as far as we know.

| Feature | Full control | Basic mode | AirPods |
| --- | :-: | :-: | --- |
| **Controls** | | | |
| ★ Nod, shake and tilt for music, calls and gym, with adjustable sensitivity | ✓ | | 4, 5, Pro 2, Pro 3 |
| ★ Different actions on each bud for single, double, triple and long press | ✓ | | 4 (ANC), 5, Pro 2, Pro 3 |
| Digital assistant, Google voice command or ★ ChatGPT voice from the stem | ✓ | | 4 (ANC), 5, Pro 2, Pro 3 |
| **Calls** | | | |
| Answer, decline, mute and hang up: phone, Teams, WhatsApp, Viber | ✓ | | 4, 5, Pro 2, Pro 3 |
| Spoken caller name | ✓ | ✓ | All |
| **Gym and health** | | | |
| ★ Gym Mode with its own controls and timers | ✓ | | 4, 5, Pro 2, Pro 3 |
| ★ Gym Mode starts when you arrive at your gym | ✓ | | 4, 5, Pro 2, Pro 3 |
| Live heart rate, ★ spoken on request | ✓ | | Pro 3 |
| ★ Heart rate shared as a Bluetooth sensor, or with Wahoo | ✓ | | Pro 3 |
| **Sound** | | | |
| Noise cancellation and transparency | ✓ | | 4 (ANC), 5, all Pro |
| ★ Listening mode that changes by time of day | ✓ | | 4 (ANC), 5, all Pro |
| Adaptive audio and conversation awareness | ✓ | | 4 (ANC), 5, Pro 2, Pro 3 |
| Personalized Volume | ✓ | | 4, 5, Pro 2, Pro 3 |
| Three-band equalizer | ✓ | | Pro 2 (USB-C), Pro 3 |
| ★ Wi-Fi playback through another phone's AirPods | ✓ | ✓ | All |
| **Connection** | | | |
| ★ Handover between Android, Mac and Windows | ✓ | ✓ | All |
| Connect to the last device used when the case opens | ✓ | ✓ | All |
| Connect when you play something or get a call | ✓ | ✓ | All |
| Hold playback until the AirPods connect, so it doesn't start on the speaker | ✓ | ✓ | All |
| Pause when you take a bud out | ✓ | | All |
| Pause when you fall asleep | ✓ | | 4, 5, Pro 2, Pro 3 |
| **Everyday** | | | |
| Spoken notifications from the apps you choose, ★ with ElevenLabs voices | ✓ | ✓ | All |
| Battery for each bud and the case, ★ with spoken low-battery alerts | ✓ | ✓ | All |
| Find my Case and sleep timer | ✓ | ✓ | All |

The table lists what the app offers for each model. AirPods Pro 2 are the main
tested model, and not every phone and model has been tested. AirPods firmware can
also make a difference.

### How that compares

| | EveryPods on Android | AirPods on iPhone | Typical earbuds |
| --- | --- | --- | --- |
| Head gestures | Music, calls and gym. You choose the actions and sensitivity | [Calls, messages and notifications](https://support.apple.com/guide/airpods/use-controls-and-gestures-with-your-airpods-devb2c431317/web) | On some models, mostly for calls |
| Moves between | Android, Mac and Windows | Apple devices | Often two devices at a time |
| Heart rate | On screen, spoken, or sent to any standard Bluetooth receiver | [Fitness apps and compatible gym equipment](https://support.apple.com/guide/airpods/dev1b40fb47d) | Rare |
| Gym Mode | Own controls, timers and automatic start | No | Rare |
| Equalizer | Three bands | [Three bands, with iOS 27](https://www.macrumors.com/guide/ios-27-airpods/) | Common |

Some things still need an Apple device, such as Find My and AirPods firmware
updates.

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
