## Per-instance mod sets & the hero "N active" stat (core.mods.ModManager + MainActivity)
- Mods are already per-instance: `ModManager.setCurrentVersion(version)` points `modsDir` at `version.modsDir` and each instance keeps its own `mods/` + `mods_config.json`. Switching the selected version is what swaps the set тАФ there is no shared global list.
- The hero-card count (`stat_mods_count` = "%1$d active") is derived from the same `modsLiveData` list the Mods tab renders, via `Mod.countEnabled(list)` (a pure, null-safe helper). Do **not** compute it with a separate `ModManager` read at bind time: discovery runs off the UI thread and the version is bound after the observer is attached, so the bind-time read is the stale pre-load value (zero). Recompute in `updateModsUI` so it always reflects the instance actually selected.
- `updateModsUI` must refresh the stat *before* any early return on `binding`/`modsListContainer`; a plain "0 active" on first paint is the symptom of gating the refresh behind a null view.
- `ModEnabledCountTest` covers the counting (empty/null/all-disabled тЖТ 0, toggling, null entries).
- **A discovered package always reaches the list.** `getMods` walks `modOrder` first, then appends any
  descriptor the config's order list does not mention. A stale/short order list (older config, a
  repaired directory, or a write between discovery and save) used to hide every imported package and
  leave the Mods tab looking empty. The fallback keys off the ids actually discovered on disk.
- **Toggling reconciles first.** `setModEnabled` runs `reconcileModsState()` before resolving an id and
  adds the resolved id to `modOrder` when missing, so a row whose id arrived after the last config
  write can still be toggled.
- **The selected version is bound before the first read.** `MainActivity.refreshState` calls
  `ModManager.setCurrentVersion(selected)`; `MainViewModel` reacts to `modsChangedLiveData`, so an
  imported package appears without launching the instance first. Do not rely on the launch preparer to
  set the mods directory.
