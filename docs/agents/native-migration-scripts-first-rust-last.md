# Native migration: scripts first, BerryAPI second, Rust last

The question this answers: what should move out of Java, and in what order. The short answer is
that **Rust is the third option, not the first**, because the client already ships a native
runtime (BerryAPI, C++ behind a C ABI) that implements the systems people want to rewrite — and
the expensive part of this codebase is not the JVM, it is the duplication of that runtime in Java.

## 1. What is actually here

Measured on `main` (2026-12-17):

| Area | Files | Lines | What it is | Verdict |
|---|---|---|---|---|
| `core/replay` | 55 | 11,066 | packet capture, container format, camera paths, clip cards and dialogs | codec is duplicated; UI stays Java |
| `core/voice` | 20 | 4,175 | capture, Opus, jitter buffer, relay policy, channel directory | codec/jitter duplicated; policy stays Java |
| `core/packguard` | 6 | 979 | manifest/zip validation, asset hashing | pure functions, cheap, no runtime to move |
| `core/cosmetics` | 86 | 16,396 | catalogue, store, preview rasteriser, geometry | preview rasteriser is the only CPU-bound part |
| everything else (UI, launcher, activities) | ~640 | ~127k | screens, view models, Compose | stays Java |

Java/Kotlin total: 808 files, ~160k lines. A 10-20% move is 16k-32k lines, which is roughly
`core/replay` + `core/voice` + `core/cosmetics` — i.e. exactly the areas BerryAPI already covers
natively:

| BerryAPI module | Functions | Java it makes redundant |
|---|---|---|
| `Replay` (32) + `ReplayMod` (40) | 72 | `PacketReplayFile`, `ReplayExporter`, `ReplayCameraPathCodec`, `ReplayCamera` |
| `Voice` (22) | 22 | `VoiceCodec`, `VoiceJitterBuffer`, `VoiceAudioEngine` |
| `Cosmetic` (14) + `Animator` (22) | 36 | native cosmetics draw + bone animation, `CosmeticGeometry` |
| `Package` (6) + `Fs` (10) | 16 | pack validation and reads |

## 2. The rule: three tiers, in this order

1. **Script (Luau through BerryAPI).** Mod behaviour, HUD and overlays, macros, anything a user
   might want to change without a new build. No offsets, no JNI, hot-reloadable, signed
   (`berry_script_pubkey.txt`), and the intent layer already refuses world writes. This is where
   "most advanced client" features should be written, and it is why the HUD surface was
   reimplemented upstream rather than in a fork.
2. **BerryAPI native (C++).** Already in the process, already hooked, already owns the seams
   (world, replay, governor, cosmetics, render). When Java duplicates something here, the work is
   to *bind and delete*, not to rewrite.
3. **Rust.** Only for a measured CPU/allocation hot path that neither of the above owns.

Why Rust is last: every new `.so` is another ABI to keep in step, another loader to test, another
crash surface inside the game process — and, for a mod, the offset hunt the project is trying to
escape. A second native runtime next to BerryAPI buys nothing unless it is measurably cheaper on a
specific path, and the measurement tools (`perf.pipeline`, `hud.stats`, the governor's frame-time
stats) are already exposed as script bindings.

## 3. Where Rust would actually pay

Two candidates survive a cost test, both pure compute with no ABI risk and testable on the host:

- **Preview rasteriser** (`core/cosmetics`, software rasteriser: triangle split, float depth, atlas
  compositing). Pure function of (mesh, pose, camera) to a pixel buffer. No GL, no hooks. A Rust
  core with a C ABI (`pl::preview`) is a drop-in for the JNI call and can be fuzzed on the host.
- **Pack validation and hashing** (`core/packguard`, `core/inflate`): zlib inflate plus digest over
  a whole pack. Small, deterministic, and it runs on the launcher thread where a stall is visible.

Everything else either already exists natively (replay, voice, cosmetics draw, world reads) or is
UI, which must not move: activity lifecycle, Compose, and the launcher screens gain nothing from a
native rewrite and lose the tooling.

## 4. Sequencing

1. Bind the BerryAPI surface the client still calls in Java (replay first: `Replay` 32 +
   `ReplayMod` 40 are already in the binary), then delete the Java duplicate.
2. Same for voice: `Voice` 22 covers capture/encode/jitter; keep only the relay policy in Java.
3. Measure. If the preview rasteriser still dominates the cosmetics screen's frame time, extract
   it to Rust behind `pl::preview`; if pack installs still stall the launcher, move inflate/digest.
4. Only then consider Rust for replay scrubbing, and only if the BerryAPI path shows a hitch.

## 5. Toolchain reality

- No `cargo`/`rustc` in this container, and no Android Rust targets installed. Adding Rust means
  rustup plus the NDK r28 toolchain in CI, and a `cargo` step in `CMakeLists.txt`/Gradle.
- There is no KVM here, so a Rust module cannot be runtime-verified either: the verification would
  be the same as for the C++ preloader — host tests plus a device run.
- Until those exist, a Rust migration would be unbuildable in this repo, which is the strongest
  argument for doing the binding/deletion pass first: it needs no new toolchain and removes more
  Java than a Rust rewrite of the same code would.
