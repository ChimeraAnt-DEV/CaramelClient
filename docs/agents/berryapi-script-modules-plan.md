# BerryAPI script modules — capability audit, plan and task list (2026-12-13)

This note answers one question: **the launcher claims BerryAPI scripting, but does it use it, what can
the script host actually do, and what should move where?** It is grounded in the bundled
`libBerryAPI.so` (BerryAPI `bc4a267`, version 2.0.0, `BERRY_ABI_VERSION` 9), its exported symbols, the
sweetloader bridge at `caf08954`, and `api/berry.idl` on BerryAPI `main` (script API 1.1.0).

## Verdict in one paragraph

The script host is **real, native, capability-gated and already built into the bundled library** — but
it is **off**. The sweetloader resolves and calls `BERRY_Inject()` (BerryAPI's default config), which
builds the client with an **empty `scriptDirectory`**, so no script is ever loaded. BerryAPI's
`BerryConfigC` already carries `script_directory`, `script_anchor_key`, `dev_mode` and
`script_data_directory`, and the engine already drives `BerryClient::Tick` and
`BeginFrame`/`EndFrame` once the client exists. Turning scripts on is therefore a **config call, not a
rewrite**: call `BERRY_InjectWithConfig` with the script directory, the publisher key and the local
player id. The heavy Java subsystems do not need a new Rust runtime either — BerryAPI already ships
native replay, voice, pack/inflate, cosmetics-pack and crypto services. The work is to **bind what
exists, delete the Java duplicates, and write mod behaviour as Luau scripts** instead of offset-hunting
`.so` modules.

## 1. What is actually shipped today (verified)

| Claim | Evidence | State |
|---|---|---|
| The bundled library is BerryAPI 2.0.0, ABI 9, built from `Lynxifyy/BerryAPI` | `scripts/verify_berryapi_abi.py` passes: 23 required `BERRY_*` symbols (including `BERRY_SetInputInjector`), 8/8 constants, Dobby imports resolved | shipped |
| Only the C surfaces are bound | `BerryApiBridge.cpp` resolves `BERRY_Inject`, world seam, replay, governor, cosmetic. **No `BERRY_InjectWithConfig`.** | partial |
| The script host exists in the binary | `core/script/luau_vm.cpp`, `loader.cpp`, `host.cpp`, `manifest.cpp`, `reload.cpp`, `async.cpp`; exported C++ symbols include `BerryClient::LoadScript`, `ScriptLoader`, `ScriptHost` | present |
| The script host has a C ABI | `libBerryAPI.so` exports `BERRY_ScriptStatus` / `BERRY_ScriptReload` / `BERRY_PresentPending`, mirrored by `BerryApiBridge.cpp` | present |
| The config can already point at a script dir | `include/berry/config.h` at `bc4a267`: `enable_client`, `dev_mode`, `script_directory`, `script_anchor_key`, `script_data_directory`, `local_player_id` | ready |
| The engine already ticks the client | `core/lifecycle/engine.cpp`: `OnGameTick` calls `client_->Tick(tick)`; `OnFrame` brackets `BeginFrame`/`EndFrame` | ready |
| Loading uses no per-capability approval | `core/client/client.cpp`: `loader_->Load(dir, script, &outcome, nullptr)` → declared capabilities are granted as-is | security decision |
| One script per client | `BerryClient` owns one `LoadedScript`; BerryAPI's own `FLARIAL.md` lists multi-script as the top gap | upstream gap |

**Consequence.** "CaramelClient uses BerryAPI scripting" is false today in the strict sense: it uses
BerryAPI's replay/governor/cosmetic C surfaces. The script API is bundled but never started.

## 2. What the script API can do (IDL 1.1.0)

35 modules, **506 functions** (section 2.1 is the generated count), 16 event channels. Every call is
capability-gated and runs on a dedicated script worker under `ScriptLimits` (200 000 instructions,
8 MiB, 100 ms per invocation). A fault isolates and refuses further calls until reload; hot reload
hands state across; `await` resumes on the script thread.

| Area | Modules (functions) | What it unlocks |
|---|---|---|
| Combat | `Combat` (3), `CombatState` (26), `Pvp` (16) | kills, reach validation, hitbox history, swing/CPS, projectile prediction, CPS/combo/armor/effects/target HUD |
| World/player | `Player` (20), `World` (16), `Entity` (10), `Record` (14), `Replay` (32), `ReplayMod` (40) | position/rotation/health, entity/block/raycast reads, local recording and replay review |
| Rendering/UI | `Render` (18), `Hud` (16), `Ui` (29), `Radial` (18), `Shader` (10) | 2D/3D primitives, retained HUD, immediate-mode windows/widgets, radial menus, script shaders |
| Input | `Input` (3), `Intent` (7), `Touch` (31) | key/click observation, intent classification, touch gestures and pointer layers |
| Cosmetics | `Cosmetic` (14), `Animator` (22) | catalogue/loadout/presets, cape physics, keyframed bone animation |
| Voice | `Voice` (22) | native capture/encode/transport/receive, proximity gating |
| Content | `Fs` (10), `Package` (6), `Audio` (8), `Network` (2), `Ws` (10), `JsonRpc` (1) | sandboxed file store, package resolution, cues, HTTPS/WebSocket/JSON-RPC |
| Diagnostics | `Perf` (12), `Packets` (7), `Events` (6 + 15 channels) | frame/quality reads, metadata-only packet log, pub/sub bus |
| Game reads | `Inventory` (8), `Server` (12), `Chat` (7), `Screen` (8) | read-only inventory/server/chat/screen state |
| Settings | `Mod` (23) | typed toggle/slider/select/keybind/text/button registry |

### What it deliberately cannot do (do not design around it)

- **Raw packet payloads or cancellation.** `Packets` is metadata only (id, direction, length, time).
  This is a documented security posture, not a missing feature.
- **General Molang evaluation.** Use `Animator` keyframes or script-side procedural poses.
- **Command registry and key callbacks.** Only `Input.is_key_down` polling exists; a command/key
  dispatch registry is an upstream gap (see `FLARIAL.md`).
- **Multiple isolated scripts.** One `LoadedScript` per client; a single entry file can define many
  `Mod` modules, but one fault takes the host down until reload.
- **Entity/world data the host cannot answer.** The seam is only as good as the host callbacks. The
  sweetloader fills only `get_local_player`; `all_entities`/`get_block`/`raycast_*` are null until an
  entity/level anchor exists (see the update-list audit note). Scripts inherit that limit.

## 2.1 The surface, generated

The table below is generated from the vendored IDL, not transcribed, so a module or function that
appears or disappears upstream shows up here as a diff:

<!-- berry-surface:start -->

Script API **1.1.0** — 35 modules, 506 functions, 16 event channels, generated from `tools/berry-api/berry.idl`.

| module | capability | functions | events |
|---|---|---:|---:|
| `Combat` | `combat` | 3 | 0 |
| `CombatState` | `combat` | 26 | 0 |
| `Player` | `world` | 20 | 0 |
| `Render` | `render` | 18 | 0 |
| `World` | `world` | 16 | 0 |
| `Entity` | `world` | 10 | 0 |
| `Fs` | `fileio` | 10 | 0 |
| `Audio` | `audio` | 8 | 0 |
| `Pvp` | `hud` | 16 | 0 |
| `Packets` | `packets` | 7 | 0 |
| `Mod` | `hud` | 23 | 0 |
| `Network` | `network` | 2 | 0 |
| `Ws` | `network` | 10 | 0 |
| `JsonRpc` | `network` | 1 | 0 |
| `Hud` | `hud` | 16 | 0 |
| `Ui` | `hud` | 29 | 0 |
| `Perf` | `perf` | 12 | 0 |
| `Input` | `input` | 3 | 0 |
| `Cosmetic` | `cosmetic` | 14 | 0 |
| `Animator` | `cosmetic` | 22 | 0 |
| `Events` | `events` | 6 | 15 |
| `Intent` | `input` | 7 | 0 |
| `Shader` | `render` | 10 | 0 |
| `Package` | `fileio` | 6 | 0 |
| `Record` | `world` | 14 | 0 |
| `Replay` | `world` | 32 | 0 |
| `Radial` | `hud` | 18 | 0 |
| `Touch` | `input` | 31 | 1 |
| `Crystal` | `crystal` | 19 | 0 |
| `Voice` | `voice` | 22 | 0 |
| `ReplayMod` | `world` | 40 | 0 |
| `Inventory` | `gamereads` | 8 | 0 |
| `Server` | `gamereads` | 12 | 0 |
| `Chat` | `gamereads` | 7 | 0 |
| `Screen` | `gamereads` | 8 | 0 |

Input injection: **absent** — no function in `Input`, `Intent` or `Touch` sends input into the game. Every macro in this client is a Java feature driving `GameBridge`, not a script (section 9).

<!-- berry-surface:end -->

## 2.2 What a macro can and cannot do (the input gap)

The potion macro was the test case for "scripts instead of `.so` modules", and it lands on a real
boundary. **A script cannot send input.** `Input` reads key state, CPS and velocity; `Touch` owns a
gesture recogniser that the game's own input hook feeds and that a script may configure and read;
`Intent` is a read-only policy query. None of them puts a press into the game. So the macro is a Java
feature today: `PotionMacroPlan` (pure schedule) → `PotionMacroDialog` → `GameBridge.sendMouseButton`
and `GameBridge.selectHotbarSlot`, which is the same seam the on-screen controls use. No offsets, no
packet forging, and the server sees an ordinary use.

Making macros scriptable is therefore a **new binding, not a port**. The shape that fits the existing
security model is an intent the policy layer validates (the `Intent` module already describes
"client-side intents … what normal player input could do"), implemented host-side by dispatching a
synthetic touch or key through the same path a finger takes — the launcher's
`MinecraftActivity.dispatchTouchEvent`, which reaches the game as an ordinary `MotionEvent`. It must
stay capability-gated (`input`), rate-limited by the host, and refused for anything that is not a
client-side action. Until that exists, a macro written as a script would be a script that cannot act,
which is the failure mode this project badges rather than ships.

## 3. Rust, native `.so` modules, or scripts? (verdict per subsystem)

The brief proposed moving 10–20 % of the Java to Rust and writing native hooks. The audit says that
would create a **second native runtime** beside one that already does the job. Recommendation:

| Subsystem | Today | Move to | Why |
|---|---|---|---|
| `core/replay` (53 files) | Java engine + UI, plus a partial `BerryApi` C-surface binding | **BerryAPI native replay**; keep the UI | BerryAPI has `replay_service`, `replay_format`, `replay_capture`, `replay_review`, `replay_camera`, `record`, `session_recorder`. Rust would duplicate it. |
| `core/voice` (20 files) | Java codec/jitter/mixer/transport | **BerryAPI native voice**; keep UI/consent/blocklist | BerryAPI has `VoiceCodec` (IMA ADPCM), capture/playback seams, `VoiceService`, `voice_relay`, `voice_secure_transport`. |
| `core/packguard` + cosmetics parsing (84 cosmetic files) | Java ZIP/JSON/hash checks + native helper | **BerryAPI `Package`/`CosmeticPackLoader`/`sigpack`/`inflate`/crypto** | One verifier, one hash implementation, already tested. |
| Mod-like behaviour (HUD, PvP, overlays, input macros, cape animation) | Java + hand-written native modules with offsets | **Luau scripts** | No offsets, hot reload, capability-gated, 506-function surface. |
| Genuinely hot, non-existent binding | — | **BerryAPI C++ binding** (one native runtime) | Add it where the profiler proves a script misses budget; do not add a parallel Rust `.so`. |
| Launcher-side offline work (replay transcode, pack hashing outside the game) | Java | Rust **only if measured** | Rust already exists for `.universe`/`.singularity`; reuse that workspace, do not start a third runtime. |

**Rule:** one native runtime inside the game (BerryAPI + sweetloader), one script host (BerryAPI
Luau), one launcher language (Java/Kotlin/Compose). Rust is a tool, not a second architecture.

## 4. Target architecture

```
Launcher (Java/Kotlin)                         Game process (MinecraftActivity)
─────────────────────                          ────────────────────────────────
Scripts screen ── stage signed dir ──┐          sweetloader (arm64)
  <instance files>/berry/scripts/    │            │ dlopen libBerryAPI.so
  <instance files>/berry/data/       │            │ BERRY_InjectWithConfig(cfg)
  res/raw/berry_script_pubkey.txt ───┘            ▼
                                     ── config ─► BerryAPI Engine
                                                   ├─ BerryClient (services + script host)
                                                   ├─ ScriptLoader (Ed25519 + source hash)
                                                   ├─ Luau VM (worker thread, budgets)
                                                   ├─ Render/Hud/Ui/Radial/Touch
                                                   ├─ Replay/Record/ReplayMod
                                                   ├─ Voice
                                                   └─ Package/Fs/Crypto
```

The launcher already controls the game's `filesDir` per instance
(`LauncherStorage.getStorageFilesRoot` → `MinecraftLauncher.EXTRA_STORAGE_FILES_DIR`), so a script
staged under `<instance files>/berry/scripts` is visible to the game process without shared-storage
permissions.

## 5. Task list

Ordered by dependency. `P0` is safe to land first; each later phase is independently shippable and
must leave the tree green. "Device" means the Mobilebox phone with a Bedrock APK installed.

### P0 — Guardrails and the audit (this change)

- **S0.1** Land this note and link it from the BerryAPI integration note and `AGENTS.md`.
- **S0.2** Extend `scripts/verify_berryapi_abi.py` to require `BERRY_InjectWithConfig` (the config
  path) and pin `BerryConfigC` size + `BERRY_ABI_VERSION` 9 against the bundled binary.
- **S0.3** Add a `BerryConfigMirror.hpp` `static_assert` so a BerryAPI config bump is a compile error,
  not a silent `inject` false.
- **Acceptance:** `python3 scripts/verify_berryapi_abi.py` passes; a host unit test asserts the mirror
  size and the fail-closed path when `BERRY_InjectWithConfig` is absent.

### P1 — Turn the script host on (highest leverage)

- **S1.1** Mirror `BerryConfigC` in the sweetloader (`include/pl/runtime/BerryConfigMirror.hpp`),
  zero-initialized, `size`/`abi_version` stamped, every pointer owned by the caller for the call.
- **S1.2** Resolve `BERRY_InjectWithConfig`; add `EnsureAttachedWithConfig(scriptDir, anchorKey,
  devMode, dataDir, localPlayerId)`. Keep `BERRY_Inject` as the fallback for an older binary.
- **S1.3** JNI + Java: `BerryApi.ensureAttachedWithConfig(...)`, fail-closed defaults, one-shot per
  process (same rule as `ensureAttached`).
- **S1.4** `ModManager.pumpBerryRuntime()` computes the per-instance roots
  (`<files>/berry/scripts`, `<files>/berry/data`) and passes them; `localPlayerId` comes from the
  seam once known, 0 before.
- **S1.5** Ship the publisher public key in `res/raw/berry_script_pubkey.txt`; debug builds pass
  `dev_mode = 1`, release builds require the signature and source hash.
- **S1.6** Log the inject outcome and the loaded script name once per process; Diagnostics shows
  "script host: off / loaded / faulted".
- **Acceptance (device):** with a signed no-op script (`on_load` writes a marker via `fs.write`),
  logcat shows the client built and the script loaded, and the marker file exists. With no script
  directory the launcher behaves exactly as today.

### P2 — Script packaging, signing and the Scripts UI (S2.1-S2.4 shipped; S2.5 decision)

- **S2.1** `core/berry/BerryScriptStore`: list/install/uninstall scripts, parse `manifest.json`,
  validate the declared `api_version`, stage atomically into the instance root.
- **S2.2** Vendor `tools/berry-sign.py` workflow (upstream) and document key custody; the private key
  is never committed, the public key ships in `res/raw`.
- **S2.3** Launcher **Scripts** screen: name/version/author/capabilities, enable/disable, reload,
  last error, open folder. Reuse the Mod catalogue panel shape (`CaramelModsServers.kt`).
- **S2.4** Upstream BerryAPI (small C ABI, status only): `BERRY_GetScriptApi` with `loaded`,
  `last_error`, `reload(force)`, `status`, and an approval surface if third-party scripts are allowed.
  The engine already drives tick/frame; this surface must not duplicate them.
- **S2.5** Capability policy: publisher-signed first-party scripts may use declared capabilities;
  third-party scripts need an approval store (`ManifestStore`) or are refused. Document the choice.
- **Acceptance (device):** install a signed script from the UI, see it listed with its capabilities,
  hot-reload an edit, and see a deliberate fault surface the error overlay without killing the game.

### P3 — Replay migration (two subsystems, only one moves)

`core/replay` is 55 files and two products, and the earlier draft of this plan conflated them:

- **The clip recorder** (`ReplayCaptureService`, `ReplayExporter`, `ReplayClipRepository`,
  `ReplayClip`, `ReplayClipActionsDialog`, `ClipCardView`, plus the 4 files that touch
  `MediaCodec`/`MediaRecorder`/`MediaMuxer`/`MediaProjection`) captures the screen to an MP4. It is
  not a packet tape, BerryAPI has no binding for it, and its hot path is already native MediaCodec
  — the Java is the API surface and the file store. **It stays.**
- **The game replay** (`PacketReplayFile`, `ReplayDocument`, `ReplayAbi`, `ReplayCamera`,
  `ReplayCameraPath`, `ReplayCameraPathCodec`, `ReplayCinematic*`, `ReplayControls`,
  `DeathWatcher`, `KillStreakCounter`, `BerryReplaySource`, ~24 files) duplicates `Replay` +
  `ReplayMod`. **This is the half that migrates.**

- **S3.1 (done)** Inventory: 55 files, 4 with MediaCodec, 24 in the tape/camera/highlight half.
- **S3.2 (capability probe first)** The binding names are in the shipped `libBerryAPI.so`
  (`capture_start`, `add_key`, `set_review_speed` all present), so the surface is real; a probe
  script must still confirm each call answers on a device before any Java is deleted. Then drive
  record/stop/save/load/review/seek/speed from the bindings and keep `BerryReplaySource` as the
  adapter until the script path is proven.
- **S3.3** Highlight triggers and kill-streak counters become script modules on
  `Events.on("kill")` / `combatConfirmed`; they stop being Java watchers.
- **S3.4** Delete the tape/camera Java only after S3.2's device run; leave the clip recorder alone.
  Update `docs/agents/replay-system.md` (it already warns the clip recorder is not a game replay)
  and the update-list audit.
- **Acceptance (device):** record a session, list it, play/seek it, and a tampered tape is refused;
  no Java packet serialization remains on the hot path; the clip recorder still produces an MP4.

### P4 — Voice migration

- **S4.1** Replace `VoiceAudioEngine`, `VoiceCodec`, `VoiceJitterBuffer`, `VoiceMixer`,
  `VoiceTransport`, `VoiceRelayTransport` with BerryAPI `VoiceService` + `Voice` bindings. Keep
  consent, blocklist, channel directory and UI.
- **S4.2** Keep the Go relay (`server/voice-relay`); point BerryAPI's `voice_relay` at it. The relay
  stays end-to-end sealed.
- **S4.3** Delete the Java DSP; one codec, one jitter policy.
- **Acceptance (device, two phones):** two clients hear each other through the relay; muting and
  proximity gating still work; no Java codec in the APK.

### P5 — PackGuard and cosmetics parsing

- **S5.1** Move ZIP/JSON validation and SHA-256/Ed25519 checks to BerryAPI (`Package`,
  `CosmeticPackLoader`, `sigpack`, `inflate`, `crypto`). The launcher calls native and keeps policy.
- **S5.2 (engine line shipped)** Retire `PackGuardNative`'s Java fallback once the native path is
  proven. Proof is now observable instead of assumed: every report carries `engine`
  (`native`/`java`), `PackGuardEnforcer.Result.engine()` names the winner, the summary and the
  Diagnostics line end with `engine native|java|mixed|none`, and `packguard_report.json` records
  `native_checked`. Delete `PackGuardInspector.inspectJava` only after a device run shows
  `engine native`; until then the fallback is the path the JVM tests exercise.
- **S5.3 (specified, not implemented)** The surface has no content hash — `libcaramel_packguard.so`
  reports sizes and PNG dimensions, and the IDL has no hash function, so the launcher still hashes
  in Java (`ModHash`, `CryptoUtils`). The binding to add:
  `module Package { fn hash(path: string) -> Table }` returning `{ok, sha256, bytes, error}` —
  SHA-256 over the file's bytes, streamed, refusing anything over the pack size cap; plus
  `fn hash_tree(path: string) -> Table` returning `{ok, sha256, files, bytes, error}` for
  directories (sorted relative paths, `name\0size\0sha256` per line, hashed once). Implementing it
  means rebuilding `libBerryAPI.so` from `Lynxifyy/BerryAPI` with NDK 28.2.13676358, re-syncing the
  prebuilt, and regenerating the signature table (the lib refuses to run when the build fingerprint
  does not match). PackGuard then calls it and the Java `MessageDigest` path for packs goes away.
- **Acceptance (device):** a tampered pack is refused with the same reason as today; a good pack's
  hash matches the launcher's report; Diagnostics reads `engine native`.

### P6 — Mod-like behaviour as scripts (tick/frame pump + S6.1 HUD shipped; S6.2-S6.3 open)

- **S6.1** Port the 50 reachable PvP/HUD catalogue entries to Luau using `Hud`/`Ui`/`Pvp`/`Render`/
  `Touch`/`Radial`/`Input`. Ship them as first-party signed scripts.
- **S6.2** Port cosmetics animation to `Animator`/`Cosmetic` (cape physics is already a BerryAPI
  default).
- **S6.3** Keep the 112 badged `ENGINE_HOOK`/`SERVER_DECIDED` entries badged; a script cannot invent
  the missing entity/level anchor or a server decision.
- **Acceptance (device):** toggling a script module shows/hides its HUD without a rebuild; a script
  fault leaves the other modules running (after S2.4's multi-script work) or is reported honestly.

### P7 — Only if measured: native hot paths

- **S7.1** Use `Perf.flame`/`spans` to find bindings that miss the 100 ms budget.
- **S7.2** Implement those in BerryAPI C++ and expose a binding. Do **not** add a parallel Rust `.so`.
- **S7.3** Reserve Rust for launcher-side offline work (replay transcode, bulk hashing) and reuse the
  existing `sweetloader/rust` workspace.
- **Acceptance:** the profiler shows the hot path inside budget; no second native runtime appears.

## 5.1 Progress (2026-12-13): P2 and the host tick/frame pump

**P2 shipped (device-verified):**
- `tools/berry-sign.py` is the signer/verifier; the bundled script is signed with the
  `72253b0d…66ea` anchor and re-signed on every edit (`source_sha256 8603a287…`, `payload_hash
  e3c3a905…`).
- The launcher stages the script into `<instance>/berry/scripts` on every game launch (the old
  "only if absent" rule left stale copies after an APK update).
- The **Scripts** screen (`BerryScriptsActivity`, reached from the CaramelClient app menu) shows the
  staged manifest, the load state read from `berry/native.log` (last `BerryClient attached (script:
  ...)` line), the marker and `on_tick` heartbeat, and the log tail. **Reload** appends a dev comment
  to `main.luau` (the loader's revision is a content hash, so touching mtime is not a reload); in a
  release build it refuses, because an edited signed script fails its source hash by design.

**The pump (new, and the prerequisite for P6):** BerryAPI exported **no** tick or frame entry point,
so on device only `on_load` ever ran. The library now exports `BERRY_OnGameTick(i64)` and
`BERRY_OnFrame()`; the sweetloader bridge resolves them and `PumpFrame(dt)` drives the frame every
game frame and a 20 Hz tick through a capped accumulator. `MinecraftActivity.tick()` calls
`ModManager.pumpBerryFrame(frameDeltaSeconds())` beside the existing `pumpBerryRuntime`. The library
was rebuilt for arm64 with `tools/build-android.sh` (NDK 28.2); the parent ships the rebuilt
`libBerryAPI.so` and `scripts/verify_berryapi_abi.py` now requires the two symbols (21 total).

**Device proof** (`ph_mxj74xjflqvm`, Android 14, app OV.3): `marker.txt` = `caramel-bootstrap loaded`;
`ticks.txt` = **60** after the game's first 3 s of frames (the modal sign-in screen pauses the game
loop, so it does not grow until a world/menu ticks); the Scripts screen shows `Loaded`, the marker
timestamp, `on_tick heartbeat: 60 ticks`, and the log tail. **Reload** produced the toast and the
`-- dev reload <ms>` line in the device copy.

**Live status (S2.4, 2026-12-13):** `BERRY_ScriptStatus(BerryScriptStatusC*)` fills `loaded`,
`suspended`, `name`, `version`, `last_error`, `ticks` and `frames` from the live host, and
`BERRY_ScriptReload()` runs one pending reload check. The bridge copies the strings (the library's
pointers are borrowed until its next tick), the JNI returns `key=value` lines, and the Scripts
screen prefers the live state when the host is attached; the launcher process always has the
library auto-attached with no script, so an all-zero status there falls back to the log.

**Render backend (2026-12-13):** the GL backends resolved `eglGetProcAddress` and every GL entry
through `dlsym(RTLD_DEFAULT)`, which cannot see the game's `libEGL`/`libGLESv2` in the app's linker
namespace, so the host looked headless. Both now fall back to explicit `dlopen("libEGL.so")` /
`dlopen("libGLESv2.so"|"libGLESv3.so")` handles; on device the log moved from `no eglGetProcAddress`
to `partial GLES2 symbols`, and the GLES handle completes the table.

**S6.1 HUD script (2026-12-13):** the bundled script creates a panel and a label through
`hud.create_panel`/`hud.create_label`, attaches them, toggles them every 40 ticks
(`hud.set_visible`), and `on_frame` writes `hud.stats()` to `hud.txt`. The host harness
(`make berry-run && build/berry-run run <dir> --dev --ticks 120 --frames 120`) reports
`capabilities: fileio, hud` and `ok: 120 tick(s), 120 frame(s)`; the device screenshot is pending
the Mobilebox pool.

**P1 audit (2026-12-17):** S1.1-S1.5 are all in the tree already — `BerryConfigMirror` in the
sweetloader, `BERRY_InjectWithConfig` resolved with the plain-inject fallback,
`BerryApi.ensureAttachedWithConfig`, the per-instance `berry/scripts` + `berry/data` roots in
`ModManager.pumpBerryRuntime`, and the shipped anchor at `res/raw/berry_script_pubkey.txt`.
**S1.6 closed:** the Diagnostics sheet now prints a BerryAPI section — `library: loaded|absent`,
`hooks: attached|not attached`, and `script host: not started|loaded|suspended|faulted` with the
script name, version, tick/frame counts and the fault reason. The wording lives in
`core/berry/ScriptHostReport` (pure, unit-tested) so "the library is bundled" can never read as "a
script is running": an all-zero status in the launcher process is reported as *not started*, and a
failure outranks a load. Verified on the emulator: a `-PuiOnly` build (no native preloader) shows
`library: absent (libBerryAPI.so did not load)`.

**P8 groundwork, and the wall it hit (2026-12-17).** The seam is written and tested in BerryAPI
itself: `IntentKind::UseInput` ("use_input", Input group, client-side), `intent.request(name)` as
the only *write* side of the intent layer (it refuses every other name, world writes, a disabled
group and a missing policy), a 32-presses-per-second budget so a runaway script cannot become an
auto-clicker, and `BERRY_SetInputInjector(fn, user)` as the C seam. The
host suite is green (`make test`, 84 binaries) and `test_intent` covers the seam, the binding and
the budget.

**Closed (2026-12-17, second pass).** The wall was real but the patch was small enough to
reimplement rather than recover. `Lynxifyy/BerryAPI` now carries, in `include/berry/*` and
`core/*`:

* `BERRY_ScriptStatus(BerryScriptStatusC*)` — validates `size` and `abi_version` before writing,
  returns 0 when no client is attached (so "no host" never reads as "loaded but idle"), and
  borrows its strings only until the next call on the same thread.
* `BERRY_ScriptReload()` — one pending reload check; true only when the script changed.
* `BERRY_PresentPending()` — flushes the overlay batch the last frame staged.
* `RenderSeam::FlushPending()` + `BackendSeam` staging: `Present` builds the batch on the tick
  thread and `FlushPending` draws it on the render thread at the swap boundary, where a GL
  context is current. Drawing inside `Present` never worked on device: the tick thread has no
  context.
* `ScriptHost::Ticks()` / `Frames()` — per-hook-kind counters, so a loaded-but-idle script is
  distinguishable from a ticking one.
* The HUD surface the fork had but the repo did not: `hud.set_size`, `set_text`, `set_value`,
  `set_color`, `push_sample`, `create_bar`, `create_graph`, `create_child`, `remove`,
  `measure_text`, and `text_truncated` in `hud.stats()` (labels in an explicit box are cut to fit
  and counted; `MeasureText` uses the same per-character cell the draw uses, so a panel sized
  from it fits exactly).

The rebuilt library's binding surface is now a strict superset of the one it replaced: all 536
`module.fn` names the bundled binary carried are present, plus `intent.request`; all 34 `BERRY_*`
exports are present, plus `BERRY_SetInputInjector`. `verify_berryapi_abi.py` passes (23 required
symbols, 8/8 constants, Dobby imports) and `make test` is green (84 binaries).

`BERRY_ABI_VERSION` stays 9 on purpose: every addition is a new entry point plus a new
self-describing struct (`BerryScriptStatusC` carries its own `size`/`abi_version`), no existing
layout changed, and the loaders resolve the new entries by name. Bumping it would break every
embedder whose config ABI is pinned (the submodule mirrors are at 9) for an addition none of them
are required to use.

**Still open:** multi-script loading; S6.2 (cosmetics as scripts), S6.3 (engine hooks). Both preloaders carry
the pump and the status JNI: the sweetloader and the C++ `rustyloader` (`librustyloader.so`, built
from the updated submodule); `libcaramel_rusty.so` is the Rusty-mode **planner** and needs no JNI.

## 6. Security model (must hold before third-party scripts)

1. **Ed25519, not HMAC, on device.** The device holds only the public key; a compromised client can
   verify but not mint a script.
2. **The signature binds the source hash.** A manifest without `source_sha256` is refused; a changed
   entry file is refused at load and at every reload.
3. **Capabilities are per call.** A network grant is host-scoped; `packets` is a separate authority
   from `network`.
4. **No approval gate in the current C path.** `Load(..., nullptr)` grants the declared set. Until
   S2.4/S2.5 land, only publisher-signed scripts may be installed; a marketplace must not ship.
5. **`dev_mode` is debug-only.** It skips signature and source binding; a release build must not set
   it.
6. **Scripts cannot reach raw packet payloads or cancel packets.** Keep it that way.

## 7. Verification with Mobilebox

Mobilebox is set up (Android cloud phone, `$0.01/min`). The launcher build is verified in two layers:

1. **Launcher baseline (no game APK needed):** build `:app:assembleDebug`, install on the phone,
   launch, screenshot the home screen. This proves the tree compiles and the UI starts.
2. **Script host (needs a Bedrock APK):** install the game, stage a signed no-op script under the
   instance's `berry/scripts`, launch through the launcher, and check:
   - `adb logcat -s BerryAPI` (or the launcher's logcat overlay) for the client build and script load;
   - the marker file written by `fs.write`;
   - a HUD script drawing one label;
   - a deliberate syntax error producing the in-game error overlay and leaving the game alive.

The phone is parked (`park_phone`) when idle; it auto-parks after 5 idle minutes.

## 8. Open decisions

- **Third-party scripts:** publisher-only, or a capability approval UI? The C path grants declared
  capabilities today, so this must be decided before a marketplace.
- **Multi-script host:** one script with many `Mod` modules (works today) or the upstream multi-VM
  host (isolation, more work). Start with one first-party bundle; split when a second publisher
  appears.
- **Script directory lifecycle:** per-instance (proposed) or shared across instances? Per-instance
  matches the existing storage isolation and lets a script follow its instance's mods.
- **Signing key custody:** one publisher key for all first-party scripts, or per-feature keys? One key
  is simpler; rotation needs a key id in the manifest.

## 9. Macros: the potion macro as the test case (task list)

The brief asked for a potion macro that throws without Bedrock's throw delay, and for it to be a
script rather than a `.so` module. The first half is shipped and the second half is impossible on the
current surface, for the reason in section 2.2. What exists today:

| piece | file | state |
|---|---|---|
| schedule (pure, clamped, jittered, capped at 8/s) | `core/mods/inbuilt/catalog/PotionMacroPlan.java` | shipped, unit-tested |
| dialog + the one-time warning + honest scope note | `launcher/core/content/PotionMacroDialog.java` | shipped |
| the act itself | `GameBridge.selectHotbarSlot` + `GameBridge.sendMouseButton` | shipped (no offsets) |
| catalogue entry | `combat_potion_macro`, `implemented = true` | shipped |

So the macro is real, but it is a Java feature, and that is the honest answer to "why not a script".
Closing that gap is P8:

- **S8.1** Add the injection intent to the IDL (`Intent.request(name)` or a narrow `Action` module)
  with the `input` capability, a documented allow-list of client-side actions, and no world-write
  name that can reach it. Regenerate the bindings (`make idl`) and bump `api_version`.
- **S8.2** Host side: a `BERRY_SetInputInjector` seam (one function pointer, installed by the
  sweetloader/rustyloader) that the host calls with a synthesised press. The sweetloader implements
  it by calling back into Java — `MinecraftActivity.dispatchTouchEvent` with an obtained
  `MotionEvent` — so the game receives the same event a finger produces and no game symbol is
  needed.
- **S8.3** Rate-limit and attribute in the host, not the script: the same ceiling as
  `PotionMacroPlan` (8/s), one in-flight burst per client, and a release-all on unload so a faulted
  script cannot leave a button held.
- **S8.4** Port `PotionMacroPlan` to a first-party signed script once S8.1–S8.3 land, and delete the
  Java dialog. The plan class stays the shared test oracle: the script and the Java path must
  produce the same schedule for the same inputs. **Partly done:** `potion_macro` in the bundled
  `main.luau` sends the burst through `intent.request("use_input")` with the same clamps and the
  same rest, and the manifest now carries the `input` grant. Rapid mode cannot be ported yet — the
  API has no hotbar-slot write — so the dialog stays until a `select_slot` intent exists.
  **The "same rest" claim was false until 2026-12-19:** the script rested for `throws × cadence`
  while `restAfter` rests for the span between the first and last press (`(throws - 1) × cadence`),
  and its default cadence was 130 ms against the plan's 120 ms. Both are now the oracle's values,
  and `PotionMacroScriptParityTest` reads the script's literals and its rest expression and fails
  the build when either parts from `PotionMacroPlan` again.
- **S8.5** Verify on device with a Bedrock APK: the burst's throw count matches the plan, the game's
  own log shows ordinary use, and the macro stops when the script is disabled. **Open:** this
  container cannot run arm64 guests (the emulator refuses them on an x86_64 host), so it needs an
  arm64 phone. The Bedrock 1.26.60 APK is fetched and hash-checked (`50b166f8…86081f`, arm64-v8a
  only) and ready for that run.

Until S8.1–S8.3 existed, a script that "pressed use" was a script that could not act — the
badge-don't-fake rule from `module-availability-badge-do-not-silently-no-op.md` applies to the
script catalogue exactly as it applies to the mod catalogue.

## 5.2 The surface, measured (2026-12-13)

`scripts/berry_capability_probe.py` turns the IDL into a measurement instead of a claim: it generates
a Luau script that checks every declared `fn` for registration and calls the read-only ones through
the real bindings (`berry-run run --dev`), then writes `docs/BERRYAPI_CAPABILITY_PROBE.md`. Mutating
functions are registration-only by design — a probe must not write, connect or inject.

Result against the shipped surface (IDL 1.1.0 = `origin/main` `0ce972e`, the commit the bundled
`libBerryAPI.so` was built from):

| | count |
|---|---:|
| declared functions | 506 |
| **missing from the VM (drift)** | **0** |
| answered with no game at all | 137 |
| registered, no service behind it | 57 |

Zero drift is the headline: the IDL and the binary agree function for function. The 57 that do not
answer are the interesting half, and the reasons are specific:

- `Player.*` (20) → `no level seam bound`. The host fills exactly **one of the twelve seam slots**
  (`get_local_player`, `BerrySeamProvider.hpp`); `all_entities`, `get_block`, `raycast_*`,
  `entities_in_*`, `get_time`, `get_biome`, `get_light`, `get_chunk_state` are null, which BerryAPI
  reads as its fail-closed default.
- `World.*` (14) and `Entity.*` (10) → the same null slots. `World.block_at` answers `0`, which is
  "no data", not "air".
- `Pvp.cps`, `Packets.summary`, `Cosmetic.equipped/equip/unequip/peer`, `Crystal.analyze/arm`,
  `Hud.tween`, `CombatState.note_click` (argument validation) → need the game loop, a packet
  capture, an equipped loadout or a valid button name.

**Consequence for the plan.** `CombatState` (26/26), `Pvp`, `Render`, `Perf`, `Hud`, `Ui`, `Mod`,
`Input`, `Events`, `Server`, `Chat`, `Screen`, `Inventory`, `Fs`, `Audio`, `Package` answer today, so
S6.1's HUD and the potion macro are the right kind of script and S6.2 (cosmetics animation through
`Animator`) is reachable. World/entity reading is **not** a scripting problem: it is the seam work
(`docs/agents/update-list-audit-…`, `native-entity-camera-feed-…`), and until those slots are filled
the 112 `ENGINE_HOOK`/`SERVER_DECIDED` entries stay badged — S6.3 is therefore a guardrail, not a
port.

## 5.3 Animator: real, and not connected to anything yet

Probed headlessly through `berry-run` (no game): all 22 `Animator` functions are registered, and the
clip pipeline works — `add_clip`/`add_key`/`play`/`sample`/`pose`/`save` answer, interpolation is
linear (`rx` 0→10 between t=0 and t=1 samples as 5 at t=0.5), and the library authors two built-in
clips at attach: `builtin.cape.flap` (back bone, 2 s, ±12°, z −0.08) and `builtin.aura.spin` (torso,
3 s, 180°/s, scale 1.1).

Three things follow, and only the first is good news:

1. **The API is complete.** A script can author, play, sample and persist clips today.
2. **One documented answer is wrong.** `animator.add_key` with an unknown bone *raises*
   (`unknown bone 'tail'`, `core/script/api_bindings.cpp:2905`) although the IDL says it returns
   false. A script that branches on the return value dies instead. One-line upstream fix (return
   false) or a doc fix; either way it is not worked around here.
3. **Nothing renders the pose.** The library wires the animator in through `AnimatedSkeletonSource`
   over the host's `playerModelSkeleton_` (`core/client/client.cpp:74-76`), and the only way to
   install that skeleton is `Cosmetic.set_player_model_hook` — which the sweetloader never calls.
   Our cosmetics renderer draws from its own `BoneMatrixSource` and never asks for the pose, so
   `animator.play` today moves a pose nobody reads.

**S6.2 therefore has two routes, and both need a device to verify:**

- **A — install BerryAPI's player-model hook** (`set_player_model_hook(target, reader)`): BerryAPI
  then resolves *and draws* cosmetics through the animator seam. That deletes our native renderer's
  role and risks the whole cosmetics pipeline; rejected unless the native path is being retired.
- **B — export the pose** (`BERRY_AnimatorPose`, a small struct array + size/ABI pins) and apply the
  offsets in `NativeRenderHook` on top of the bone matrices it already composes. Additive, no change
  to what draws, but it needs a `libBerryAPI.so` rebuild (NDK 28.2, signature table) and a device
  run to prove the rig moves.

B is the recommendation. It is the first entry in the next task list; A stays documented as the
alternative so nobody re-derives it.

## 5.4 The cosmetics blocker is bones, not the renderer choice

Measured on the real 1.26.60.28 `lib/arm64-v8a/libminecraftpe.so` (368,150,880 bytes, extracted
from `minecraft-26-60-28.apk`, mcpedl `file_id` 7572 — byte-identical to the build in
`native-cosmetics-seams-verified-offsets.md`).

**Both routes need the same missing input.** `pl::cosmetics::NativeRenderHook` is fail-closed by
design: with no `BoneMatrixSource` installed it composes no anchor and draws nothing, which is why
cosmetics are invisible today — not a regression, a missing input. BerryAPI's device path needs the
same thing from the other side: `PlayerModelHook::Handle(self, entity, ctx)` refreshes its cache
through a host `PlayerModelBoneReader` whose `boneTransform` is required (`set_player_model_hook`
returns `BERRY_COSMETIC_BAD_READER` when it is null). So route A (let BerryAPI draw) removes the
*drawing* code, not the *bone* problem.

**What the binary offers, resolved with the same method `Vtable.cpp` uses** (the resolver reproduces
the documented `LivePlayerRenderer` vtable exactly — typeinfo `0x15145508`, vtable `0x15144a68`,
slot 17 → `0xaeaefb4` — so the numbers below are trustworthy):

| name | typeinfo | vtable | slots |
|---|---|---|---|
| `LivePlayerRenderer` | `0x15145508` | `0x15144a68` | 19, slot 17 = render `0xaeaefb4` |
| `SkeletalHierarchyBone` | `0x15213938` | `0x15211b90` | 2 (`0xb869e2c`, `0xb869e4c`) |
| `SkeletalHierarchy` | `0x15213948` | `0x15211bb0` | 2 (`0xb869e8c`, `0xb869f10`) |

- `Skeleton` is **not a class**: the only `Skeleton` string (`0x45e8931`) sits in an entity-name
  table (`Piglin\0Pillager\0Shulker\0…\0Skeleton\0…`). Do not chase it.
- `SkeletalHierarchy` / `SkeletalHierarchyBone` are real polymorphic types, but both vtables hold
  only a destructor pair — **there is no virtual bone accessor to call**. Bones are read by plain
  field access inside the render body, so this is a disassembly pass, not a slot lookup.
- `PlayerModel` / `ModelPart` have no typeinfo at all (non-polymorphic, like `Skin`).
- The render body is reachable and disassembles; it makes an indirect call through `[x8 + 0xf8]` on
  its third argument, so the model/actor it draws is passed in, not stored at a fixed offset. That
  is the thread to pull: recover the call in that body that turns a hierarchy + bone index into a
  matrix, and call *it* (a pinned address the rules system can carry) rather than reading fields.

**Consequence for the plan.** A vs B is decided *after* a bone accessor exists. Until then both are
inert, and the next block of work is the disassembly spike on `0xaeaefb4`, not a renderer swap.
