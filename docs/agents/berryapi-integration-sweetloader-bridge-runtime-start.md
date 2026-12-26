## BerryAPI integration (sweetloader bridge + runtime start)

> The script host is bundled but off: the bridge calls `BERRY_Inject()`, not
> `BERRY_InjectWithConfig`, so `script_directory` is never set. The capability audit, the
> "scripts vs Rust vs native `.so`" verdict, and the phased task list live in
> [berryapi-script-modules-plan.md](berryapi-script-modules-plan.md).

BerryAPI (`libBerryAPI.so`, https://github.com/Lynxifyy/BerryAPI) is a separate Bedrock client
runtime. The launcher never links it at build time: the sweetloader `dlopen`s the bundled
`app/src/main/jniLibs/arm64-v8a/libBerryAPI.so` and talks to it through its small C ABI
(`BERRY_Inject`/`BERRY_Detach`/`BERRY_IsAttached`/`BERRY_Version`, the world seam
`BERRY_SetWorldSeam`/`BERRY_HasWorldSeam`/`BERRY_WorldSeamStructSize`/`BERRY_WorldSeamAbiVersion`,
and the replay/governor surfaces `BERRY_GetReplayApi`/`BERRY_GetGovernorApi` + their
`StructSize`/`AbiVersion` getters).

The bridge lives in `sweetloader/src/pl/runtime/BerryApiBridge.cpp` + `BerryApiJni.cpp`, with the
mirrored structs in `BerrySeamProvider.hpp`, `BerryReplayMirror.hpp` and `BerryGovernorMirror.hpp`.
The Java surface is `org.chimeramc.client.preloader.BerryApi` (file under
`launcher/sweetloader/`, package `org.chimeramc.client.preloader` to match the JNI names).

**The ABI is verified against the shipped binary, not assumed.** Disassemble the bundled `.so`
(`llvm-objdump -d` from the NDK) and read the constants the getters return. They currently are:

| surface  | `sizeof` | ABI | mirror `static_assert` |
|----------|---------:|----:|------------------------|
| world seam | 112 | 8 | `SeamMirror` == 112, `kHostSeamAbiVersion` == 8 |
| replay     | 144 | 2 | `ReplayApiMirror` == 144, `kHostReplayAbiVersion` == 2 |
| governor   |  48 | 1 | `GovernorApiMirror` == 48, `kHostGovernorAbiVersion` == 1 |
| cosmetic   | 168 | 2 | `CosmeticApiMirror` == 168, `kHostCosmeticAbiVersion` == 2 |

A mismatch is refused by a number (`MirrorMatches`), so a layout drift can never be bound through.

**Bundled binaries.** `libBerryAPI.so` is a prebuilt from `Lynxifyy/BerryAPI` `main`
(`512585a`, "own the .caramelcos binary format and a real cape mesh"), built with
`tools/build-android.sh` for `arm64-v8a` against NDK 28.2.13676358 (API 28). That commit
adds the `.caramelcos` (`CMCS`) loader and the real `10x16x1` cape mesh, and appends
`load_caramelcos` to `BerryCosmeticApi`, bumping `BERRY_COSMETIC_ABI_VERSION` to 2. The
sweetloader mirror therefore moved to 168 / `kHostCosmeticAbiVersion` 2; every other C
ABI header is unchanged. The build exports 36 `BERRY_*` symbols (the previous set plus
`BERRY_LoadCaramelCos`).

`libdobby.so` is built from the Dobby snapshot vendored in BerryAPI, with the missing
`DobbyGetVersion` definition added (`docs/patches/dobby-get-version.patch`). BerryAPI's
`DobbyBackend::CanHook()` probes that symbol, so `libBerryAPI.so` imports it. The pair
bundled before this sync had the same gap — the old `libBerryAPI.so` imported
`DobbyGetVersion` and the old `libdobby.so` did not export it — so `dlopen(RTLD_NOW)`
failed with "cannot locate symbol DobbyGetVersion" and BerryAPI was dark on device even
though `verify_berryapi_abi.py` passed (it did not look at Dobby then).
`scripts/verify_berryapi_abi.py` now checks both binaries, so a stale or mismatched
`libdobby.so` fails the same gate as a stale `libBerryAPI.so`.

**The core entry points return `int`, not C++ `bool`.** BerryAPI's header says so explicitly: a
1-byte `bool` return leaves the upper result-register bytes undefined, so a caller that declared
`bool (*)()` can read a live `BERRY_IsAttached()` as false. The bridge resolves `BERRY_Inject` and
`BERRY_IsAttached` as `int (*)()` and compares `!= 0`, and `verify_berryapi_abi` fails the build if
the typedefs drift back to `bool`.

**The runtime must be started, or every BerryAPI feature is silently dark.** `BerryApi.ensureAttached()`
and `BerryApi.bindWorldSeam()` are called from `ModManager.pumpBerryRuntime()`, which
`MinecraftActivity.tick()` pumps once per process — the same deferred point the native hooks install
from, because attaching in `onCreate` sees a partially mapped `libminecraftpe.so` and bails. It is
fail-closed and one-shot: a missing library or a failed attach leaves the capabilities off, and
Diagnostics/About report `BerryApi.summary()`. `BerryRuntimeWiringTest` pins this wiring, because it
was missing once and the build could ship with the runtime never attached.

**What the seam can answer, and what it cannot.** The sweetloader fills only the local-player slot
(`get_local_player`), read from the `ClientInstance` vtable slot the render feed already uses. It
cannot enumerate other entities, read a block, or read level time: the game strips its symbols, so
there is no anchor, and inventing one is the over-claim this module exists to avoid. A world seam
alone therefore turns on nothing that needs an entity feed — see the update-list audit note and the
native entity/camera feed note. The modules that need that feed stay badged rather than reporting a
reading that was never taken.

## The overlay draws on the render thread, not the tick thread

`Engine::OnFrame` runs on the game's tick thread, which has **no current EGL context**. The HUD
batch is built there (`Hud::Present` → `Renderer::EndFrame` → `RenderSeam::Present`), so
`BackendSeam::Present` only *stages* the batch; `RenderSeam::FlushPending` presents it. The
sweetloader/rustyloader `eglSwapBuffers` record stub calls `pl::berry::PresentPending()` (resolved
as `BERRY_PresentPending`) immediately before the real swap, so the overlay lands in the back buffer
the game is about to present.

Two consequences that cost a session each:

- **Screen size must come from the swap thread.** `screenSize()` falls through to
  `IRenderBackend::SurfaceSize()`, which queries `eglGetCurrentSurface(EGL_DRAW)` and returns
  (0,0) on the tick thread. The GLES backend therefore caches the size it sees while the context
  is current, and `FlushPending` refreshes that cache on every swap (even with no batch pending).
  Without the cache the renderer's frustum culls every rect at 0x0 and the batch is always empty —
  `hud.stats()` still reports `drawn=1`, so the HUD counters are not proof pixels were emitted.
- **The running preloader is RustyLoader, not SweetLoader.** `PreloaderLibrary` defaults to
  `librustyloader.so`; a change made only under `app/src/main/cpp/sweetloader` never reaches the
  device. Both forks need the same bridge + hook edit.

`hud.set_size` is a real binding: it must exist in `api/berry.idl` and be regenerated with
`tools/idlgen.py`, or `ScriptApi::Install` refuses it at startup and the bundled script dies on
`attempt to call a nil value` (the marker file then never updates, which looks like a stale run).

**Still open:** on device the overlay draws (the batch reaches `PresentBatch` at 2400x1080) but the
geometry lands at the left edge as a thin band instead of a 400x400 panel at (0,0), so the
projection/viewport the engine has current at swap time differs from the surface size the batch is
laid out against. Fixing that (query the engine's current viewport, or draw into an FBO sized to the
surface) is the next step; do not treat the HUD as shipped until a screenshot shows the panel where
the script put it.
