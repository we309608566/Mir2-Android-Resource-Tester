# Original MIR2 Client Research — Phase 1

This document records source-verified behavior. The Android renderer must not substitute a generic diamond/isometric projection or continuous free-flight movement.

## Primary source files

- [MIR2 Delphi MapUnit.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/MapUnit.pas)
- [MIR2 Delphi PlayScn.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/PlayScn.pas)
- [MIR2 Delphi Actor.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/Actor.pas)
- [MIR2 Delphi ClFunc.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/ClFunc.pas)
- [MIR2 Delphi Grobal2.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/Grobal2.pas)
- [MIR2 Delphi MShare.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/MShare.pas)
- [MIR2 Delphi ClMain.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/ClMain.pas)
- [MIR2 Delphi EDcode.pas](https://github.com/lzxsz/MIR2/blob/master/GameOfMir/Client/EDcode.pas)
- [jootm2 MapActor.mjs](https://github.com/jootm2/jootm2/blob/main/frontend/map/MapActor.mjs)
- [jootm2 ActorSprite.mjs](https://github.com/jootm2/jootm2/blob/main/frontend/actor/ActorSprite.mjs)
- [jootm2 PlayScene.mjs](https://github.com/jootm2/jootm2/blob/main/frontend/scene/PlayScene.mjs)

## Verified MAP layout and movement blocking

- The original packed MAP header is 52 bytes.
- Original `TMapInfo` is exactly 12 bytes: `wBkImg`, `wMidImg`, `wFrImg` (three little-endian 16-bit values), `btDoorIndex`, `btDoorOffset`, `btAniFrame`, `btAniTick`, `btArea`, and `btLight`.
- The file is column-major: the source seeks to `52 + (12 * mapHeight * x) + (12 * y)`. The current reader's x-then-y iteration is consistent with that layout.
- `CanMove` checks the high bit of background and foreground image values, then checks door state. The middle tile is not a movement blocker. A door tile is blocked while its door index high bit is set and the door-offset open bit is not set.
- The original client updates a 3×3 region of 40×40 logical map units (120×120 tiles) around the current 40-tile block. The Android implementation may retain a validated full-map buffer, but visible-range rendering and camera calculations must preserve the same world coordinates.

## Verified map rendering geometry and draw order

- Original constants: `UNITX=48`, `UNITY=32`, `HALFX=24`, `HALFY=16`.
- These are axis-aligned map-cell coordinates. The reference `MapActor.mjs` maps world x to screen x in 48-pixel steps and world y to screen y in 32-pixel steps. It does not use the diamond transform `(x-y)*24,(x+y)*16`.
- Background `tiles` are 2×2 large images and are drawn only when both local tile coordinates are even.
- `smtiles` are drawn at every map cell.
- Foreground objects are drawn in two stages: 48×32 objects first; then larger objects, ground events/items, and actors in increasing y-row order. This is the occlusion rule that makes tall trees, walls, gates, and characters overlap correctly.
- Normal object sprites are bottom-aligned to the 48×32 cell: `y = cellTop + 32 - imageHeight`.
- Additive/blended objects use the WIL image offsets: `x = cellLeft + px - 2`, `y = cellTop + py - 68`.
- Object library selection comes from `btArea`: area 0 uses Objects.wil; non-zero areas select the corresponding numbered object library (the Delphi `GetObjs` logic in MShare.pas).
- Door open state adds the door offset to the foreground image index. Animation frame stepping uses both `btAniFrame` and `btAniTick`; a fixed 200ms modulo alone is not equivalent.

## Verified player animation and movement

- `HUMANFRAME=600`: each human appearance occupies 600 frames.
- The Delphi human action table includes stand (start 0, 4 frames, skip 4, 200ms), walk (64, 6, skip 2, 90ms), run (128, 6, skip 2, 120ms), hit (200, 6, skip 2, 85ms), spell (392, 6, skip 2, 60ms), struck (472, 3, skip 5, 70ms), and die (536, 4, skip 4, 120ms).
- Direction frame offset is `dir * (frame + skip)`; dress body offset is `600 * dress`. Hair and weapon use their own 600-frame appearance offsets and are separate draw layers. The WIL `px/py` offsets are part of the actor anchor and cannot be discarded.
- `GetNextPosXY` uses the eight server directions and moves one logical tile. `GetNextRunXY` moves two tiles in the same direction. This is not equivalent to integrating a continuously transformed joystick vector into arbitrary fractional map coordinates.
- The Delphi scene loop advances movement on a 100ms movement tick; animation frame timing is separate. The Android joystick may continuously update intent, but should issue discrete direction/step actions and interpolate the actor between authoritative tile coordinates.

## Verified original protocol stages

- `TDefaultMessage` is a packed 12-byte structure: 32-bit `Recog` followed by four 16-bit fields (`Ident`, `Param`, `Tag`, `Series`).
- `EDcode.pas` encodes message/string payloads with the legacy 6-bit codec. `SendSocket` frames a packet as `#<sequence><encoded-data>!`; the sequence cycles 1 through 9.
- Key message IDs in `Grobal2.pas`: account login `CM_IDPASSWORD=2001`; account registration `CM_ADDNEWUSER=2002`; server selection `CM_SELECTSERVER=104`; character query `CM_QUERYCHR=100`; create character `CM_NEWCHR=101`; select character `CM_SELCHR=103`; walk `CM_WALK=3011`; run `CM_RUN=3013`.
- Key replies: `SM_PASSOK_SELECTSERVER=529`, `SM_SELECTSERVER_OK=530`, `SM_QUERYCHR=520`, `SM_NEWCHR_SUCCESS=521`, `SM_STARTPLAY=525`.
- The original client switches connection endpoint after server selection and again after `SM_STARTPLAY` to the run/game server, then sends the run-login handshake. A simulator should model these phases and state transitions even when all endpoints are local/in-memory.
- Account registration in the Delphi client sends `TUserEntry` and `TUserEntryAdd` binary structures, not merely a JSON username/password object. The phase-one simulator can simplify stored account fields, but must label that as simulated rather than claim wire-compatible registration.

## Runtime reference lab

The private resource repository has an isolated `reference-lab-run` branch. The first CI experiment completed successfully:
- Git LFS resource validation passed for the 10th-anniversary client data.
- jootm2 started with the private resources and generated `resources.json`.
- Resource index reported 88 image libraries, 705 map entries, and 780 WAV entries.
- The world loader reported map 0 at 700×700, plus map definitions, gates, NPCs, and minimap entries.
- Chromium displayed the original login screen and saved a screenshot.

The first run only verified startup/login assets. A second run is being used to drive registration, character creation, notice confirmation, and the actual gameplay map before using the browser result as a visual reference.

## Android corrections required from this research

1. Remove the guessed diamond transform and use the original 48×32 axis-aligned cell transform.
2. Draw base tiles only on even/even coordinates; draw mid tiles per cell.
3. Use y-row foreground/actor occlusion; split 48×32 foreground objects from tall foreground objects.
4. Implement original door walkability and do not let the middle layer block movement.
5. Respect area-indexed Objects libraries, door offsets, animation ticks, and WIL px/py anchors.
6. Replace fractional continuous map movement with 8-way discrete tile steps (walk 1 tile, run 2 tiles), smooth interpolation, and matching action frame timing.
7. Replace the JSON-only pretend session with a local protocol simulator that models the original message IDs, 6-bit packet codec, server-selection/character/game phases, and run-login transition. No external socket is required in phase one.
