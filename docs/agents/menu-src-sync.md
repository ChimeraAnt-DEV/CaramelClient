## Shared Mod Menu sources (`src/pl/menu`) — keep the two preloaders in sync

`SweetLoader` and `RustyLoader` both compile the in-game Mod Menu from their own
`app/src/main/cpp/<loader>/src/pl/menu/` tree. The two trees are **byte-identical**; the only
per-crate difference is the runtime logger symbol, which each crate exposes as `plRuntimeLogger`
(an alias in `include/pl/Logger.hpp` pointing at `sweetLoaderLogger` / `rustyLoaderLogger`).

## Why
A menu fix (Replay tab, header icon, drag spring, VoiceTab, Settings, StudioTab) applied to one
preloader and not the other makes the two builds behave differently for the same code, and the drift
is invisible until someone tests the other build.

## Check
Run from the repository root before committing any `src/pl/menu` change:

```sh
scripts/check_menu_sync.sh
```

It runs `diff -rq` over both `src/pl/menu` trees and exits non-zero on any difference.

## Fixing drift
Apply the edit to one tree, then copy the changed file(s) into the other submodule (they must stay
byte-identical). Do not introduce per-crate `#ifdef`s inside `src/pl/menu`; if a crate-specific
symbol is needed, add a same-named alias in that crate's `Logger.hpp` (or another shared header) so
the menu source itself stays identical.
