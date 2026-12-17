# Potion macro: an input burst, on two paths

The potion macro throws the potions in a set of hotbar slots at a cadence the player picks. It
exists twice on purpose:

- **Java, and still the reference path:** `core.mods.inbuilt.catalog.PotionMacroPlan` (the
  schedule), `launcher.core.content.PotionMacroDialog` (the UI and the runner), and
  `core.backend.GameBridge` / `AndroidGameInputHost` (the delivery).
- **As a script module (S8.4, shipped):** `potion_macro` in the bundled
  `assets/berry/scripts/main.luau`, which asks `intent.request("use_input")` for each press. The
  library validates it, the client's injector turns it into a `MotionEvent`, and it lands on the
  same `GameBridge` path — one definition of "a use press", two triggers.

This note started as an argument that the macro could not be a script. Half of that argument did
not survive the frame pump (`BERRY_OnFrame`, so `on_frame(dt)` runs per frame, not per 50 ms tick)
and the injector seam (`BERRY_SetInputInjector`). What did survive is recorded under "what the
script cannot do", because it is the part still missing.

## What the macro does

`PotionMacroPlan.plan` / `planRapid` are pure and JVM-testable: they turn (slot, count, cadence)
into a list of `SELECT_SLOT` and `USE` steps with delays. The dialog posts each step to the main
thread, and `perform` maps it to `GameBridge.selectHotbarSlot` or a
`GameBridge.sendMouseButton(BUTTON_SECONDARY)` press/release pair. `AndroidGameInputHost` builds the
same `KeyEvent`/`MotionEvent` a physical device produces and hands it to
`Activity.dispatchGenericMotionEvent`, which is the path the game's own input handler reads.
Nothing reaches into game memory, so the server sees an ordinary throw.

"Rapid" mode removes the game's own use-animation wait by switching to the next potion slot between
throws: a new slot re-arms the use, so the next press is a new throw rather than a press the game
swallows. That is an input-ordering trick, not a cooldown edit, and it is capped at eight throws a
second with jitter, with a rest after each burst.

## The script path

`potion_macro` declares a toggle, a keybind (`V` by default), a throws slider (1..8) and a cadence
slider (60..1000 ms) — the same clamps as `PotionMacroPlan`, and the same rest after a burst
(`max(400 ms, 1.5 × burst length)`). On a rising edge of the keybind it sends `throws` presses,
one per cadence, through `intent.request("use_input")`, and reports the outcome in the HUD panel
(`sent 3`, `refused`, `off`). A refused press ends the burst; it is never retried, because the
library refuses for a reason (no injector, budget, server policy) and retrying would spin.

Two properties are deliberate: a held key is one burst (rising edge only), and the macro is guarded
by its own `pcall`, so a refused press cannot take the HUD panel down with it.

## What the script cannot do, and why the dialog stays

The API has **no hotbar-slot write**. `Inventory.selected_slot()` is a read; nothing selects a
slot. So the script can do the plain burst (the player selects the potion slot; the macro presses
use) but not rapid mode, which is exactly the slot-cycling that removes the game's delay. Closing
that gap needs a `select_slot` intent in the IDL plus a host action behind it — the same shape as
`use_input` — and a policy entry, because changing the held item is a bigger claim than pressing
use.

Until then the Java dialog stays: it is the only path with rapid mode, and it is the schedule the
script is tested against. Do not delete it before a device run compares the two (S8.5).

The other half of the original argument still holds and is why the macro is *not* third-party: it
is first-party and signed, the schedule lives in the client, and a script can be disabled,
suspended or reloaded while the user expects the burst they asked for.

## Checking the script without a device

The schedule is ordinary Lua, so it can be driven with stubs:

```bash
lua5.4 - <<'LUA'
-- stub hud/pvp/mod/input/intent, then load the script and call on_frame(dt)
LUA
```

The cases worth pinning are the ones the Java tests pin: a rising edge sends exactly `throws`
presses, a trigger inside the rest window is refused, `throws=0` clamps to 1, a refused press ends
the burst, and disabling the module stops an armed burst.

## Where a script does fit

A script can ask for a single press through `intent.request("use_input")`. BerryAPI validates the
intent, the server profile and a 32-press-per-second budget, then calls the injector the client
installed: `pl::berry::InstallInputInjector` (native, in both loaders) →
`org.chimeramc.client.core.berry.BerryInputBridge.requestUse` → the same `GameBridge` path the
macro uses. So there is exactly one definition of "a use press" in the client, and a script can
trigger it — but the *burst schedule* stays first-party, because the schedule is the part that
must not depend on a tick boundary or on a script being installed.

`BerryInputBridge` posts to the main thread (the dispatcher must be driven from there) and answers
"queued", with at most four presses in flight so a stalled game thread cannot accumulate releases
that fire as one long hold. The library treats a refused press as "not delivered", so a script sees
the feature as unavailable rather than a press that vanished.

## Do not regress

- The press is a `MotionEvent` through the activity's dispatcher. If a future change "optimises"
  this into a direct call into the game's input handler, it becomes an offset-bearing hack that
  breaks on the next Bedrock update.
- The in-flight cap and the clamp on the hold are load-bearing: without them a stalled main thread
  turns a burst into a hold, which changes what the game does.
- `-keep class org.chimeramc.client.core.berry.BerryInputBridge` in `app/proguard-rules.pro` exists
  because native code looks the class and method up by name; dropping it makes the feature work in
  debug and fail silently in release.
