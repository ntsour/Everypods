# EveryPods for Android

The Android app controls the AirPods and coordinates handover with your other
devices. It needs Android 13 or newer, and no root.

## Get started

1. Install [EveryPods from Google Play](https://play.google.com/store/apps/details?id=io.automated.ventures.everypods).
2. Pair the AirPods in Android's Bluetooth settings. With the buds in the case
   and the lid open, hold the button on the case until the light flashes white.
3. Open EveryPods and grant the permissions it asks for.
4. Wait for the home screen to show your AirPods and their battery.

If you use more than one phone, or a computer, continue with
[Handover](handover.md).

## Home screen

<img src="../../imgs/screenshots/android-home.png" width="280" alt="EveryPods home screen" />

The top shows the battery of each bud and the case. The case level appears when
at least one bud is in the case. Below it you switch the listening mode, then
open one of six sections:

| Section | What's in it |
| --- | --- |
| **Controls** | Stem presses, listening mode cycle, head gestures, call controls |
| **Audio** | Volume, conversation awareness, adaptive audio, microphone |
| **Connection** | Handover, your other devices, automatic connection, ear detection |
| **Smart features** | Gym Mode, heart rate, spoken notifications, Find my Case, sleep timer |
| **App settings** | Widget, pop-ups, permissions |
| **Help** | Email support, privacy policy, app and AirPods versions |

The search button finds any setting by name. Settings your AirPods don't support
are hidden or marked as unavailable.

## Stem presses

<img src="../../imgs/screenshots/android-stem-controls.png" width="280" alt="Stem actions" />

In **Controls**, pick **Left** or **Right**, then choose an action for single,
double, triple and long press:

- play or pause, next track, previous track
- listening mode, or a pause and transparency toggle
- digital assistant, Google voice command or ChatGPT voice
- Gym Mode on or off
- read the heart rate aloud

Android doesn't let ChatGPT voice start over the lock screen, so unlock the
phone first.

## Head gestures

<img src="../../imgs/screenshots/android-head-gestures.png" width="280" alt="Head gestures" />

Turn on **Head gestures** in **Controls**. They are off at first. You can then
nod to answer a call or shake to decline it, and give nod, shake and tilt their
own actions for music. You can adjust speed and direction and test the gestures
in the app.

**Shake to stop spoken announcements** stops speech while it's playing. Calls
always take priority.

## Calls

- Answer, mute and hang up with a stem press, or answer and decline with your
  head.
- **Announce callers** says who is calling, also for apps such as WhatsApp.
- Mute stays in sync with Teams when notification access is allowed.
- **Connection** decides whether the AirPods connect when a phone call rings, or
  when you answer a call in Teams, WhatsApp, Viber or a similar app.

## Gym Mode

<img src="../../imgs/screenshots/android-smart-features.png" width="280" alt="Smart features with Gym Mode" /> <img src="../../imgs/screenshots/android-gym-timer.png" width="280" alt="Gym timer" />

Gym Mode swaps in a second set of stem and head controls for workouts. **Gym
Timer** has a countdown, a stopwatch and HIIT intervals, with optional spoken
announcements.

**Gym automation** turns Gym Mode on when you arrive at a saved gym with the
AirPods connected, and can turn it off when you leave. It needs precise location
set to **Allow all the time**. Your gym locations stay on the phone.

## Heart rate (experimental)

<img src="../../imgs/screenshots/android-heart-rate.png" width="280" alt="Heart rate on the home screen" />

Heart rate needs AirPods Pro 3, worn and connected to this phone. Open **Smart
features → Heart rate** and press **Start**. To share it, choose one of:

- **Bluetooth sensor · Another device:** a watch, bike computer or app on
  another device finds the phone as a heart rate sensor.
- **Wahoo on this phone · TICKR:** sends it to the Wahoo app on the same phone.

This is a fitness feature, not a medical device.

## Wi-Fi playback

Wi-Fi playback sends sound from one Android device to another, which plays it
through its AirPods. The AirPods don't have to switch.

1. Install EveryPods on both Android devices and connect them to the same Wi-Fi,
   or to one device's hotspot.
2. In **Connection**, choose **Add connection → Wi-Fi relay** and pick the other
   device. Check that both show the same code.
3. Choose **Play through** the other device, and allow audio capture when
   Android asks.

It works best for music: video sound may be delayed. Some apps don't allow their
audio to be captured. The Mac and Windows apps don't support Wi-Fi playback.

## Spoken notifications

In **Smart features → Notification Announcements**, turn on **Announce
notifications**, then choose the apps, the voice, quiet hours, and whether to
read the title only or the full text. Speech uses Android's own voice unless you
add your own ElevenLabs API key.

## Find my Case

**Smart features → Find my Case** shows whether you are getting closer to the
AirPods, based on their Bluetooth signal. Open the case briefly if it isn't
found. It gives a rough distance, not a direction or a location on a map.

## Widgets and Quick Settings

- Two home screen widgets: battery and listening mode.
- Two Quick Settings tiles: listening mode and Gym Mode.

## Permissions

| Permission | Why |
| --- | --- |
| Bluetooth / Nearby devices | Find the AirPods and talk to them |
| Notifications | Show the battery and connection status |
| Phone | Detect and control calls |
| Location | Some phones need it to deliver Bluetooth scans. Gym automation uses it to detect arrival |
| Notification access | Read notifications aloud and keep Teams mute in sync |
| Display over other apps | Show the connection pop-ups |
| Local network, microphone | Wi-Fi playback only |
| Background activity | Keep handover working while the app is closed |

You can refuse any permission you don't need. The feature that uses it won't
work.
