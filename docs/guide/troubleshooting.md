# Troubleshooting

## Android

### The AirPods connect, but controls are missing

Check the AirPods model first: [some models offer fewer controls](../../README.md#all-features).
If yours should have them, close the case for a few seconds, open it and
reconnect.

Then check your phone. Before Android 17, only Google Pixel, OnePlus and OPPO phones
with Android 16 have full control. Others run in
[basic mode](android.md#what-your-phone-supports) until they get Android 17. Root
isn't needed and doesn't change this.

### The battery or case level is missing

The case reports its level only when a bud is inside. If nothing appears, allow
**Location** in **App settings → Permissions**, because some phones need it for
Bluetooth scans.

### Handover or controls stop when the app is closed

Some phones, Xiaomi among them, stop background apps. In Android's settings, let
EveryPods run in the background without battery restrictions, then open the app
once.

### Stem presses or head gestures do nothing

- Check the action for that bud in **Controls**. In Gym Mode, the Gym controls
  apply instead.
- Head gestures need **Head gestures** turned on. Use the test in the app to see
  whether it detects them.
- ChatGPT voice can't start while the phone is locked.

### Heart rate shows no reading

It needs AirPods Pro 3, connected to this phone and worn snugly. Press **Stop**,
adjust the fit and press **Start** again.

### Wi-Fi playback won't start

Both devices need EveryPods open, the same Wi-Fi or hotspot, and the **Local
network** permission where Android has it. Some guest and office networks block
devices from reaching each other: use a hotspot instead.

## Handover

### A device shows "Offline" or "Not linked"

1. Check that Bluetooth is on and both devices are close.
2. Open EveryPods on the phone and check **Connection → Handover to other
   devices** is on.
3. Turn Bluetooth off and on, on the computer.

### A device needs pairing again

The two devices lost their Bluetooth pairing. Remove it **on both**, pair them
again and accept every request, sometimes two in a row. The Windows app shows
this as "Not linked".

### The phone isn't found

Pair it with the computer in the system's Bluetooth settings first. Then keep
EveryPods open on the phone and click **Look again** on the computer.

### The AirPods don't move when I press play

- Check **Take over when media starts** on a computer, or **Starting media
  playback** on Android.
- On a computer, check the app has **Takes on play** in **Apps**.
- If another device is in a call, the AirPods stay there on purpose.
- Right after a handover, wait a few seconds and try again.

### The AirPods move when I don't want them to

Turn off the rule that moves them, or untick that app in **Apps** on the
computer.

## Mac and Windows

### The app won't open

- **Mac:** open **System Settings → Privacy & Security** and click **Open
  Anyway**. The app needs Apple silicon.
- **Windows:** click **More info → Run anyway** in SmartScreen.

### The Windows window is empty

Install the [WebView2 Runtime](https://go.microsoft.com/fwlink/p/?LinkId=2124703)
from Microsoft, then open the window again.

### The AirPods won't connect, or there's no sound

1. Take them out of the case, and check no other device is in a call with them.
2. Choose them as the sound output, or turn on **Auto-set AirPods as audio
   device**.
3. If it keeps failing, remove the AirPods from the computer's Bluetooth settings
   and pair them again. On a Mac, restart first if removing them fails.

### An app stays silent on Windows

Use **Rules → Unmute apps**.

## Send us a log

| Device | Where |
| --- | --- |
| Android | The Play version has no log screen. Use **Help → Email Support** and describe the problem |
| Mac | **Rules → Show Log** |
| Windows | **Rules → Open traces folder** |

Email it to
[automated.ventures.apps@gmail.com](mailto:automated.ventures.apps@gmail.com)
with the time of the problem and what you expected. Logs contain Bluetooth
addresses, so don't post them in public issues.
