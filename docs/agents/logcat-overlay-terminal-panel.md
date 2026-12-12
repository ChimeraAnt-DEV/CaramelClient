# Logcat overlay (`ui.dialogs.LogcatOverlay` + `LogcatOverlayManager`)

## What it is

A draggable, resizable, minimisable terminal panel drawn in a `WindowManager` overlay, so it stays
on top of whatever the launcher is showing. Header icons: filter, auto-scroll, pause, copy, share,
clear, close. It is enabled from Settings → Developer (`show_logcat_overlay`).

## Where the lines come from

`startReader()` runs `logcat -v threadtime --pid <our pid>`. The `--pid` filter is deliberate and is
the whole reason the panel works at all:

- Android only lets an app read its own log since API 30; a plain `logcat` without `--pid` returns
  other processes' lines only with `READ_LOGS`, which is a system permission.
- So the panel shows **this process only** — the launcher. The game runs in the Mojang package in its
  own process, so in-game engine logs cannot appear here, and nothing in the launcher can change
  that. The in-game Mod Menu panel is a separate surface fed by the client's own log file.

Do not "fix" the empty panel by dropping `--pid`: that yields a permission error and an empty list,
which is exactly the "logcat never shows anything" report.

## Two sizing traps (both were live bugs)

- `overlay_container` was `280dp` wide with seven 28dp header buttons, which left ~40dp for the
  title: "Logcat: live" wrapped into three stacked fragments and the panel was too narrow to read a
  stack trace. The panel is `380dp` and the title is single-line + ellipsised.
- The width is persisted on drag (`log_overlay_w`). A width saved under the old layout wins over the
  new one, so the key is now `log_overlay_w2` — the migration is the only reason the key has a
  suffix, not a second store.

## Settings search

The flag lives in the Developer section, which only renders when `developerMode` is on. Searching
"logcat" therefore found nothing on a fresh install. The gate is now
`developerMode || (searching && flagsToShow.isNotEmpty())`, and `SectionHeader` hides itself while a
search is running so empty sections no longer print their title over blank space.
