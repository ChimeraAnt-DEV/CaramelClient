# Potion macro: an input burst, and why it cannot be a script

The potion macro throws the potions in a set of hotbar slots at a cadence the player picks. It is a
first-party feature built from `core.mods.inbuilt.catalog.PotionMacroPlan` (the schedule),
`launcher.core.content.PotionMacroDialog` (the UI and the runner), and `core.backend.GameBridge` /
`AndroidGameInputHost` (the delivery). It is not a BerryAPI script, and this note records why, so
the next person does not "simplify" it into one.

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

## Why it is not a script

1. **A script's timeline is the tick.** The script host is pumped from the game's 20 Hz tick, so
   every script-visible moment is a 50 ms boundary. The macro's cadence floor is 60 ms and its
   rapid gaps are jittered around 130 ms; rounding those to 50 ms boundaries turns a burst into a
   metronome with a tick of added latency, and the "switch slot, then press" ordering can land in
   the same tick, which is exactly the ordering the game swallows.
2. **The macro is first-party and must not depend on the script host's lifecycle.** A script can be
   suspended after an error, reloaded when its file changes, or simply not installed. A user who
   pressed "throw" must get the whole burst or a clean refusal, never half a burst because a
   third-party file was mid-reload.
3. **Authority.** Script intents pass through the server policy profile and a script's grant set,
   which is right for third-party code. The macro is the user acting: it has its own caps
   (`MAX_THROWS`, `MAX_RAPID_THROWS_PER_SECOND`, the rest period) and its own availability check
   (`GameBackend.Feature.HOTBAR_SLOT` and `MOUSE_BUTTON`), and it reports what it did. Making a
   built-in feature require a signed script to exist would invert who is allowed to do what.
4. **Testability.** The schedule is a pure function with unit tests; the delivery is an interface
   with a fake backend in tests. A Luau implementation would move both out of reach of the client's
   test suite, and a manifest update could change the behaviour of a shipped button.
5. **"No Bedrock delay" is an input property.** The wait the user wants gone is the game's own
   use-animation gate. The only honest way through it is to make each press a *fresh* use (slot
   switch, which the macro does) — a script cannot influence that, it can only ask for a press.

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
