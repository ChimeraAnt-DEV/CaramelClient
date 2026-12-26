## BerryAPI cosmetics and the Rust + React stage

BerryAPI is the single owner of cosmetic assets, geometry, textures, animation and the in-game draw.
RustyLoader and SweetLoader are preloaders: they forward the player matrix, the active bone
transforms and the render-hook callbacks through `BerryApiBridge.h` / `BerryCosmeticMirror.hpp` and
must not grow new parsers, geometry builders or asset caches. CaramelClient owns the launcher stage
and the fallback preview; it does not duplicate the in-game render path.

### `.caramelcos` (`CMCS`), version 1

One self-contained binary per cosmetic: a fixed little-endian header, a bone tree, pre-triangulated
vertices (position, normal, uv, bone, material), u32 indices, materials (RGBA + flags), optional
keyframe clips, and the embedded texture (PNG or raw RGBA8). Bone and clip names are FNV-1a 32-bit
hashes so the C++ loader and the Rust decoder agree without strings.

- Decoder: `stage-core` `src/cosmetics/cmesh_codec.rs` (validates magic, version, slot, every count
  and length; rejects truncation, trailing bytes and non-finite floats).
- Keyframes: `src/cosmetics/anim_eval.rs` interpolates each `(bone, channel)` and clamps at the ends.
- Compiler: `app/src/main/rust/cos-pack` reads Blockbench `.geo.json` (box-array and per-face UV
  forms) plus a texture and writes the blob. It depends on `stage-core` for `encode`/`Cmesh`, so the
  format has one definition.
- Built asset sample: `cos-pack ../../resources/cosmetics/models/hats/orig_acorn_cap.geo.json …
  --slot hat` packs the real acorn cap (5 cubes, 120 vertices).

Do not reintroduce runtime JSON/Base64 in BerryAPI's asset path; keep `json_min.h` / `Base64Decode`
behind legacy compatibility only.

### Rust character stage (`stage-core`)

Pure Rust, no external crates, so it runs under `cargo test` on the host and as
`wasm32-unknown-unknown` in the WebView. Modules: `math` (Vec3 + xorshift), `skin` (eye-row
detection and eyelid tint), `rig` (bone table + AABB raycast), `blink` (2.8–6.2s timer, double blink,
`EyeState` overrides), `pose` (breathing, weight shift, critically damped head look), `cape` (slab
geometry and blast impulse), `hit` (0.45s fuse, trauma squared, rapid-tap dizzy), `particles`
(bouncing debris + smoke, finite and draining), `world_stage` (icon → horizon/ground/podium colours +
parallax). `Stage` aggregates them; the wasm exports are scalar getters the JS bridge polls.

`cargo test` covers cape UVs, codec round-trip/rejection, blink timing and `Wince`, posed-bone
raycasting, debris bounce/drain/min-finite, world podium fallback and the end-to-end head-tap blast.

### Launcher stage (`stage-web`)

React + TypeScript + Three.js under version control at the repo root. Vite builds one classic
(IIFE) bundle into `app/src/main/assets/stage/` because Android WebView blocks `type="module"`
scripts loaded from `file://`. The bundle, `index.html` and `stage_core.wasm` are committed so an
Android-only build packages them; pass `-PbuildStageCore` / `-PbuildStageWeb` to Gradle to
regenerate from source.

`ReactStageWebView` (Kotlin) loads `file:///android_asset/stage/index.html` and pushes one JSON
payload into `window.caramelStage.configure`: the skin as a PNG data URL, the equipped cape colours,
the last-played world (name + `256x144` icon) and the equipped cosmetic ids. It prefers the Rust
wasm core and falls back to the mirrored JS core when the wasm is absent. `CaramelSkinPreview` hosts
it and keeps the patched `CapePreviewView` as the fallback when the stage assets are missing
(`ReactStageWebView.isAvailable`).

### Cape correctness (do not regress)

- `CapeAtlas` is the only place the official 64×32 cape layout is described: `FACE_OUTER (12,1,10,16)`,
  `FACE_INNER (1,1,10,16)`, `EDGE_LEFT (0,1,1,16)`, `EDGE_RIGHT (11,1,1,16)`, `EDGE_TOP (1,0,10,1)`,
  `EDGE_BOTTOM (11,0,10,1)`. The outer/inner values match the in-game renderer.
- `PreviewCapeScene` emits a crisp UV-mapped `10×16×1` slab sampling those rects; there is no
  per-cell flat-colour quantisation and no averaged vertex-normal extrusion.
- `CosmeticLayering.CAPE_Z = -2.05f` sits the cloth flush at the shoulder hinge just behind the
  `-2.0f` body back; the rest tilt separates the hem, as in vanilla.
- `CapeGeometry` ships a real `cape_panel` cube (10×16×1, pivoted at the shoulders) instead of
  `"cubes": []`, and `NativeCosmeticsBridge` publishes it.
