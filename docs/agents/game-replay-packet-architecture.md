## Game replay (packet-based) — the architecture that actually works, and the plan

`core/replay` (the Java engine wired up by `ReplayActivity`) is a **clip recorder**: MediaProjection
video plus a local-player track, played back inside the launcher. That is a real feature, but it is
not a game replay. A game replay reproduces the match itself — every entity, every chunk, every
block change, from a free camera — and it is a different subsystem.

This document records what a working Bedrock game-replay mod does, why the keyframe design cannot
get there, and the phased plan for CaramelClient.

### Reference implementation, read in full

[`RadiantByte/bedrock-replay`](https://github.com/RadiantByte/bedrock-replay) (MIT, Copyright (c)
2026 Light) is a native C++20 `.so` for LeviLauncher, ~600 KB of source across ~40 files. Its layout
is the blueprint:

| File | Role |
|---|---|
| `src/core/GameHooks.cpp` | Installs the detours: `NormalTick`, `PlayerSwing`, `ClientInstanceUpdate`, `LevelInitialize`, `LevelDtor`, `EglSwapBuffers`, plus packet handlers |
| `src/replay/ReplayRecorder.cpp` (59 KB) | Turns observed packets into an archive: world snapshot, chunk snapshots, actor spawns, block changes, timeline |
| `src/replay/NativePacket.cpp` (54 KB) | `serialize` / `deserialize` / `dispatch` / `createPacket` / `createBlockUpdatePacket` / `tryCreateAddActorPacket` — the packet layer |
| `src/replay/ReplayArchive.cpp` | The container: header, tick index, packet stream, metadata |
| `src/replay/ReplayWorldLauncher.cpp` | Builds a synthetic local world (`levelId`, world folder) to replay into |
| `src/replay/ReplayPlayer.cpp` (90 KB) | Feeds the recorded packets back into the client at the recorded ticks; seek, speed, POV switch |
| `src/replay/CinematicCamera.cpp` (37 KB) | Free camera, camera paths, markers |
| `src/replay/ReplayExporter.cpp` (36 KB) | MP4 export (landscape/portrait presets) |
| `src/replay/ReplayUi.cpp` (129 KB) | The in-game UI |

Its `memory/Signatures.hpp` names the seams it resolves, and they are few: `NormalTick`,
`LevelInit`, `LevelDtor`, `ActorManagerList`, `ClientInstanceUpdate`, `LocalPlayerSwing`,
`ActorGetRuntimeID`, `LoopbackPacketSenderSendToServer`, `MinecraftPacketsCreatePacket`,
`SubChunkSerialize`, `LevelChunkSerializeBiomes`/`BorderBlocks`/`BlockEntities`,
`ScreenControllerHandleEvent`, `LevelRendererPlayerSetupCamera`, and the two resource-pack packet
handlers. `sdk/offsets/Network.hpp` is a curated table (`Packet::Size = 0x30`,
`Packet::mHandler = 0x20`, plus the layouts of the handful of packets it constructs), not a
thousand-entry dump.

### The one idea that makes it possible

**Record the packet stream and replay it into a synthetic world; let the game rebuild the world.**

The client already knows how to build a level from `LevelChunk`, `SubChunk`, `AddActor`,
`AddPlayer`, `SetActorData`, `MoveActor*`, `UpdateBlock` and friends — that is what it does when it
joins a server. So the recorder captures the packets the client receives (and the chunk/actor state
at record start, which no packet will ever re-send), and playback re-dispatches them through the
game's own handler at the recorded tick. No entity list, no per-entity offsets, no `AllEntities`.

This is why the keyframe route is a dead end: `docs/agents/world-reconstruction-re-groundwork.md`
spends three sessions trying to reach `Level`'s actor container, because a keyframe recorder must
*read* the world. A packet recorder never reads the world — it copies what the server already sent.

### What that means for BerryAPI

BerryAPI's `replay_capture` fills keyframes from the seam's `AllEntities()`, which stays null, so its
recorder can only capture the local player. A packet-based recorder does not need that slot at all;
it needs two hooks (`LoopbackPacketSenderSendToServer` for outbound, the client packet handler for
inbound) and the packet serializer. That is a different seam set, and it is smaller.

### Seams, as measured (not guessed)

From the offsets archive `Lynxifyy/Minecraft-bedrock-offsets-`, release `1.26.60.4` (source APK
`minecraft-26-60.apk`, `libminecraftpe.so` sha256 `59695618…`, build id `eb291b88…`):

- `ClientNetworkHandler` has 265 vtable slots; the extractor names **slot 30 `handle`** (every
  inbound packet) and **slot 92 `deserialize`** (bytes to packet). That is the whole inbound seam.
- `engine.json` carries 239 packets with `id`, class name and object size (ids 1–360, sizes
  52–1868 bytes). The player needs all three to construct a packet the game can deserialize into.
- Slot 30's entry carries `role: handle`, `confidence: high`, a unique byte signature starting
  `FD 7B BA A9 FC 6F 01 A9 FA 67 02 A9 F8 5F 03 A9 F6 57 04 A9 FD 03 00 91 FF C3 06 D1 5B D0 3B D5
  F5 03 00 AA E0 03 02 AA` (file offset `0xa2dca80`, size 6104) and a prologue that keeps `x0` as
  `this` and moves `x2` into `x0` for a call — i.e. `handle(this, NetworkIdentifier const&,
  Packet&)`. That byte signature is the better hook anchor: it survives a relink that moves RVAs.
- `LoopbackPacketSender` has 25 slots but the extractor names none of them, so `sendToServer` is
  still unidentified. R1 records **inbound only**, which is enough to rebuild a match: the server
  echoes the player's own actions. Outbound capture is a later refinement.
- `roots` lists the `PacketHandlerDispatcherInstance<T, bool>` singletons, which is the other route
  to dispatch a packet; worth using if constructing through the vtable proves fragile.

### Phases

**R1 — Capture, no playback (native).**
- Resolve the two packet seams by RTTI/vtable (the same `resolveVtableFunction` already validated in
  the sweetloader), plus `MinecraftPacketsCreatePacket` and `Packet::payload`/`mHandler` offsets.
- Serialize inbound and outbound packets to a container with a tick timeline. Round-trip each packet
  through `deserialize` and compare bytes before writing it — a packet that does not round-trip is
  dropped and counted, never written.
- At record start, dump the world snapshot the server will not resend: level chunk + sub-chunk
  packets for every loaded chunk, `AddActor`/`AddPlayer` for every actor, block definitions.
- Acceptance: `/record start`, play 60 s, `/record stop`; the file replays its packet count exactly
  (re-read it and assert), and no packet failed the round-trip check.

**R2 — Playback into a synthetic world (native).**
- Create a local level with a generated `levelId` (the reference does this in
  `ReplayWorldLauncher`), enter it, then dispatch the archive's packets into the client handler on
  the recorded ticks.
- Acceptance: the recorded session plays back with entities moving as they did, from the player's
  POV, without a server.

**R3 — Time control and camera.** Seek, speed, pause, free camera, POV switching, camera paths.

**R4 — Export.** MP4 via the existing encoder path, landscape and portrait presets.

**R5 — Launcher side.** List, import, delete, share `.caramelreplay` files from the launcher; the
in-game UI is the native ImGui menu. This is where the launcher earns its keep — the recording and
playback must stay in the game process.

### Honest sizing

The reference is a year of one author's work at ~600 KB of C++. R1 alone is the packet serializer,
which is the single largest piece (54 KB in the reference) and the most version-sensitive. Nobody
should expect R1 in one session, and no phase is worth starting without a licensed APK to test
against, because every offset is version-specific.

### Decision still open

Vendor-and-port (translate the MIT reference into our sweetloader, keeping the licence notice) or
re-derive from scratch. Porting is faster and the licence permits it with attribution; re-deriving
means rediscovering ~50 signature patterns.
