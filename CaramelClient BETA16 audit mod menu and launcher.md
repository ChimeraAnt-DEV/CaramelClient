# CaramelClient BETA16 audit: the mod menu and the launcher

*Standalone report. The matching fixes are in the patch zip `caramel-beta16-patches.zip`, and this document says which patch covers each finding. Inputs: `CaramelClient-main_c25055` (BETA16), `SweetLoader-main_207d63`, `CaramelClient-UI-pack-main`, your screenshot and the earlier recordings. I had no device. Tags: VERIFIED means I read the code and the mechanism is certain. LIKELY means the code explains it but I have not seen it run. NOT PROVEN means I could not find the cause and say so.*

## 1. The short version

The menu works now, and your screenshot shows it. What you are seeing as a skeleton is real, and most of it is in the code rather than in how it looks:

- **Every control on the native Settings tab is dead.** They write into a field nothing else reads, and nothing is saved.
- **The module grid cannot scroll.** It stops at the bottom edge of the panel, so only about six modules can ever be reached.
- **The X button never closed the menu.** Two separate bugs hid each other.
- **The HUD editor exists but has no way in.** The flag that turns it on is never set anywhere.
- A good share of the modules marked "Unavailable" are meant to be: server-decided modules are unavailable by your own design.

I wrote 15 patches for these and the other items below. The SweetLoader ones were compiled for syntax and three host tests were run. The Java, Kotlin and Rust could not be compiled here, and nothing was run on a device.

## 2. Findings, by what you reported

### 2.1 "The whole mod menu is mainly a skeleton" (VERIFIED)

| What is wrong | Evidence | Patch |
| --- | --- | --- |
| Settings tab is all dead controls | The toggles (auto-join, chat, notifications, smooth camera), sliders (menu scale, blur) and swatches only read and write `MenuState` fields. Nothing outside the tab reads them, and nothing persists them | SweetLoader 02 replaces them with real settings |
| Only \~6 modules reachable | `ModsTab` breaks out of its card loop at `a.y > o.y + kSize.y - 20`, with no scrolling | SweetLoader 03: a scrolling grid with a finger-sized scrollbar, and the wheel and pad work too |
| Blank space on the right | The grid fills about 440 of the 1040 pixels, and the rest is empty | SweetLoader 03: the "Last world" card |
| "Unavailable" everywhere | Aim Assist, Air Strafe, Anti-Knockback and the like are marked server-decided in `ModAvailability` on purpose. That is the honest design, and I did not write patches that fake them | SweetLoader 03: a "Ready only" filter, on by default, hides modules that cannot run on this build |

### 2.2 "Modules have a 2-second turn-on delay" (NOT PROVEN, best lead fixed)

The native toggle is already optimistic: the switch flips the moment you tap it. So the delay is in what happens after. The best lead: `findMod()` and `pushCatalogue()` each call `loadMods()`, which builds every inbuilt and external module from scratch (strings, configs, saved state), on the game's main thread. One toggle triggered two or three full loads.

Patch Caramel 08 reuses the list for 1.5 seconds and drops it the moment an event changes something. It also logs any event over 80 ms by name, so if this was not the whole cause, the next log says where the time goes. I can't promise the delay is gone.

### 2.3 "The open button sometimes doesn't work, and X doesn't work at all" (VERIFIED for X)

Two bugs on the same path:

1. The native `onClose` queued a Close event and never cleared its own open flag. Only the back path did. **Fix:** SweetLoader 01 closes the menu itself.
2. Java then discarded the event. `applyEvent` returns early on an empty key, and the close event has none, so the `close` case further down was unreachable. This also meant my own earlier close handling never ran. **Fix:** Caramel 08 handles `close` before the key check.

The open button's intermittent failure I could not reproduce from code. Caramel 01 ignores a touch delivered twice (which would open then immediately close the menu), and logs each toggle with its state. If it still fails, the log will show whether the tap reached the controller at all.

### 2.4 "Constant crashing and lag with a controller connected" (NOT PROVEN, one cause fixed)

I did not find a confirmed crash cause. I found a real source of lag: the key handler tries the three-argument native form on every key press and, if the engine only exports the older form, catches an `UnsatisfiedLinkError` each time. A controller sends a steady stream of keys.

Caramel 07 learns the engine's form once. It also wraps the controller key and stick paths in a circuit breaker: a fault is logged and the event takes the platform's default route, and five faults in ten seconds switch the controller extras off for the session, so a bad path can no longer close the game. To find the actual crash, capture `adb logcat -b crash` while connecting the pad.

### 2.5 "Text barely shows with transparency and a background image" (VERIFIED, two places)

- **Launcher:** text colour depended only on the theme, not on the picture behind it. Caramel 12 measures the picture, works out what the glass over it really looks like (the picture dimmed by the brightness and blur settings, under the panel at the chosen transparency), and picks light or dark text from the contrast crossover (luminance 0.179). With no picture, nothing changes.
- **Mod menu:** SweetLoader 02 adds a text contrast mode (Auto, Light, Dark) and puts a dark layer under any panel more see-through than 78%, so a bright scene can't wash the text out.

### 2.6 "CurseForge: can't open an item, and the page doesn't scroll back to the top" (VERIFIED)

- The row had no click handler. **Fix:** Caramel 02 opens a detail page: picture, author, downloads, file, summary, the long description fetched on demand (a failed fetch leaves the rest usable), Download, and View on CurseForge.
- The list had no state to reset. **Fix:** the same patch scrolls to the top when the page or the first result changes.

### 2.7 "Cosmetics skin is a random default instead of syncing" (VERIFIED mechanism, LIKELY effect)

The launcher kept one global capture, so another instance or a guest session overwrote it. Caramel 05 makes it per instance: a skin the game captures is stored for that instance only, **only while a Microsoft account is signed in**, and a plain default skin is never stored. The Cosmetics preview follows the selected instance and re-checks every two seconds, and the game is asked for its skin every four seconds while it runs. It also fixes a smaller bug: captured slim-arm skins were always drawn with wide arms.

This relies on the game's skin capture working on your build. If it does not, the tab falls back to your account skin as before. I never saw this run.

### 2.8 "Rusty mode doesn't optimise while playing" (VERIFIED, with a limit)

Rusty mode planned once, at launch, and its own comment says it never touches a running frame. Caramel 06 adds the live half: a Rust governor, with a Java fallback pinned to the same rules by a test, reads the frame rate and the device's heat once a second and answers a shed level from 0 to 3. A level lowers how often the launcher's overlays and background work run, with a long sustain before a drop and a longer one before a recovery, so one hitch cannot flip it.

**The limit:** the engine exposes no live setter for render distance or other settings (your own `OptifineRenderDistance` says so). So this makes sure the launcher is not the cause of a dip and reacts to throttling within seconds. It does not raise the game's own frame rate. I would not promise players an FPS gain from it.

### 2.9 "Settings has no pages" (VERIFIED)

Caramel 11 splits the launcher's settings into seven pages (General, Appearance, Performance, Client, Storage, Updates, About). A search shows every section across all pages. It is a mechanical wrap of the existing sections, not a rewrite, so the rows themselves are unchanged. The indentation is not reformatted.

### 2.10 "No HUD editor in the mod menu" (VERIFIED)

The native editor's flag, `hudEditing`, is only ever set to false. Nothing sets it, so it was unreachable. The HUD modules are the launcher's own overlays, and they already have an edit mode (outlines, grid snapping, drag to move, position saved on release), with no way in from the menu. SweetLoader 02 adds an "Edit HUD layout" button, and Caramel 09 turns that into the overlays' edit mode with a small bar and a Done button that returns to the menu. There is no reset-positions action: no per-overlay default exists to reset to.

### 2.11 "Customisable colours and glassmorphism" (done natively)

SweetLoader 02: accent presets and a colour maker (hue, saturation, brightness, hex preview), a separate panel colour, a Glassmorphism toggle with an intensity slider, and a text contrast mode. It applies live and saves after the finger lifts. Caramel 09 stores the choice and re-applies it each launch, validating the string before it goes into native code. The compatibility (view) menu does not follow these colours yet.

### 2.12 "An extracted instance errors on update because it can't extract again" (VERIFIED)

`calculateNativeExtractionVersion()` combined the extractor version with the app's `VERSION_CODE`, deliberately, so that **every launcher update invalidated every instance's libraries**. Re-extraction needs the original package and free space again, which is where "can't extract" came from. Caramel 04 compares only the extractor generation. Markers already on disk, which carry the old app-version bits, still match, so the update that ships this fix re-extracts nothing. Bump `EXTRACTOR_VERSION` when the extraction logic genuinely changes. The hash record and manifest still catch a damaged cache.

### 2.13 "Import UI trapped behind the dropdown" (VERIFIED)

The launch menu is a Compose `Popup`, a window of its own, and a window always paints above the main tree where the import progress modal lives. Leaving it open hid the progress UI. Caramel 03 closes it when an import starts, and again if progress starts for any other reason.

### 2.14 "Blank space: show the last world, its screenshot, name and hours" (done, with a limit)

SweetLoader 03 draws the card and uploads the picture as a GL texture, saving and restoring the engine's GL state around the upload. Caramel 10 finds the newest `level.dat` across the instance's data folders, reads `levelname.txt` and `world_icon.jpeg`, centre-crops the picture to 16:9, and sends it. It runs off the main thread and refreshes at most every 20 seconds. **The hours shown are the instance's total playtime**, because Bedrock does not record time per world, and the card says "in this instance".

## 3. Status

| Area | State |
| --- | --- |
| Patches apply in order onto clean BETA16 trees | Yes, no rejects |
| SweetLoader C++ | Syntax-checked against stub headers. Host tests run: `MenuFrameGateTest` 6 checks, `MenuAppearanceTest` 19, `MenuFilterTest` all passed. `check_sources_listed.py` passes |
| Java, Kotlin, Rust | **Not compiled.** No compiler was available |
| New JVM and Rust tests | Written, **not run** |
| Strings | Every new string exists in all ten locales, and the files are valid XML |
| On a device | **Not run** |

## 4. What I did not fix

- The cause of the 2-second delay and of the controller crash (sections 2.2 and 2.4).
- The logcat overlay that shows an empty list in your recording (B10 in the first audit).
- The native menu's custom sliders do not respond to the pad's left and right.
- Faking server-decided modules. I will not.

## 5. A note on the other agent's report

You also sent a report and seven patch files from another agent. I checked them against the tree and did not use them: the packages are `com.caramel.client` (your code is `org.chimeramc.client`), the native functions they call exist nowhere in either repo, one patch writes `-1000` to `oom_score_adj` (which a normal app cannot do, and which would make the process immune to the memory killer if it could), and the extraction patch contains a placeholder comment where the unzip should be, so it would mark an empty folder as extracted.
