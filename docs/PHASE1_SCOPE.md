# Phase 1 — Offline native client reconstruction

## Acceptance boundary

Phase 1 reproduces the classic client journey without contacting any game server:

1. Startup and local resource-directory access gate.
2. Server/zone selection, presented as a locally simulated successful connection.
3. Account registration and login, with deterministic in-memory responses.
4. Character creation and selection, with deterministic in-memory state.
5. Gate/transition sequence and entry into the real client scene.
6. Real local MAP/WIL/WIX decoding, scene composition, character animation and continuous touch-joystick movement in the Bicheng (比奇) scene. The joystick must support eight directions, walking at a lower deflection and running at an outer-ring deflection, with animation and movement speed synchronized.

No HTTP, WebSocket, or other server request is permitted in this phase. The simulation transport must be isolated behind the same message boundary that a future real transport can implement. Do not describe a simulated connection as a real server connection.

## Implementation direction

- Android-native Kotlin/Java only; no HTML5 wrapper.
- Treat the original MIR2 source as the behavioral reference for file formats, coordinates, animation timing, input and scene flow.
- Keep proprietary client resource files out of Git. Read them from the user's local resource directory.
- The gameplay viewport must be edge-to-edge and fill the usable screen. Preserve the original tile/map coordinate system and aspect ratio; compute the visible map region and camera follow rather than stretching a static map bitmap.
- Prevent black/empty gaps during normal play by drawing enough neighboring map tiles around the viewport and clamping camera movement correctly at map boundaries. Where the true map boundary is visible, use the original client’s boundary/scene behavior rather than inventing out-of-map terrain.
- Implement a touch joystick with an inner walking zone and outer running zone, eight-direction input, smooth continuous movement, release-to-stop, and direction/action-frame synchronization.
- Reuse the existing WIX/WIL decoder only after validating it against original client data. MAP parsing must be evidence-based; do not assume an unverified fixed cell size.
- Separate modules by responsibility: resource access/indexing, decoders, scene renderer, input/controller, offline protocol simulator, and future network transport.
- Keep the selected launcher identity and icon assets unchanged while implementing the client.

## Delivery gates

A successful Gradle build is only a build check. Phase 1 is not accepted until an installed APK is demonstrated with screenshots/video of each flow, verified original assets (not placeholders), the gate animation, Bicheng map, and sustained user-controlled movement. Verify both walk and run in all eight directions, camera following, edge-to-edge map coverage with no unintended black gaps, and correct behavior at map boundaries. Record device/API level, screen dimensions/aspect ratio, resource set, and any missing asset/index mappings with each verification run.

## Current baseline findings

The existing tester has an Android/Kotlin shell, a WIX/WIL reader, and an original-art login/zone UI path. However, the current login path opens a WebSocket to localhost:8080, the legacy canvas prototype draws placeholder scenes, and the manifest references a game activity that must be verified/implemented. The first code change therefore replaces the phase-1 account/character handshake with an offline simulator before expanding the renderer. Renderer work must follow the original MIR2 source's map coordinate, tile ordering, camera, and movement rules; improve the Android implementation where needed without substituting a stretched background or placeholder map.
