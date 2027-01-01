# EveryPods Privacy Policy

**Last updated: January 1, 2027**

EveryPods is an Android app for compatible AirPods controls, with companion apps
for Mac and Windows. It is designed to keep its settings and connection state on
your device. This policy explains the
data the app handles and the limited circumstances in which data leaves your
device.

## Data handled on your device

EveryPods stores Bluetooth device identifiers and connection state, feature
preferences, local diagnostic information, and—if you configure it—an optional
ElevenLabs API key and text-to-speech preference. This information is stored
locally on your Android device so the app can work.

EveryPods does not include advertising or analytics SDKs, and it does not sell
your personal data.

## Location and Gym automation

EveryPods can access precise and approximate location with your permission.
Location permission can also be used for Bluetooth discovery of nearby devices.
The optional Gym automation uses precise location to detect when you arrive at
or leave places you choose, so it can start or stop Gym Mode and its configured
actions. If you enable it and grant background location, this detection works
even when the app is closed or not in use. EveryPods uses Android and Google
Play services location and geofencing for this feature, including an occasional
current-location check to restore the correct state after a restart or reconnection.

Your saved gym names, locations and radii, and a small record of the current
visit state are stored on your device. EveryPods does not send your saved gym
coordinates or location history to its developer. You can disable Gym automation,
delete saved locations, or revoke location permissions in Android settings;
clearing app storage or uninstalling removes the locally stored data.

If you open the optional map picker, map tiles are requested from OpenStreetMap.
The tile provider receives your device IP address and the map area viewed, from
which an approximate location may be inferred. The selected point is stored on
your device and is not sent as a selection to the tile provider.

## Heart rate

Heart rate is optional and needs AirPods that measure it, such as AirPods Pro 3.
When you start it, or when Gym Mode starts it for you, EveryPods reads your
heart rate from the AirPods over Bluetooth and shows it on your device. It is a
fitness feature, not a medical one. EveryPods keeps only the current reading, in
memory; it does not save a heart rate history or send readings to its developer.

Your heart rate leaves the app only through features you use:

- If you turn on Bluetooth sharing, your device acts as a heart rate sensor, and
  nearby devices or apps that connect to it can receive the readings.
- If you turn on Wahoo sharing, readings go to the Wahoo app on the same phone,
  which handles them under its own privacy policy.
- During Wi-Fi playback, the device whose AirPods you wear sends readings to the
  linked device the sound comes from, so it can show them.
- If you have your heart rate read aloud and have set up ElevenLabs, the spoken
  text, including the reading, is sent to ElevenLabs as described below.

You can stop heart rate or its sharing at any time in the app.

## Optional cloud text-to-speech

EveryPods includes an optional ElevenLabs text-to-speech engine for notification
and battery announcements. This feature is off unless you select ElevenLabs and
enter an API key that you control.

When enabled, the announcement text, selected voice and language settings, and
your API key are transmitted directly to ElevenLabs over HTTPS so it can
generate speech. EveryPods does not operate a proxy and does not receive a copy
of that information. ElevenLabs processes that data under its own terms and
privacy policy.

If you do not enable ElevenLabs, announcements use Android system
text-to-speech and are not sent to ElevenLabs. You can remove an API key at any
time in the app settings.

## EveryPods for Mac and Windows

The Mac and Windows apps store your AirPods and linked devices (names and
Bluetooth identifiers), your settings, the names of apps that have used sound or
the microphone, and diagnostic logs on your computer. They exchange connection,
playback and call status, and battery levels, with the devices you link, over
Bluetooth. They notice that an app is playing or using the microphone, but do not
record sound.

The apps do not send this information to the developer or to any online service.
On Windows, "Send traces to peers" sends diagnostic logs to your own linked
devices when you choose it. Help and support links open in your browser or email
app.

You can delete this data by removing the app and its files, as described in the
Mac and Windows guides.

## Permissions

EveryPods asks Android for permissions only to provide the features you choose
to use. These can include Bluetooth discovery and connection, notifications,
foreground connected-device operation, optional call controls, notification
announcements, accessibility-based camera controls, overlays, startup after a
restart, and battery-optimization exclusions. Android shows and manages these
permissions.

## Your choices and data deletion

You can change EveryPods settings, revoke permissions, remove an optional API
key, or stop using a feature at any time. You can delete locally stored app data
by clearing EveryPods storage in Android Settings or by uninstalling the app.

## Support and external links

When you choose a support or repository link, EveryPods opens your selected
email or browser app. Information you send through those services is handled by
the relevant provider. Do not post Bluetooth addresses, API keys, or diagnostic
logs containing personal information in public issue trackers.

## Contact

For privacy questions, contact **automated.ventures.apps@gmail.com**.

EveryPods is an independent open-source project and is not affiliated with or
endorsed by Apple. AirPods is a trademark of Apple Inc.
