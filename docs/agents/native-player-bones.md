# Player bones: what the binary offers, and what is still missing

Cosmetics need one input: a world transform per bone of the local player, per frame. Both the
native renderer (`pl::cosmetics::NativeRenderHook`) and BerryAPI's device path
(`Cosmetic.set_player_model_hook` → `PlayerModelBoneReader::boneTransform`) consume that input and
both fail closed without it. This file records what has been recovered from the real library so the
next session continues instead of restarting.

Status: **not implemented.** Cosmetics still draw nothing. Everything below is measured, not guessed.

## Reproducing it

`tools/verify-binary` answers both questions the search needs, offline, from the stripped library:

```
tools/verify-binary libminecraftpe.so --typeinfo SkeletalHierarchy
tools/verify-binary libminecraftpe.so --xref 0x2fca24b
```

The control case is the vtable the repository already documented by hand, so a regression in the
resolver shows up immediately: `LivePlayerRenderer` → typeinfo `0x15145508`, vtable `0x15144a68`,
19 slots, slot 17 → `0xaeaefb4`. `tools/tests/verify_binary_xref_test.py` pins that when
`MINECRAFT_LIB` is set.

Input: `lib/arm64-v8a/libminecraftpe.so`, 368,150,880 bytes, from `minecraft-26-60-28.apk`
(mcpedl `file_id` 7572). Byte-identical to the build in `native-cosmetics-seams-verified-offsets.md`.

## Recovered (1.26.60.28)

| name | typeinfo | vtable | slots |
|---|---|---|---|
| `LivePlayerRenderer` | `0x15145508` | `0x15144a68` | 19; slot 17 = render `0xaeaefb4` |
| `SkeletalHierarchy` | `0x15213948` | `0x15211bb0` | 2 — destructor pair only |
| `SkeletalHierarchyBone` | `0x15213938` | `0x15211b90` | 2 — destructor pair only |

- **`Skeleton` is not a class.** The only `Skeleton` string (`0x45e8931`) sits in an entity-name
  table (`Piglin\0Pillager\0Shulker\0…\0Skeleton\0…`). There is no `Skeleton` typeinfo or vtable.
- **`PlayerModel` / `ModelPart` have no typeinfo at all** — non-polymorphic, like `Skin`. There is no
  slot to call for a bone.
- **No virtual bone accessor exists.** Both skeletal vtables hold only `{dtor, dtor-deleting}`, so
  bones are read by plain field access inside the model/render code.

### Hierarchy construction (the one solid layout fact)

The constructor that installs the `SkeletalHierarchy` vtable is at `0xb84e7c8` (`add x25, x25, #0xba0`
against page `0x15211000` → address point `0x15211bc0`). It builds the object as:

```
+0x00  vtable (0x15211bc0)
+0x08  int32 -1
+0x10  std::vector<SkeletalHierarchyBone>   // begin, end, cap at +0x10/+0x18/+0x20
```

- Each element is **0x40 bytes** (`x22 += 0x40`, allocation is `count << 6`), and its first qword is
  set to `0x15211ba0` — so that address is the element's vtable, not a `SkeletalHierarchy` slot.
- Elements are copied from a source array with **stride 0x220**, through the routine at
  `0x14dacb1c` (reached via a PLT thunk — see the caveat below). The loop compares
  `[element + 0x80]` against `[source + 0xbc]` and stores `-1` when they differ.

The element copy routine pins the 0x40-byte layout:

```
+0x00  u64          id / hash, copied from the source's first qword
+0x08  std::string  the bone's name (0x18 bytes, 0x08..0x20)
+0x20  u64          zeroed on construction
+0x3c  int32        index or parent, -1 when the source mismatched
```

**The bone name is stored in the element**, so a reader keyed by name (BerryAPI's `Bone` enum is by
name: `head`, `torso`, `leftArm`, …) can match on the string instead of pinning an index table. That
removes the third open question below.

## Caveat that costs time if missed

Many `bl` targets in a disassembly of this library land on **PLT thunks**, not callees: `0xfc27e9c`
and its neighbours are a run of `b <addr>` stubs. A call target read off a listing is therefore not
evidence of what was called. Resolve through the GOT before concluding anything about a callee.

## Open questions, in the order they block progress

1. **Where does the hierarchy pointer come from at render time?** The render detour currently
   forwards `x0–x7` untouched by design (`GamePlayerRender.cpp`: an unknown ABI must not be
   dereferenced), so nothing is known about which argument is the actor or the model. Either
   identify the argument from the render body, or find the model's hierarchy member offset.
2. **Is a world matrix stored per bone, or composed per draw?** The 0x40-byte element leaves 0x38
   bytes after the vtable — too small for a 4×4 matrix, so it is likely pose data (pivot/rotation)
   rather than a final matrix. If so, the matrix must be composed by the caller, and the useful
   target is the composition routine, not the element.
3. ~~Bone index ↔ name mapping.~~ **Answered**: the name string is inside the 0x40-byte element, so
   match on it directly. (The geometry loader that assigns indices compares part names too — one
   code reference to `leftArm` at `0x38d0e9e` → `0xc509074` — but the hierarchy is the easier source.)

## Acceptance test

A bone reader is correct when, on an arm64 device, the reported world position of the `head` bone
sits above the `back` bone's, both move with the player, and the values change when the player
crouches while the entity position stays put. Anything less (an address that resolves, a struct that
fills) proves nothing: a wrong reader and no reader look identical in every offline test.

## The alternative that was rejected

Anchor cosmetics to the entity transform (`Actor +0x230` position, `+0x238` rotation, both already
pinned) instead of a bone. It needs no disassembly and would draw today, but it cannot follow a
crouch or a cape swing, and attaching a hat to the body origin puts it in the wrong place. Recorded
here so the trade-off is a decision, not an accident.
