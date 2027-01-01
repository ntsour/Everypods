# Heart rate sharing keeps the AirPods

Heart rate comes only from the device that has the AirPods. On 1 January 2027 a sound on a Mac took them during a
workout: sharing ended without a word. Two rules since then, both on the Android app that shares:

1. **Protect heart rate sharing** (on by default, `protect_heart_rate_sharing`): no device takes the AirPods by
   itself while the heart rate is shared, for a sound or for a call. The phone asks: **Release** or **Ignore**.
2. A shared heart rate that is lost for 5 s raises a warning, whatever the setting says.

## Packets

Four bytes, like the other legacy control packets. Older versions ignore them.

| Packet | Bytes | Meaning |
|---|---|---|
| `HEART_RATE_HOLD_ACTIVE` | `00 03 00 04` | The sender shares the heart rate and keeps the AirPods from you |
| `HEART_RATE_HOLD_IDLE` | `00 03 00 05` | It no longer does, or its user released them to you |
| `REQUEST_TAKE` | `00 02 00 06` | The user takes the AirPods by hand |

ACTIVE and IDLE go to each peer on a change, and again on a new link (`HeartRateHoldNotice`). A lost link means IDLE.

## The phone that shares

- It is protected from the start of sharing until it ends, including the 60 s in which a lost link may come back.
- `REQUEST_DISCONNECT` and `REQUEST_HANDOVER` are refused with `AIRPODS_CONNECTED` and the user is asked, at most
  once a minute per device, or 5 minutes after Ignore (`HeartRateHold`).
- **Release** sends IDLE to that device and lets it through for 20 s. The device asks again if it still wants the
  AirPods, so nothing is lost when its sound already ended.
- `REQUEST_TAKE` is granted, unless the phone is in a call.

## The device that wants them

- By itself (sound or call): it sends its normal request, so that the phone asks, and does **not** connect. The
  AirPods follow whichever device connects last, so a refusal works only if nobody connects. On IDLE within 60 s it
  tries again if the sound or call is still going.
- By hand (**Take AirPods**, Connect, Retry): `REQUEST_TAKE`, then it connects.

## The warning

`HeartRateLossWatch`: once per loss, not when the user released the AirPods, stopped sharing, put them in the case
or took them out of their ears. It names the device that has the AirPods and offers **Take AirPods back**, which
also restarts sharing if it ended meanwhile.

## Limits

- An older EveryPods on the other device: Mac and Windows accept the refusal, but can't take the AirPods by hand.
  Android connects anyway; then the warning shows.
- macOS and iOS move AirPods between Apple devices on their own. EveryPods can't refuse that; the warning shows.
