# Heart rate sharing keeps the AirPods

Heart rate comes only from the device that has the AirPods. On 1 January 2027 a sound on a Mac took them during a
workout: sharing ended without a word. Two rules since then, both on the Android app that shares:

1. **Protect heart rate sharing** (on by default, `protect_heart_rate_sharing`): no device takes the AirPods by
   itself while the heart rate is shared, for a sound or for a call. The phone asks: **Release** or **Ignore**.
2. **Warn when heart rate is lost** (on by default, `warn_heart_rate_lost`): any loss the user didn't ask for raises
   an alert, for reading and for sharing.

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
- After a release the AirPods can stay or come back: the phone's own Android redials them when they joined it less
  than about 30-40 s before. 20 s after the release the phone checks, reopens its link and reads on, or warns.
- A computer that says HELLO again on a live link has forgotten the state, so it is repeated (`onSessionRenewed`).
- `REQUEST_TAKE` is granted, unless the phone is in a call.

## The device that wants them

- By itself (sound or call): it sends its normal request, so that the phone asks, and does **not** connect. The
  AirPods follow whichever device connects last, so a refusal works only if nobody connects. On IDLE within 60 s it
  tries again if the sound or call is still going.
- By hand (**Take AirPods**, Connect, Retry): `REQUEST_TAKE`, then it connects.

## The warning

Nikos, 1 January 2027: it is about losing the heart rate in general, whatever the reason.

| Cause | When |
|---|---|
| Another device has the AirPods | 5 s without readings |
| Out of the ears, or no readings | 5 s without readings |
| In the case | At once; sharing ends then |
| Sharing interrupted | 10 s with a failed transport, or after the receiver left |
| EveryPods restarted | At the next start, if sharing was on (not after a phone restart) |
| The session ended with an error | At once |

Once per loss (`HeartRateLossWatch`, `HeartRateSendingWatch`). No alert when the user stopped it, tapped Release, or
left the heart rate screen while only reading, nor for a one-time spoken reading or Gym Mode's own stop. The alert
offers **Take AirPods back** or **Start again**, which also restarts a session that ended. The heart rate screen shows
the same as a card, also with the option off. TICKR sharing has no receiver count, so a receiver that leaves isn't seen.

## Limits

- An older EveryPods on the other device: Mac and Windows accept the refusal, but can't take the AirPods by hand.
  Android connects anyway; then the warning shows.
- macOS and iOS move AirPods between Apple devices on their own. EveryPods can't refuse that; the warning shows.
