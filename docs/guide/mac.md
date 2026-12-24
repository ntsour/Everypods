# EveryPods for Mac

EveryPods for Mac lives in the menu bar and hands the AirPods over between your
Mac, your Android phones and your other computers.

<img src="../../imgs/screenshots/mac-overview.png" width="720" alt="EveryPods for Mac, Overview tab" />

The pictures show sample devices. Switches look grey in them because the window
is in the background; they are blue when you use it.

## What you need

- A Mac with Apple silicon (M1 or newer) and macOS 13 or newer. Intel Macs
  aren't supported.
- [EveryPods for Android](android.md) on your phone.

## Install

1. Download the newest zip from [`downloads/mac`](../../downloads/mac).
2. Unzip it and move **EveryPods.app** to **Applications**.
3. Open it. The app isn't notarized by Apple, so macOS may say it can't check
   it. If so, open **System Settings → Privacy & Security**, find EveryPods near
   the bottom and click **Open Anyway**.
4. Allow what macOS asks for:

   | Permission | Why |
   | --- | --- |
   | Bluetooth | Link to your phones, and connect or release the AirPods |
   | Accessibility | Pause playback when the AirPods leave. Allow it in **Rules → Allow…** |
   | System audio recording | Notice when a paused player starts again. Nothing is recorded |

Then [link your phone](handover.md#set-it-up).

## Everyday use

Click the menu bar icon to open the window. Right-click or Control-click it for
**Open EveryPods**, **Connect AirPods**, **Release AirPods** and **Quit**. Closing
the window keeps EveryPods running.

### Overview

A map of your devices, with the AirPods on the one that has them, plus the
battery and what this Mac is playing. **Connect here** takes the AirPods and
**Release AirPods** lets them go.

### Devices

<img src="../../imgs/screenshots/mac-devices.png" width="720" alt="Devices tab" />

Your AirPods, your linked phones and computers, and **Add a peer** for new ones.
Use **Change** if EveryPods picked the wrong headphones.

### Rules

<img src="../../imgs/screenshots/mac-rules.png" width="720" alt="Rules tab" />

| Rule | What it does |
| --- | --- |
| Take over when media starts | Takes the AirPods when an app on this Mac starts playing |
| Take over when answering a call | Takes them when you answer or start a call here. Ringing doesn't count |
| Connect when the case opens | Connects them if this Mac used them last |
| Auto-set AirPods as audio device | Makes them the sound output when they connect |
| Pause playback when handing over | Pauses this Mac when they move away. Needs Accessibility |
| Hold audio until AirPods connect | Mutes the speakers and pauses until they are connected |
| Start at login | Starts EveryPods when you log in |

### Apps

<img src="../../imgs/screenshots/mac-apps.png" width="720" alt="Apps tab" />

Choose what each app can do:

- **Takes on mic:** opening the microphone takes the AirPods.
- **Takes on play:** starting to play takes the AirPods.
- **Keeps on mic:** while it uses the microphone it counts as a call, and the
  AirPods stay on this Mac.

With nothing ticked, the app never takes or keeps the AirPods. **Reset** restores
the built-in settings.

## What the Mac app doesn't do

macOS already handles listening modes, ear detection and AirPods settings: use
Control Center and System Settings. EveryPods doesn't change them. Pressing the
stem to mute a call works only in apps that support Apple's own mute.

## Update

1. Quit EveryPods from its menu bar icon.
2. Download the newest zip and replace **EveryPods.app** in Applications.
3. Open it. macOS may ask for **Open Anyway** or permissions again.

EveryPods doesn't update itself. See the [changelog](../../CHANGELOG.md) for new
versions.

## Remove

1. Turn off **Rules → Start at login** and quit EveryPods.
2. Move **EveryPods.app** to the Trash.
3. To remove the log too, delete `~/Library/Logs/EveryPodsMac.log`.

## Get help

See [Troubleshooting](troubleshooting.md). If you email us, attach the log from
**Rules → Show Log**. It contains Bluetooth addresses, so don't post it publicly.
