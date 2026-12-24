# EveryPods for Windows

EveryPods for Windows runs in the system tray and hands the AirPods over between
your PC, your Android phones and your other computers.

<img src="../../imgs/screenshots/windows-overview.png" width="720" alt="EveryPods for Windows, Overview tab" />

The pictures show sample devices.

## What you need

- 64-bit Windows 10 version 1803 or newer, or Windows 11.
- A Bluetooth adapter.
- [EveryPods for Android](android.md) on your phone.
- Microsoft Edge WebView2 for the window. Windows 11 and up-to-date Windows 10
  already have it.

## Install

There is no installer: the app is one file.

1. Download the newest zip from [`downloads/windows`](../../downloads/windows).
2. Unzip it and keep **EveryPods.exe** in a folder of your own, such as
   Documents.
3. Run it. If SmartScreen warns about an unrecognized app, click **More info →
   Run anyway**.

Then [link your phone](handover.md#set-it-up).

## Everyday use

Click the tray icon, by the clock, to open the window. It may be under the **^**
arrow. Right-click it for **Open**, **Connect AirPods**, **Release AirPods**,
**Help** and **Quit**. Closing the window keeps EveryPods running in the tray.
The window follows the Windows light or dark setting.

### Overview

A map of your devices, with the AirPods on the one that has them, plus the
battery and what this PC is playing. **Connect here** takes the AirPods and
**Release AirPods** lets them go.

### Devices

<img src="../../imgs/screenshots/windows-devices.png" width="720" alt="Devices tab" />

Your AirPods, your linked phones and computers, and **Add a peer** for new ones.
Use **Change** if EveryPods picked the wrong headphones.

### Rules

<img src="../../imgs/screenshots/windows-rules.png" width="720" alt="Rules tab" />

| Rule | What it does |
| --- | --- |
| Take over when media starts | Takes the AirPods when an app on this PC starts playing |
| Take over when answering a call | Takes them when you answer or start a call here. Ringing doesn't count |
| Connect when the case opens | Connects them if this PC used them last |
| Auto-set AirPods as audio device | Makes them the speaker and microphone when they connect |
| Pause playback when handing over | Pauses this PC when they move away |
| Hold audio until AirPods connect | Mutes the speakers and pauses until they are connected |
| Start with Windows | Starts EveryPods when you sign in |

Windows also has:

| Action | Use it when |
| --- | --- |
| Connect AirPods microphone | An app needs the AirPods' microphone now |
| Use AirPods for sound and mic | Windows is using another speaker or microphone |
| Unmute apps | An app stays silent after a handover |
| Link to phones over Bluetooth LE (test) | You want to try the experimental link. Restart EveryPods after changing it |

### Apps

<img src="../../imgs/screenshots/windows-apps.png" width="720" alt="Apps tab" />

Choose what each app can do:

- **Takes on mic:** opening the microphone takes the AirPods.
- **Takes on play:** starting to play takes the AirPods.
- **Keeps on mic:** while it uses the microphone it counts as a call, and the
  AirPods stay on this PC.

With nothing ticked, the app never takes or keeps the AirPods. **Reset** restores
the built-in settings.

## What the Windows app doesn't do

Listening modes, ear detection, gestures and other AirPods settings are only in
the Android app. Windows uses the AirPods as a normal Bluetooth headset.

## Update

1. Right-click the tray icon and choose **Quit**.
2. Download the newest zip and replace **EveryPods.exe** in the same folder.
3. Run it. Your settings are kept.

EveryPods doesn't update itself. See the [changelog](../../CHANGELOG.md) for new
versions.

## Remove

1. Turn off **Rules → Start with Windows** and quit EveryPods.
2. Delete **EveryPods.exe**.
3. To remove settings and logs too, delete `%APPDATA%\EveryPods` and
   `%LOCALAPPDATA%\EveryPods`.

## Get help

See [Troubleshooting](troubleshooting.md). If you email us, attach the logs from
**Rules → Open traces folder**. They contain Bluetooth addresses, so don't post
them publicly.
