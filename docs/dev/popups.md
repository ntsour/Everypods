# Pop-ups (Android)

Each pop-up has one job. `utils/PopupPolicy.kt` decides; everything else reports an event to
`AirPodsService.showPopupFor()`.

| Event | Both on | Island only | Bottom sheet only |
|---|---|---|---|
| Case opened | Sheet | - | Sheet |
| Connected without a takeover | Island, unless the sheet is up | Island | - |
| Put in while connected | Island | Island | - |
| Handover to this phone | Island | Island | Sheet |
| Moved to another device | Island | Island | - |
| Any of these during a call | - | - | - |
| Playback started here, AirPods in a computer's call | Island | Island | Island |
| Playback started here, a peer shares the heart rate | Island | Island | Island |
| Taken by hand, but the holder's handover is off | Island | Island | Island |
| **Reconnect to last device** gave up | Island | Island | Island |
| A peer wants the AirPods while the heart rate is shared here | Island | Island | Island |

- "Moved to another device" waits until the AirPods' audio has left, up to 35 s: the other device can fail to connect.
- "Case opened" means with the AirPods inside. Putting the first bud back also reads as a lid opening, so
  an opening doesn't count when a bud was worn since the lid last closed (within 10 minutes).
- The sheet shows at most every 30 s, because the lid signal can flicker.
- Connecting or putting them in shows nothing within 10 s of another pop-up.
- A brief drop (back within 30 s, case not opened in between) and a reconnect Android makes on its
  own while a peer uses the AirPods are not new connections.

When a computer keeps the AirPods for its call, the island says so for 10 s and offers **Take AirPods**, at most
every 30 s: one video can start several times. A notification stays behind it. The notification is all there is
when the phone is locked, has a call of its own, or it's a call that wanted the AirPods. The island doesn't
depend on Do Not Disturb, which hid the notification on 25 Dec 2026.

The same island and notification are used when a peer shares the heart rate. On the phone that shares it, the island
asks **Release** or **Ignore**, with a notification behind it that has the same buttons
([heart-rate-hold.md](heart-rate-hold.md)).

During a call only the handover progress shows (`HoldOverlayController`), whichever pop-up is on:
at the bottom while an unlocked phone rings, at the top otherwise. See *Calls* in
[playback-hold.md](playback-hold.md). Limit: an app that rings full screen on an unlocked phone has
its buttons at the bottom, and this can't be detected.
