# EveryPods for Android

The Android app controls the AirPods and coordinates handover with your other
devices. It needs Android 13 or newer. It never needs root.

## What your phone supports

| Your phone | What works |
| --- | --- |
| Android 17 or newer, any maker | **Full control:** everything your AirPods support |
| Google Pixel, OnePlus or OPPO with Android 16 | **Full control.** On a Pixel, install the latest updates first |
| Other phones with Android 13 to 16 | **Basic mode** |

Basic mode has battery levels and alerts, handover, automatic connection, spoken
notifications and callers, Wi-Fi playback, Find my Case and the sleep timer. Stem
and head controls, listening modes, the equalizer, ear detection, heart rate and
Gym Mode controls need full control. The app marks settings your phone can't use.

The limit comes from a Bluetooth bug in older Android versions, not from
EveryPods. The [full feature table](../../README.md#all-features) also shows what
each AirPods model offers.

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
| **Audio** | Equalizer, volume, conversation awareness, adaptive audio, microphone |
| **Connection** | Handover, your other devices, automatic connection, ear detection |
| **Smart features** | Gym Mode, heart rate, spoken notifications, Find my Case, sleep timer |
| **App settings** | Language, pop-ups, permissions |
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

Nod, shake or tilt your head to control music, calls and workouts. Head gestures
need AirPods 4, 5, Pro 2 or Pro 3. New installs start with them on; if you updated
from an older version, check the switch in **Controls**.

| | Nod | Shake | Tilt |
| --- | --- | --- | --- |
| Music | Next track | Play or pause | Nothing |
| Call ringing | Answer | Decline | Nothing |
| During a call | Mute or unmute | Nothing | Nothing |
| Gym Mode | Start or stop the timer | Play or pause | Nothing |

These are the settings on a new install. You can change all of them, and add a
gesture to hang up. For each gesture you can also set:

- how far you need to move, and how many times
- how fast the movement must be, and how straight
- the pause before the next gesture
- separate values for Gym Mode, so exercise doesn't set them off

Use the test in the app to try your settings. Actions are paused while you test.

**Shake to stop spoken announcements** stops speech while it's playing. Calls
always take priority.

## Calls

- Answer, mute and hang up with a stem press, or answer and decline with your
  head.
- **Announce callers** says who is calling, also for apps such as WhatsApp.
- Mute and unmute works in phone calls and in Teams, WhatsApp and Viber. It stays
  in sync with Teams when notification access is allowed.
- While you're muted, a beep every 15 seconds reminds you.
- **Connection** decides whether the AirPods connect when a phone call rings, or
  when you answer a call in Teams, WhatsApp, Viber or a similar app.

## Sound

Open **Audio → Equalizer** and choose **Custom** to set bass, mid and treble. It
needs AirPods Pro 2 (USB-C) or Pro 3. **Audio** also has Personalized Volume,
adaptive audio and conversation awareness, on models that support them.

To change the listening mode by time of day, open **Controls → ANC profiles**. Add a
profile with a start time, an end time and a mode, then turn on **Auto-ANC
profiles**. The mode is set when the profile starts, and when the AirPods connect
during that time. You can still change it by hand; your choice stays until the next
profile starts or the AirPods reconnect.

## Automatic connection

In **Connection**, choose when this phone takes the AirPods: when the case opens
if it was the last device to use them, when you start playing something, when a
call rings, or when you answer a call in an app.

## Gym Mode

<img src="../../imgs/screenshots/android-smart-features.png" width="280" alt="Smart features with Gym Mode" /> <img src="../../imgs/screenshots/android-gym-timer.png" width="280" alt="Gym timer" />

Gym Mode swaps in a second set of stem and head controls for workouts. **Gym
Timer** has a countdown, a stopwatch and HIIT intervals, with optional spoken
announcements.

**Gym automation** turns Gym Mode on when you arrive at a saved gym with the
AirPods connected, and can turn it off when you leave. It needs precise location
set to **Allow all the time**. Your gym locations stay on the phone.

## Heart rate

<img src="../../imgs/screenshots/android-heart-rate.png" width="280" alt="Heart rate on the home screen" />

Heart rate needs AirPods Pro 3, worn and connected to this phone. Open **Smart
features → Heart rate** and press **Start**. To share it, choose one of:

- **Bluetooth sensor · Another device:** a watch, bike computer or app on
  another device finds the phone as a heart rate sensor.
- **Wahoo on this phone · TICKR:** sends it to the Wahoo app on the same phone,
  where it appears as a TICKR sensor.

Turn on **Automatically share with Gym mode** to start sharing with each workout,
or give a stem press or head gesture the action that reads your heart rate aloud.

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

It follows your own AirPods: once they have connected to this phone, EveryPods
recognizes them by the key they gave it, and ignores other AirPods nearby. If
several of your AirPods use this phone, it follows the last pair that connected.
Before that first connection, tap **These are mine** on yours in the list. That
remembers the model, so another pair of the same model can still be confused with
yours.

The same screen can also:

- **Adjust distances to this phone**: measure once with the open case beside it.
- **Find the direction**: turn slowly all the way round, and an arrow shows where
  the signal was strongest. It is a hint, not an exact direction.
- **Play a sound on the AirPods**, when they are out of the case and connected.
- Show when they were **last heard** and, if you turn it on, where. That helps with
  a closed case, which sends no signal the app can recognize.

## Widget and Quick Settings

- A home screen widget for the listening mode.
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
