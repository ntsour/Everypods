# Downloads for Mac and Windows

<img src="../imgs/screenshots/mac-overview.png" width="49%" alt="EveryPods for Mac" /> <img src="../imgs/screenshots/windows-overview.png" width="49%" alt="EveryPods for Windows" />

The desktop apps move your AirPods between your computer and your Android phone.
They work together with
[EveryPods for Android](https://play.google.com/store/apps/details?id=io.automated.ventures.everypods).

| | Newest version | Needs | Guide |
| --- | --- | --- | --- |
| **Mac** | [EveryPods 1.2.0 for Mac](mac/EveryPods-mac-1.2.0.zip) | Apple silicon, macOS 13 or newer | [Mac guide](../docs/guide/mac.md) |
| **Windows** | [EveryPods 1.2.0 for Windows](windows/EveryPods-windows-1.2.0.zip) | 64-bit Windows 10 (1803) or newer, Bluetooth | [Windows guide](../docs/guide/windows.md) |

Older versions are in [`mac/`](mac) and [`windows/`](windows). See the
[changelog](../CHANGELOG.md) for what changed.

## Install

- **Mac:** unzip, move `EveryPods.app` to Applications and open it. If macOS says
  it can't check the app, open **System Settings → Privacy & Security** and click
  **Open Anyway** next to EveryPods.
- **Windows:** unzip and run `EveryPods.exe`. Keep it in a folder of your own,
  such as Documents. If SmartScreen warns about an unrecognized app, click **More
  info → Run anyway**.

Then [link your phone](../docs/guide/handover.md#set-it-up).

## Update

The apps don't update themselves. Quit EveryPods, replace the app with the newer
one and open it again.

## Check your download

Compare the file's SHA-256 with the one listed in [`mac/`](mac/README.md) or
[`windows/`](windows/README.md).

On a Mac, in Terminal:

```sh
shasum -a 256 ~/Downloads/EveryPods-mac-1.2.0.zip
```

On Windows, in PowerShell:

```powershell
Get-FileHash $HOME\Downloads\EveryPods-windows-1.2.0.zip
```

## About the source code

Only the apps are published here. The source code of the Mac and Windows apps is
in a private repository. The Android app's source code is in
[`android/`](../android).

## Support

Email [automated.ventures.apps@gmail.com](mailto:automated.ventures.apps@gmail.com).
Please don't post logs or Bluetooth addresses in public issues.
