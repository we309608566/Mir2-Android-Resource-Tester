# Phase 1 — Offline native client reconstruction

## Acceptance boundary

Phase 1 reproduces the classic client journey without contacting any game server:

1. Startup and local resource-directory access gate.
2. Server/zone selection, presented as a locally simulated successful connection.
3. Account registration and login, with deterministic in-memory responses.
4. Character creation and selection, with deterministic in-memory state.
5. Gate/transition sequence and entry into the real client scene.
6. Real local MAP/WIL/WIX decoding, scene composition, character animation and continuous touch-joystick movement in the Bicheng (比奇) scene.

No HTTP, WebSocket, or other server request is permitted in this phase. The simulation transport must be isolated behind the same message boundary that a future real transport can implement. Do not describe a simulated connection as a real server connection.

## Implementation direction

- Android-native Kotlin/Java only; no HTML5 wrapper.
- Treat the original MIR2 source as the behavioral reference for file formats, coordinates, animation timing, input and scene flow.
- Keep proprietary client resource files out of Git. Read them from the user's local resource directory.
- Reuse the existing WIX/WIL decoder only after validating it against original client data. MAP parsing must be evidence-based; do not assume an unverified fixed cell size.
- Separate modules by responsibility: resource access/indexing, decoders, scene renderer, input/controller, offline protocol simulator, and future network transport.
- Keep the selected launcher identity and icon assets unchanged while implementing the client.

## Delivery gates

A successful Gradle build is only a build check. Phase 1 is not accepted until an installed APK is demonstrated with screenshots/video of each flow, verified original assets (not placeholders), the gate animation, Bicheng map, and sustained user-controlled movement. Record device/API level, resource set, and any missing asset/index mappings with each verification run.

## Current baseline findings

The existing tester has an Android/Kotlin shell, a WIX/WIL reader, and an original-art login/zone UI path. However, the current login path opens a WebSocket to localhost:8080, the legacy canvas prototype draws placeholder scenes, and the manifest references a game activity that must be verified/implemented. The first code change therefore replaces the phase-1 account/character handshake with an offline simulator before expanding the renderer.
