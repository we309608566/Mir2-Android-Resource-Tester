# Mir2 Android Native Port — Technical Reference

This document records the verified porting baseline from the open-source jootm2 client and its HANDOFF.md. It is a working engineering note, not a claim that every historical Mir2 server uses this protocol.

## 1. Source-of-truth hierarchy

1. **Current target protocol:** jootm2 `frontend/net/Connection.mjs` + `HANDOFF.md` §7 + its Java `GameService`. This is the protocol the Android client must speak when connecting to jootm2.
2. **Rendering and game semantics:** jootm2's current ES-module Canvas client, cross-checked against the original Delphi client routines cited in HANDOFF.md §12 (not the retired PixiJS copy).
3. **Historical/alternate protocol research:** Delphi MIR2 sources and Crystal. These are useful to understand original binary packet layouts and client behavior, but must not be mixed into the jootm2 JSON protocol.
4. **Runtime assets:** user's own 10th Anniversary client resource folder. Do not commit proprietary WIL/WIX/MAP/WAV assets into this source repository.

## 2. jootm2 client/server message contract

Transport: WebSocket at `/ws`, UTF-8 JSON text frames. Each message has a `type` field and message-specific fields.

### Client → server

- Account/character: `register`, `login{username,password}`, `listCharacters`, `createCharacter{name,sex,hair,job}`, `deleteCharacter{name}`, `enterGame{name}`, `noticeOk{name}`, `logout`
- World: `move{dir}`, `say{text}`, `attack{targetId}`, `castMagic{magicId,targetX,targetY,targetId}`, `ping`
- NPC/items: `npcTalk{npcId}`, `npcSelect{npcId,value}`, `buyItem{npcId,index,count}`, `sellItem{npcId,makeIndex}`, `pickup{itemId}`, `useItem{makeIndex}`, `takeOnItem{makeIndex,slot}`, `takeOffItem{slot,makeIndex}`, `drop{makeIndex,x,y}`, `moveItem{makeIndex,targetIndex}`
- Storage/trade: `storageOpen`, `storageStore{makeIndex}`, `storageTake{makeIndex}`, `tradeRequest{targetId}`, `tradeAccept{fromId}`, `tradeAddItem{makeIndex}`, `tradeAddGold{gold}`, `tradeConfirm`, `tradeCancel`

### Server → client

- Session: `loginResult`, `registerResult`, `characterList`, `createCharacterResult`, `deleteCharacterResult`, `enterGameResult`, `notice{text}`, `enterGame{map,player,nearby,groundItems}`, `changeMap{map,player,nearby,groundItems}`
- World: `entityAdd`, `entityRemove`, `move`, `stats`, `attack`, `spellCast{casterId,magicId,effect,targetX,targetY}`, `fireWall{x,y,duration}`, `doorState{x,y,open}`, `death`, `chat`, `systemMessage`
- Items/NPC: `itemDrop{id,name,looks,x,y,gold}`, `itemRemove{id}`, `bagUpdate{items,gold}`, `npcSay{npcId,name,text,options,shop?,goods?}`, `npcClose{npcId}`, `pong`

Direction enum: 0=N, 1=NE, 2=E, 3=SE, 4=S, 5=SW, 6=W, 7=NW. Keep this mapping identical in the Android input and movement model.

## 3. Client startup and scene lifecycle

The jootm2 browser client startup is:

1. Load `/resources/resources.json`.
2. Connect WebSocket `/ws`.
3. Construct LoginScene and start the frame loop.
4. Login/register → SelectCharScene → create/select character → NoticeScene → `noticeOk` → PlayScene.
5. PlayScene consumes the initial `enterGame` snapshot, then incremental entity/move/stats/attack/chat/item/NPC messages.

Android should implement the same state machine natively. A successful socket connection alone is not a successful game entry.

## 4. Resource and rendering pipeline

- `resource.mjs`: resource manifest lookup for image libraries, maps and audio.
- `wil.mjs`: WIX offset index + WIL image records; supports indexed 8-bit palette and 16-bit RGB565 image data, with per-image anchors.
- `palette.mjs`: original 256-colour RGBA palette and row-layout metadata.
- `Maps.mjs`: MAP grid decoder.
- `MapActor.mjs`: 48×32 isometric tile rendering, ground/middle/object layers, row-based entity occlusion, blend effects and camera movement.
- `ActorSprite.mjs` + `actorData.mjs`: action frame selection and layered player/monster/NPC sprites.
- `PlayScene.mjs`: world interaction, movement timing, input, HUD, combat and game UI.

Original Delphi references identified by jootm2 HANDOFF.md: client `Actor.pas`, `PlayScn.pas`, `HerbActor.pas`, `AxeMon.pas`; server `M2Share.pas`, `LocalDB.pas`, `Envir.pas`, `ObjBase.pas`, `ObjMon.pas`, `ObjNpc.pas`, `Magic.pas`.

## 5. MAP binary format verified in jootm2

- 52-byte header; width and height are unsigned little-endian 16-bit values at offsets 0 and 2.
- Remaining bytes contain X-major tile records (`tiles[x][y]`).
- Tile size is derived from `(fileLength - 52) / (width * height)`; common records are 12 bytes, with 14-byte variants adding background/middle library indices.
- First 12 bytes: background/middle/object image IDs (3 × little-endian signed 16-bit), then door index, door offset, animation, animation tick, object library index and light (one byte each).
- For each image ID, bit 15 marks blocking; low 15 bits are 1-based image index (0 means empty). Decode to zero-based index after masking.
- Animation bit 7 marks blend; low 7 bits carry animation frame.
- Validate dimensions, payload divisibility and minimum tile size before reading.

The initial native implementation is `Mir2MapDecoder.kt`, with JVM tests in `Mir2MapDecoderTest.kt`.

## 6. Important compatibility warning

Crystal and legacy Delphi clients commonly use different binary packet structures and may target different server versions. jootm2 explicitly uses JSON text frames and its current frontend no longer contains the old binary packet codec. Do not copy Crystal packet IDs/structs into the jootm2 WebSocket client. Use Crystal/Delphi to research semantics; use jootm2 HANDOFF §7 and Java GameService as the wire-contract authority for this target.

## 7. Porting milestones

- [x] Record jootm2 protocol and resource pipeline baseline.
- [x] Add initial native MAP decoder and unit tests.
- [ ] Implement WIX index parser and WIL image decoder with palette/anchor correctness.
- [ ] Render a real map tile layer from local 10th Anniversary assets.
- [ ] Render layered character sprites and action frames.
- [ ] Implement native scene state machine and JSON WebSocket client.
- [ ] Verify registration/login/character creation/game entry against a running jootm2 server.
- [ ] Verify continuous touch joystick movement and camera interpolation on a physical Android device.
