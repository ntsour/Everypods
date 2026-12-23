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

- "Case opened" means with the AirPods inside. Putting the first bud back also reads as a lid opening, so
  an opening doesn't count when a bud was worn since the lid last closed (within 10 minutes).
- The sheet shows at most every 30 s, because the lid signal can flicker.
- Connecting or putting them in shows nothing within 10 s of another pop-up.
- A brief drop (back within 30 s, case not opened in between) and a reconnect Android makes on its
  own while a peer uses the AirPods are not new connections.

During a call only the handover progress shows (`HoldOverlayController`), whichever pop-up is on:
at the bottom while an unlocked phone rings, at the top otherwise. See *Calls* in
[playback-hold.md](playback-hold.md). Limit: an app that rings full screen on an unlocked phone has
its buttons at the bottom, and this can't be detected.
