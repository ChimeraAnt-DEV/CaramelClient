## World Edit and command effects (real world changes without offsets)

The client cannot write blocks or send packets: the game strips its symbols, `BlockSource`'s block
setter is behind inlined accessors, and the network seam has no send target (see
`world-reconstruction-re-groundwork.md`). The one channel that changes the world for real is the
game's **own command engine**, typed through the same key-injection path a player's chat uses:
`ChatInjector` → `PreloaderInput.onKeyEvent`. Everything in this area is built on that, and every
entry says so in its scope note.

### `util_world_edit` — World Edit

Axiom's editing model, expressed as Bedrock commands. `WorldEditPlan`
(`core.mods.inbuilt.catalog`) is the pure planner; `WorldEditDialog` (`launcher.core.content`) is
the editor.

- Modes map onto `/fill`'s own arguments: `FILL`, `HOLLOW` (`hollow`), `OUTLINE` (`outline`),
  `REPLACE` (`replace <oldBlock>`), plus `WALLS`, which is four thin cuboids because Bedrock has no
  wall primitive.
- `/fill` refuses more than 32768 blocks per call, so a large cuboid is split into slabs along its
  longest axis; each emitted command stays inside the limit.
- `sphere`/`cylinder` are one `/setblock` per block and capped at radius 12 (`MAX_SPHERE_RADIUS`);
  a bigger radius is refused with a message that points at the cuboid mode, not silently typed.
- `clone` is a single command and refuses a volume above the fill limit.
- Coordinates are validated before anything is typed: y must be inside `-64..320`, x/z inside the
  30-million border, and a block id may only contain `[A-Za-z0-9_:.-]` (a `;` in a block id would
  otherwise be a second command).
- The dialog prefills the corners from the local-player feed when it has a reading, and types the
  commands 180 ms apart so each has committed before the next starts.

What it cannot do, and does not pretend to: no brush preview, no block reads (so no undo from the
world's contents), and no schematic export. Undo means running the opposite edit. A session without
cheats or operator refuses the commands — the dialog's message says that before anything is typed.

### The wand (`WorldEditWand`) — a tool without reading the inventory

Axiom's axe is held-item plus click. The client can see neither, so the wand is a key instead
(`G`, unbound in vanilla): first press sets corner 1 at the local player's own reading, second
press sets corner 2, third press applies the **last edit the dialog ran** (the dialog calls
`WorldEditWand.configure` when it executes). Corners come from the same position feed the dialog
prefills from, so the wand never guesses. `MinecraftActivity.dispatchKeyEventWithController`
offers the key to the wand before the game sees it, so a captured corner never also swings.

### `combat_potion_macro` — the one real combat effect

Most combat modules are overlays or input shaping because the world write they would need is not
reachable. The exception is an effect the command engine can apply: `CombatEffectDialog` types
`/effect @s <id> <seconds> <amplifier> true` for strength, speed, resistance, regeneration,
absorption, fire resistance, jump boost, night vision or haste. It is a macro, not a cheat engine:
the server decides whether the command runs, and the scope note says so.

### Why the rest of the combat set stays overlay-only

`hitbox`, `hit_registration`, `crystal_optimizer` and `hit_timing` would each need a native write
(entity bounds, hit packets, block placement). Wiring them blind would be a per-build offset
project with a real ban surface, and the honest badge (`ENGINE_HOOK`) is what the catalogue shows
instead. Do not "implement" one of them by drawing an overlay and calling it a world effect.
