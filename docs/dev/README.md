# Developer notes

Notes for people working on the Android app. For help using EveryPods, see the
[guides](../guide).

## Reference

How the app works, and how to build and release it.

- [EveryPods Versioning](versioning.md)
- [Android localization](localization.md)
- [EveryPods peer mesh: one protocol for every device](peer-mesh-spec.md)
- [EveryPods peer protocol v2](peer-protocol-v2.md)
- [Peer links over Bluetooth LE (GATT)](peer-ble-transport.md)
- [BT handover setup synchronization](bt-handover-sync.md)
- [Playback Hold (Android)](playback-hold.md)
- [Pop-ups (Android)](popups.md)
- [Teams mute synchronization](teams-mute-sync.md)
- [Case opening and last-holder recovery](case-connection-history.md)
- [Wi-Fi relay network recovery and permissions](relay-network-options-and-permissions.md)
- [Heart rate when AirPods are put away](heart-rate-case-storage.md)
- [Peer warning terminology](peer-warning-terminology.md)
- [Google Play Registration Pack](play-store-registration.md)

## Plans, audits and test records

Written at the time of the work and kept for background. They may not match the
current app. `<repo>`, `<worktree>` and `<local-artifacts>` stand for folders on
the author's computer, and `tmp/` paths aren't in this repository.

- [Audio capture feasibility probe](audio-capture-probe.md)
- [Reconnect device verification record](audio-reconnect-device-run.md)
- [Agent implementation plan: unified AirPods audio reconnection](audio-reconnect-implementation-plan.md)
- [A2DP migration inventory](audio-reconnect-migration-inventory.md)
- [Audio reconnect validation — in progress](audio-reconnect-validation.md)
- [Wi-Fi audio relay: product design and implementation handoff](audio-relay-product-design.md)
- [Search scrolling regression — 18 October 2026](audits/2026-10-18-search-scroll-regression.md)
- [EveryPods Android interface hierarchy — working review document](audits/2026-10-18-ui-hierarchy.md)
- [EveryPods UI consistency and search audit — 18 October 2026](audits/2026-10-18-ui-search-audit.md)
- [Implementation handoff: reliable DIRCON and automatic peer recovery](connection-hardening-implementation-handoff.md)
- [DIRCON and Bluetooth peer reliability review](connection-hardening-plan.md)
- [Connection hardening validation record](connection-hardening-validation.md)
- [Android UI design contract](design/android-ui-contract.md)
- [Audio relay UI specification](design/audio-relay-ui.md)
- [DIRCON heart-rate test on the latest normal-ID EveryPods](dircon-test.md)
- [Experimental heart rate](experimental-heart-rate.md)
- [Experimental same-phone Wahoo heart-rate prototype](experimental-wahoo-heart-rate.md)
- [Gym location automation — privacy and release checklist](gym-location-automation-release-notes.md)
- [Gym location automation — QA test plan (debug build)](gym-location-automation-test-plan.md)
- [Head Gestures overhaul](head-gestures-overhaul.md)
- [Head tracking: signals and command lifecycle audit](head-tracking-lifecycle-audit.md)
- [Heart-rate resilience: implementation and validation handoff](heart-rate-resilience-implementation-plan.md)
- [Heart-rate resilience validation — 2026-10-24](heart-rate-resilience-validation.md)
- [Heart-rate sharing and resilience](heart-rate-sharing-release.md)
- [Plan: make experimental HRM work using the verified LibrePods baseline](hrm-working-librepods-plan.md)
- [Location-triggered Gym Mode — implementation handoff](location-gym-automation-implementation-plan.md)
- [Passive acquisition recovery: design, implementation plan and validation](passive-acquisition-recovery.md)
- [Phone-to-phone links and notification updates](peer-link-notification-reliability.md)
- [Unified audio reconnection protocol](reconnect-protocol-design.md)
- [Relay latency tests](relay-latency-testing.md)
- [Removing RFCOMM peer links: design, implementation and test plan](rfcomm-removal-plan.md)
- [Revisión de traducciones: español, inglés y griego](translation-review-es-en-el.md)
- [Incoming VoIP calls: analysis and implementation plan](voip-incoming-call-analysis.md)
- [Teams incoming calls: Pixel USB observations](voip-incoming-call-teams-usb-results.md)
- [Viber incoming call: USB capture results](voip-incoming-call-viber-usb-results.md)
- [WhatsApp incoming calls: Pixel USB observations](voip-incoming-call-whatsapp-usb-results.md)
