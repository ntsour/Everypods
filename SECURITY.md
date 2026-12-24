# Security policy

This covers EveryPods for Android, Mac and Windows.

## Report a vulnerability

Please don't disclose a suspected vulnerability in a public issue. Email
[automated.ventures.apps@gmail.com](mailto:automated.ventures.apps@gmail.com)
with:

- the app (Android, Mac or Windows), its version and the system version;
- the AirPods model and the feature involved;
- steps to reproduce and what you expected;
- logs or a proof of concept, with Bluetooth addresses, tokens, contacts and
  other personal information removed.

We acknowledge reports when practical, investigate what we can reproduce, and
coordinate a fix before public disclosure when appropriate.

Never send signing keys, passwords, API keys or private device data.

## Supported versions

Fixes go into the newest version of each app. Update before reporting, if you
can. The desktop apps don't update themselves: see [downloads](downloads).

## Download safely

Get the Android app from
[Google Play](https://play.google.com/store/apps/details?id=io.automated.ventures.everypods)
and the desktop apps from [downloads](downloads), where you can
[check the file's SHA-256](downloads/README.md#check-your-download).

## For maintainers

Signing keys and passwords must never be committed. Build Play bundles locally
with the release key unless the `play-release` environment's secrets and its
`main`-only rule have been verified.
