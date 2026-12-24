# Contributing to EveryPods

Thanks for helping. This repository has the Android app's source code, the help
pages, and the Mac and Windows apps as downloads.

## Report a problem or suggest a feature

[Open an issue](https://github.com/ntsour/Everypods/issues/new/choose) for
Android, Mac or Windows. Remove Bluetooth addresses, account details, API keys
and logs first. If a log is needed, email it to
[automated.ventures.apps@gmail.com](mailto:automated.ventures.apps@gmail.com).

For a security problem, follow [SECURITY.md](SECURITY.md) instead.

## Change the Android app

1. Open an issue before starting a large change, so the scope is clear.
2. Keep the change focused, and keep the GPLv3 notices in existing files.
3. Run the tests and a debug build:

   ```sh
   cd android
   ./gradlew :app:testDebugUnitTest :app:assembleDebug
   ```

4. In the pull request, give the phone, Android version, AirPods model and what
   you tested when you change Bluetooth or device behavior.

Don't commit `local.properties`, signing keys, APK or AAB files, device logs,
Bluetooth addresses or credentials.

A change that adds analytics, a network service or collection of personal data
must also update [PRIVACY.md](PRIVACY.md) and explain why.

Design notes, protocols and test records are in [docs/dev](docs/dev). To add or
fix a translation, see [docs/dev/localization.md](docs/dev/localization.md).

## Change the help or images

User guides are in [docs/guide](docs/guide), and the web help page is
[docs/help/index.html](docs/help/index.html). Screenshots are in
[imgs/screenshots](imgs/screenshots): use sample device names, with no personal
data.

## Mac and Windows apps

Their source code is private, so pull requests can't change them. Issues are
welcome.
