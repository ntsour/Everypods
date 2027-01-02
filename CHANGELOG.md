# Changelog

Dates are when each version was prepared. Google Play may offer an Android
version a few days later.

## 1.3.2 · 1 January 2027 · Android

- New: while you share your heart rate, another device must ask before it takes
  the AirPods. A pop-up offers **Release** or **Ignore**, and the other device can
  still take them by hand. On by default: **Connection → Protect heart rate
  sharing**. Update EveryPods on all your devices for this.
- New: an alert when reading or sharing your heart rate stops and you didn't stop
  it: another device has the AirPods, they're out of your ears or in the case, or
  the receiver is gone. It says why and offers to go on. Option: **Warn when heart
  rate is lost**, on by default.
- Fixed: after a connection attempt that Android ended while the phone was busy,
  EveryPods could stop connecting the AirPods altogether, even after a restart.
- Fixed: when the other device took the AirPods back right after a move, the video
  went on without them. Now it stays paused and a pop-up offers **Retry**.
- The "moved to another device" pop-up shows only once the AirPods have left.
- **Reconnect to last device** says why it can't get the AirPods, for example that
  **Handover to other devices** is off on the device that has them. Update
  EveryPods on both devices for this.
- Removed Find my Case. A closed case stops the signal it relied on, so it
  couldn't find AirPods that were put away.
- **Grant required permissions** no longer asks for location. Only Gym automation
  and some phones need it, and it has its own row in Permissions.
- The privacy policy now explains how heart rate is used and shared.
- The AirPods' keys no longer go into logs, and logs already saved on the phone are
  cleaned.

## 1.3.1 · 28 December 2026 · Android

- Opening the case no longer takes the AirPods from another of your devices that
  may be using them, even when the two devices can't reach each other.
- A notification when your phone loses its pairing with another of your devices,
  and Home names the device and opens Bluetooth settings.

## 1.3.0 · 26 December 2026 · Android, Mac, Windows

Android:

- New: the listening mode can change by time of day, in **Controls → ANC profiles**.
- Each pop-up has one job: the large one when you open the case, the small one
  when the AirPods connect or move. They stay clear of the call buttons.
- New: a pop-up says when a call's sound isn't on the AirPods, and how to move it.
- New: a pop-up says when a call on your computer keeps the AirPods, with a
  **Take AirPods** button.
- A warning when the phone's settings stop EveryPods in the background.
- The AirPods connect when you open the case even if another device is offline.
- Fixed the microphone staying muted after a call that ended muted.
- Fixed gesture and mute tones also playing on the phone's speaker.
- Fixed open screens showing old AirPods settings after a reconnect.
- Heart rate sharing with Wahoo is no longer marked experimental.
- Removed the battery widget. The listening mode widget stays.
- Head gestures are no longer offered for AirPods 3, which don't support them.

Mac:

- A video you start in Chrome brings the AirPods back even if another tab is
  making sound.
- Alert sounds no longer take the AirPods.
- Music no longer stays open after EveryPods pauses a player.

Windows:

- A ringing Teams call no longer takes the AirPods. Answering it does.

## 1.2.1 · 23 December 2026 · Android

- Fixed a crash when a connection pop-up appeared on Android 13.
- Fixed a crash when the app restarted without the Bluetooth permission.

## 1.2.0 · 22 December 2026 · Android, Mac, Windows

- App calls, such as Teams and WhatsApp, move the AirPods when you answer, not
  while they ring.
- Your other devices learn about calls and moves right away.
- Handovers no longer bounce back to the phone that just let go.
- Playback hold keeps media paused more reliably while the AirPods connect.
- The Mac and Windows apps now share the Android version number.

## 1.1.0 · 19 December 2026 · Android

- New: EveryPods for [Mac and Windows](downloads) (published as 0.1.0).
- Gym Mode turns on as you arrive at a saved gym, not minutes later.
- Heart rate keeps running when you take a bud out for a moment.
- Clear warnings when a Mac or phone needs to be paired again.
- More reliable links between your devices.

## 1.0.9 · 6 December 2026 · Android

- Caller announcements for phone and app calls.
- Optional playback hold keeps music off the speaker while the AirPods connect.
- AirPods left in a closed case are no longer grabbed.
- Lid, ear and battery state on Xiaomi and HyperOS phones.
- Links between devices over Bluetooth LE.
- ChatGPT voice action for stem presses and head gestures.

## 1.0.8 · November 2026 · Android

- Sound moves to the AirPods right away when they connect during playback.
- One ongoing notification with status and battery.

## 1.0.6 · November 2026 · Android

- Gym Mode responds faster at saved locations.
- Better default head gesture settings for new installations.

## 1.0.5 · November 2026 · Android

- Heart rate monitoring and sharing with AirPods Pro 3.
- Gym automation at saved locations, and workout timers.
- Wi-Fi playback between Android devices.
- Head gesture speed and direction settings.
