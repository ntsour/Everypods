# EveryPods peer mesh: one protocol for every device

Status: agreed, 2026-11-21. Nothing here is implemented yet. It replaces the
mix of rules in `peer-protocol-v2.md`, `bt-handover-sync.md`, the legacy
4-byte handover path and the Windows/Mac special cases with one set of rules.

## Principle

**Every EveryPods app is an equal peer.** Android's existing
peer behaviour is the reference: where clients differ today, Windows and Mac
change to match Android, not the other way round.

**Every EveryPods app is an equal peer.** Android, Windows and Mac run the same
protocol, follow the same rules and expose the same handover settings. A user
should be able to predict what happens from the settings alone, without
knowing which kind of device is involved.

Devices may differ only in *how* they carry out a step (how they connect,
release or detect a call), because their operating systems allow different
things. Those differences are announced as **capabilities** in the protocol
and change timing, never the rules. No code may branch on "is this a phone"
or "is this a computer".

## What changes, in one table

| Topic | Today | Spec |
|---|---|---|
| Who dials | Computers dial phones; phones never dial computers; computers can't link to each other | Every peer listens and dials; one link per pair |
| Protocol | Phones: v2 + legacy. Windows: legacy + part of v2. Mac: legacy | v2 (extended here) on every peer; legacy only for old builds |
| Explicit takeover | Legacy 4-byte packets; Windows connects without waiting; phones wait only for computers | One handshake for all: request, grant, release, connect |
| Who can refuse | Android: call veto. Windows: call veto + 3 s guard + its own rules | Android's call veto + 3 s guard on every holder |
| Case-open (passive) booking | Phones only; Windows only respects bookings | Any peer can book |
| What a peer knows | Windows: "here / somewhere else" | Every peer knows which peer holds the AirPods |
| Settings | Different per app | Same handover settings on every app |

## 1. Links

### 1.1 Endpoint

All peers listen on the **v2 RFCOMM service**
`97ce0b4d-8e2f-4a6d-b6cd-d69d362e75ac` (EPH2 framing, `peer-protocol-v2.md`).
The temporary computer-only service `fc163292-…` (branch
`feat/computer-peer-link`) is dropped in favour of this one.

Peers keep listening on the legacy service `1abbb9a4-…` and the setup service
`de51a5b3-…` only as described in §6 (setup) and §8 (compatibility).

### 1.2 One link per pair

- Every peer dials every configured peer it has no ready link with, with
  backoff (1.5 s doubling to 15 s), and accepts incoming links from configured
  peers.
- If two links come up between the same pair, both ends keep the one with the
  lexicographically smallest `(initiatorId, connectionId)` from HELLO and close
  the other (the existing v2 rule). The Bluetooth address is not used.
- The peer with the smaller `installationId` dials first; the other waits 3 s
  before its first dial, then dials anyway (so a peer that never dials, such
  as an Android build with #96, is still reached), so races are rare. Each
  peer remembers every peer's `installationId` from HELLO by Bluetooth
  address; with no remembered id it dials without waiting.
- While the legacy link is still in use (§8), it follows the same rules. Two
  legacy links between the same pair: keep the one dialled by the peer with
  the smaller `installationId` when both ids are known, otherwise keep the one
  that came up first and close the newer.
- No rule depends on what kind of device a peer is.
- A peer that cannot listen (capability `no-listen`, §3) is dialled by the
  others and never expected to accept.

### 1.3 Liveness

HELLO, SNAPSHOT, PING/PONG and their timings are unchanged: PING every 10 s,
close after two missed responses, READY only after a matching PONG and an
accepted snapshot. Every peer, phone or computer, runs the same heartbeat.
A peer also sends a SNAPSHOT at once when a call starts or ends on it, or when
it gains or loses the AirPods. A peer that receives a snapshot older than the
one it has skips it.

## 2. State every peer publishes

SNAPSHOT is unchanged: `headsetId`, `ownership` (`held`/`released`/`unknown`),
`audioUse` (`idle`/`media`/`call`/`unknown`), `lastOwnerId`, `acquisition`.

Each peer works out "who holds the AirPods" from the fresh snapshots of all
peers plus its own state. A peer whose snapshot is stale or missing counts as
`unknown`, never as `released`.

Every peer keeps a table *peer → (ownership, audioUse, freshness)* and shows
the holder's name in its UI ("AirPods: on Pixel 10"), not "on Android" or
"somewhere else".

## 3. Capabilities

HELLO `capabilities` gains these entries. They describe the device, not its
type. Each is optional; a peer omits what it cannot do.

| Capability | Meaning | Android | Windows | Mac |
|---|---|---|---|---|
| `acquire-v2` | Speaks the unified handshake (§4) | yes | yes | yes |
| `force-release` | Can drop its own audio link at will, and confirm when it is down | no (no BLUETOOTH_PRIVILEGED) | yes (KS disconnect, link drop) | yes (IOBluetooth close) |
| `call-detect` | Can tell reliably that it is in a call | yes (telephony + VoIP) | partly (Teams/WASAPI) | partly (per-process audio) |
| `media-detect` | Can tell that it started media playback | yes | yes (GSMTC) | yes |
| `no-listen` | Cannot accept incoming peer links | — | — | — |

Capabilities only change **timing** (§4.4) and what a peer can report. They
never change who wins.

## 4. Taking the AirPods: one handshake

### 4.1 Intents

Every attempt to take the AirPods carries an intent, in priority order:

| Intent | Raised when | Example |
|---|---|---|
| `call` | A phone call rings here, or a VoIP call is answered or started here | Phone rings; Teams call joined on the PC |
| `manual` | The user explicitly asks this device to take them | Tray / menu-bar "Take AirPods", in-app connect button |
| `media` | Media playback starts on this device | Play in Spotify, YouTube in a browser |
| `passive` | Case opened / buds out, and this device is the one that should reconnect | Case-open last-holder auto-connect |

### 4.2 Messages

The existing ACQUIRE_* messages carry every intent (explicit takeovers
included), so there is one path instead of two:

1. **Requester → every ready peer:** `ACQUIRE_REQUEST` with the new `intent`
   field (§7).
2. **Each peer → requester:** `ACQUIRE_GRANT` or `ACQUIRE_DENY` (reasons as
   today, plus `CALL_ACTIVE`, §7). A non-holder grants unless it
   is itself mid-acquisition (`BUSY`).
3. **Requester → every granter:** `ACQUIRE_START`; granters answer
   `ACQUIRE_START_ACK`. For non-passive intents the **holder starts releasing
   when it sends START_ACK**.
4. **Holder:** releases the AirPods (§4.4), then publishes a SNAPSHOT with
   `ownership: released`. That snapshot is the release confirmation.
5. **Requester:** connects (§4.4), then publishes `ownership: held`.

The legacy `REQUEST_DISCONNECT` / `AIRPODS_DISCONNECTED` / `AIRPODS_CONNECTED`
packets are no longer used between peers that both speak `acquire-v2`.

### 4.3 Who wins: the grant rules

Only the **holder's** decision matters for whether the AirPods move. Every
holder applies Android's existing rules, plus one guard, in this order:

1. Not holding the AirPods: grant (a non-holder never blocks).
2. `passive` intent: deny `HELD`. Passive reconnect never takes the AirPods
   from a device that has them.
3. Holder is in a call (any call it can detect: phone, VoIP, Teams) or a phone
   call is ringing there: deny `CALL_ACTIVE`, for every intent. This is Android's call veto;
   it is always on and has no setting. The holder also tells every peer it
   still has the AirPods. The requester must take that `AIRPODS_CONNECTED` as a
   refusal and not connect, unless the user pressed Connect or Retry. "Released"
   from a peer that wasn't the holder says nothing about the holder.
   A VoIP call that only rings is not a call for this rule, nor in `audioUse`:
   it rings on every device at once, and the one that asks is the one where it
   was answered. (Decided 22 December 2026.)
   Android's call audio mode alone is not proof of an answer: Viber opens it for
   a moment while ringing. It counts right after a ring ends, or after 3 s.
4. Heart rate is shared from the holder and *Protect heart rate sharing* is on:
   deny `HEART_RATE`, except for `manual`; the holder asks its user
   ([heart-rate-hold.md](heart-rate-hold.md)).
5. `call` intent: grant.
6. `media` intent less than **3 s** after the holder took the AirPods itself:
   deny `BUSY` (ping-pong guard, added 2026-11-21).
7. Otherwise grant: whoever asks wins.

With **Handover with other devices** off on the holder, every request is dropped. Since 2 January 2027 the holder
answers `HANDOVER_OFF` (`00 06 00 02`), and a device whose user asked by hand says so. Its attempt goes on, and if it
gives up without that answer it says that too. Older versions ignore the packet. Mac and Windows have no such switch
and don't show the answer.

There is no "let the AirPods move when" setting. The idle / playing media /
on a call switches that exist in the Android code are not shown in the app and
are not used.

On the **requester** side, an intent is raised only if the matching "Take the
AirPods when" setting (§5) is on. `manual` is always allowed.

Ties: two requesters at once → the holder grants the first request it
receives; between two non-holders the existing v2 membership/digest rules
already prevent double grants.

### 4.4 How each side acts (where capabilities matter)

**Holder releasing**
- With `force-release`: drop the audio link (let it close on its own first,
  for up to 4.5 s, then force it), then publish `released`.
- Without `force-release`: stop sending audio (pause local playback for
  `media` intents) and publish `released` at once: the device cannot do more,
  and the AirPods switch when the requester connects.

**Requester connecting**
- Wait for the holder's `released` snapshot, up to a deadline set by the
  holder's capabilities: 6 s if it has `force-release`, 0 s if not.
- Then connect, retrying up to 5 times back to back.
- If there is no holder (all fresh snapshots `released`), connect at once.
- If the holder's state is `unknown` (link down), connect at once for `call`
  and `manual`, after 2 s for `media`, and not at all for `passive`
  (`reconnect-protocol-design.md`, offline rule).

These numbers come from measurements on 2026-11-21 (PC link closes in
3.4–3.6 s; phone pages that land during teardown stall for 30 s).

### 4.5 After a handover

- The new holder publishes `held` with `audioUse`.
- The old holder, if it has the setting on, pauses or mutes what is still
  playing locally (Windows "Pause PC audio when the AirPods leave" generalises
  to every peer, §5).
- Any peer that sees the AirPods appear on itself outside a handshake
  (the AirPods' own switching, manual Bluetooth connect) publishes `held`
  immediately; peers treat that as a completed handover.

## 5. Settings: the same on every app

Every app shows the same handover settings, with the same names, defaults and
meaning, and applies them through the rules above. Settings stay local to
each device (as `bt-handover-sync.md` already specifies); they are not
synchronised.

| Setting | Meaning | Default | Android today | Windows today | Mac today |
|---|---|---|---|---|---|
| **Handover with other devices** | Master switch: take part in the mesh | on | `cross_device_enabled` | always on | always on |
| **Take the AirPods when this device:** | | | | | |
| … receives a phone call | Raise `call` intent when a phone call rings | on | `takeover_when_ringing_call` | n/a | n/a |
| … answers a VoIP call | Raise `call` intent when a VoIP call is answered or started; its ring moves nothing | on (an update inherits the phone-call choice) | `takeover_when_voip_answered` | `takeoncall` | `takeOnCall` |
| … starts playing media | Raise `media` intent | on | `takeover_when_media_start` | always (no switch) | `autoTake` |
| **Auto-connect on case open (last device)** | Raise `passive` intent if this device held them last | on | `lid_open_last_holder_autoconnect` | none | none |
| **Pause audio here when the AirPods leave** | §4.5 | on | none (Android pauses via the OS) | `pauseOnRelease` | Accessibility media pause |
| **Make the AirPods the audio output when they connect** | Route audio to them on connect | on | OS does it | `autoRoute` | OS does it |
| **Start with the system** | Launch at login | on | n/a (service) | Start with Windows | Launch at login |

Notes:
- Call protection is not a setting (§4.3 rule 3).
- `takeover_when_idle`, `takeover_when_music`, `takeover_when_call` and
  `takeover_when_disconnected` stay unused.
- Settings that only make sense on one OS (Android ear detection, Windows
  audio routing) stay per-app; they are not part of the handover rules.

## 6. Setup and membership

- Adding a peer uses the existing setup exchange (`bt-handover-sync.md`,
  service `de51a5b3-…`) between **any** two peers. Every app serves it and
  can start it, so a PC can add a Mac, a Mac a PC, a phone a PC, and so on.
- Adding on one device creates the entry on the other; removing on either
  removes both (as today between phones).
- Bluetooth pairing remains the trust boundary; an unpaired device cannot
  set up or link.
- Each app's UI says "Add device", lists devices by name with a type icon,
  and shows the same status for each: linked / not linked / holds the AirPods.

## 7. Wire changes to v2

All additions are gated on the `acquire-v2` capability; peers without it get
today's messages unchanged (v2 objects reject unknown fields).

- `ACQUIRE_REQUEST`: add `"intent": "call|manual|media|passive"`. Missing is
  only legal from peers without `acquire-v2` and means `passive`.
- `ACQUIRE_DENY.reason`: add `CALL_ACTIVE` (and `POLICY`, reserved; no rule
  emits it).
- HELLO: unknown capability names are ignored, not rejected. Older Android
  builds and the current Windows client reject them, so `acquire-v2` is only
  advertised once every client tolerates unknown names.
- Grant validity stays 5 s; for non-passive intents the holder's release
  starts at START_ACK, so the grant cannot expire mid-release.
- No new message types.

## 8. Compatibility

- A peer without `acquire-v2` (older Android builds, today's Windows/Mac
  clients) keeps the legacy path: requester sends `REQUEST_DISCONNECT`, holder
  releases and replies `AIRPODS_DISCONNECTED`. New peers apply the same grant
  rules (§4.3) to a legacy request, treating it as `media`, and use the same
  release confirmation timing.
- The phone-only special cases are removed once every client speaks
  `acquire-v2`: `ComputerReleaseGate` (wait only for computers), "never dial a
  computer peer" (#96), `WINDOWS_AUDIO_ACTIVE/IDLE`.

## 9. Work per client

**Android**
- Listen and dial every peer, computers included (undo #96 behind
  `acquire-v2`).
- Route explicit takeovers (media start, ringing, manual) through
  `PassiveAcquisitionCoordinator` with an intent, instead of the legacy
  packets; rename it accordingly.
- Apply the grant rules (§4.3): the existing call veto plus the 3 s guard.
- Replace `ComputerReleaseGate` with the capability-based wait (§4.4).
- Show the holder's name.

**Windows**
- Listen on the v2 service; accept and dial phones and computers (fold
  `feat/computer-peer-link` into the v2 mesh instead of a separate service).
- Replace the legacy handover in `HandoverController` with the handshake;
  become a full requester (book for `passive`, `media`, `call`, `manual`).
- Apply the same grant rules as Android (§4.3): keep the call veto, keep the
  3 s guard only for media requests, drop any other refusal; add the missing
  "Take the AirPods when" settings to the tray.
- Serve and start the setup exchange with any peer.

**Mac**
- Implement v2 (EPH2, HELLO/SNAPSHOT/PING, ACQUIRE_*) with the same rules;
  listen and dial; multiple peers instead of one phone.
- Same settings as above in the menu bar.

**Shared**
- One conformance test suite: recorded message sequences and expected
  decisions for each rule in §4.3, run by all three clients (Kotlin unit
  tests, Windows `peer_v2_tests`, a Swift test target).

## 10. Order of work

1. Agree this spec.
2. Wire changes (§7) and grant rules (§4.3) on Android, with tests, keeping
   the legacy path for old peers.
3. Windows: v2 listener, handshake, settings. Test Windows ↔ Android, then
   Windows ↔ Windows.
4. Mac: v2 client to the same spec. Test against both.
5. Remove the phone-only special cases (§8) once all three ship `acquire-v2`.

## Decisions (2026-11-21)

1. ~~"Let the AirPods move when playing media" setting~~ — dropped: there is
   no such setting; whoever asks wins unless the holder is in a call (§4.3).
2. Settings stay **per device**; they are not synchronised.
3. When the holder is unreachable, a `media` request waits **2 s** and then
   connects anyway.
