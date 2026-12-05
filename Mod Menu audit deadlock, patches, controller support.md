# Mod Menu audit: why it never shows, and the patches

*Inputs: `CaramelClient-main_349bfd` (BETA15), `SweetLoader-main_3e1f74` (unchanged from the previous SweetLoader zip), and your 37-second recording from 4 Dec. I had no device. Tags: VERIFIED means I read the code and the mechanism is certain. LIKELY means the code explains it but I haven't seen it run.*

## 1. Short answer

The menu can never show, on any build, on any device. That is a **logic deadlock in the SweetLoader present hook**, and it is VERIFIED in code. It is not the renderer, not the signature rules and not your device.

The present hook only runs a menu frame when the menu is **already open or already live**. A menu becomes live *inside* that frame, and it opens only after it is live. So neither can happen first, the first frame never runs, and the launcher shows its "Not available" notice forever.

I wrote two patches. One breaks the deadlock. The other makes sure the player never sees an excuse again: if the native menu truly can't start (for example on a Vulkan renderer), a view-based compatibility menu opens instead. Both menus have controller navigation. I also found the likely cause of the white overlay that stays after a controller connects.

## 2. What your recording shows

- Sign-in works now. The game reaches the title screen signed in as "Exo rules", and the Play and Social screens load. The sign-in patch did its job.
- The "≡" Mod Menu button sits at the top right of the game.
- The logcat overlay draws above the game (a small dark panel), but its list is empty. That is the old logcat bug (B10 in the first audit), still open.
- That the logcat panel draws above the game also tells us ordinary Android views do render over this game surface. The compatibility menu relies on that.

I couldn't catch the exact notice text in the frames. The code has one excuse path, shown in section 3.

## 3. The deadlock, step by step (VERIFIED)

**What the player sees.** Tapping the menu button calls `InGameMenuController.show()`. The menu isn't live, so the request is queued and the player gets the notice titled **"Not available"** with the body **"The menu will open as soon as the game is ready."** (`mod_menu_unavailable` and `mod_menu_pending_body`). The older "not loaded on this build" string is no longer used.

**What is supposed to happen.** The queued request opens the menu the moment it goes live (`MenuOpenGate`). That design is fine.

**What actually happens in the native code.**

1. The launcher calls `PreloaderMenu.install()`, which sets `g_wanted` in `MenuHost.cpp`.
2. The engine's present hook calls `pl::render::OnPresentBoundary()` on every frame.
3. `OnPresentBoundary()` only calls `pl::menu::Frame()` when this is true:

```cpp
// src/pl/render/PresentFrameEffect.cpp (before)
if (pl::menu::IsOpen() || pl::menu::IsMenuLive()) {
  pl::menu::Frame(...);
}
```

4. `IsMenuLive()` is set to true in exactly one place: inside `Frame()`, after `InitImGui()` succeeds.
5. `IsOpen()` becomes true only when Java calls `SetOpen(true)`, and Java only does that once the menu is live.

So at the start `IsOpen()` is false and `IsMenuLive()` is false, `Frame()` is never called, ImGui is never initialised, and the menu never goes live. `g_wanted`, the one flag the launcher actually sets, is not part of the condition. The header `MenuHost.hpp` even describes the intended behaviour ("creates the ImGui context lazily on the first present"), but the call site doesn't do it.

**Fix:**

```cpp
// after
if (pl::menu::ShouldRunMenuFrame(pl::menu::IsMenuWanted(), pl::menu::IsOpen(), pl::menu::IsMenuLive())) {
  pl::menu::Frame(...);
}
```

The rule is a pure `constexpr` function in a new `MenuGate.hpp`, with a host test (`MenuFrameGateTest.cpp`) that pins the deadlock case: a wanted menu that is neither open nor live must run its first frame. I ran that test here: 6 checks pass.

## 4. What can still stop it after the deadlock is fixed

Fixing the gate lets the first frame run. A device can still fail further down the chain. Before, every one of these looked identical (the same notice). The patches now name the real reason, in the launch log and in the compatibility menu's banner.

| What fails | Reason reported | What the player gets |
| --- | --- | --- |
| The SweetLoader library isn't loaded | "the sweetloader library is not loaded" | Compatibility menu |
| No present hook (libEGL not found, or the game uses Vulkan) | "no present hook (libEGL not found, or the game is using Vulkan)" | Compatibility menu immediately |
| Hook installed, no frame presented yet | "...no frame has been presented yet" | Waits up to 2.5 s, then the compatibility menu |
| Hook runs but the menu frame never runs | "...the menu frame was never called" | Waits up to 2.5 s, then the compatibility menu |
| GL viewport is 0x0 at present time | "the GL viewport is 0x0 at present time" | Compatibility menu after the grace period |
| ImGui's GLES3 backend refuses to start | "the GLES3 backend refused to initialise" | Compatibility menu. Retries stop after 5 failures instead of rebuilding ImGui every frame |
| All good | (empty) | Native menu, with a log line "Mod Menu: live on the first present frame (WxH)" |

The Vulkan case is real. Levi's game-side stubs answer Vulkan capability queries, which suggests newer builds can pick Vulkan on capable devices. On such a device the native menu can never draw, so the compatibility menu is the only way for those players to get a menu at all.

## 5. The patches

Both were generated against the exact zips you sent, and both apply with `patch -p1` without rejects (checked with `--dry-run`).

### 5.1 `sweetloader-menu-deadlock.patch` (apply in the SweetLoader repo)

- `src/pl/render/PresentFrameEffect.cpp`: the gate fix above.
- `src/pl/menu/MenuGate.hpp` (new): the pure gate rule.
- `src/pl/menu/MenuHost.hpp/.cpp`: `IsMenuWanted()`, a `MenuStatus` snapshot (`GetStatus()`), failure reasons, an init retry cap, the first-live log line, and **controller input** (below).
- `src/pl/menu/MenuJni.cpp`: `nativeMenuStatus()`, `nativePushPadButton()`, `nativePushPadStick()`.
- `src/pl/menu/MenuWidgets.cpp`: a focus ring on every control.
- `src/pl/menu/MenuRender.cpp`: L1 and R1 switch tabs.
- `tests/cosmetics/MenuFrameGateTest.cpp` plus a line in `run_tests.sh`.

I syntax-checked the changed C++ (`MenuHost.cpp`, `MenuWidgets.cpp`, `MenuRender.cpp`, `PresentFrameEffect.cpp` and the new JNI functions) against stub Android and logger headers, and the full-library build was not run. Treat the first real build as the compile check.

### 5.2 `caramel-menu-fallback-controller.patch` (apply in the CaramelClient repo)

- `PreloaderMenu.java`: `status()` and the pad calls.
- `MenuStatus.java` (new): parses the native status and decides whether waiting can still help.
- `InGameMenuController.java`: `show()` now chooses between waiting and the compatibility menu, with a 2.5 s grace period checked every frame. Controller key and stick routing.
- `JavaModMenuPanel.java` (new): the compatibility menu, built from ordinary Android views. It renders the same catalogue and sends the same events as the native menu, so toggles, config toggles and sliders all work.
- `MenuPadMap.java` (new): maps pad keys to menu buttons.
- `InbuiltOverlayManager.java`, `MinecraftActivity.kt`: route controller keys, sticks and touches to whichever menu is open.
- `FocusHighlightGuard.java` (new), `ControllerToastView.java`, `BaseOverlayButton.java`: the white overlay fixes (section 7).
- One new string (`mod_menu_fallback_banner`) with translations in all ten locales, so the translation coverage test stays green. The search box reuses `mod_menu_search_hint`.
- Unit tests: `MenuStatusTest` and `MenuPadMapTest`.

I could not compile the Java or Kotlin here (no `javac`), so I reviewed it by hand against the existing signatures. Expect to fix a small import or type error on the first build.

### 5.3 Apply and build

```bash
# SweetLoader repo (or the sweetloader submodule inside CaramelClient)
cd SweetLoader && patch -p1 < sweetloader-menu-deadlock.patch

# CaramelClient repo
cd CaramelClient && patch -p1 < caramel-menu-fallback-controller.patch
```

The two patches are independent in the sense that the Caramel one works without the native fix (it falls back to the compatibility menu), but you want both: the native menu is the better experience and the status reasons come from the native patch.

## 6. Controller support for the menu

Both menus are driven by the same button map. While either menu is open, **every pad button is swallowed**, so a button the menu doesn't use can't also jump or attack in the world behind it.

| Controller | Native menu | Compatibility menu |
| --- | --- | --- |
| D-pad or left stick | Moves the focus (ImGui navigation, with its own repeat) | Moves the highlight, with a 380 ms first repeat then 110 ms |
| A | Presses the focused control | Presses the highlighted control (toggles a switch) |
| B, Start, Select, Back | Closes the menu | Closes the menu |
| L1, R1 | Previous and next tab (Replay is skipped, since it is only a notice) | Page up and down the list |
| D-pad left and right on a slider | Not adjustable by pad yet (see below) | Nudges the slider by 5% and applies it |
| Unused buttons (X, Y, triggers, stick clicks) | Swallowed | Swallowed |

- The native menu now enables ImGui gamepad navigation (both `NavEnableGamepad` and `BackendFlags_HasGamepad`, which ImGui requires), and every control draws an amber focus ring while navigation is active.
- The compatibility menu tracks its own focus instead of Android view focus. When the first pad key arrives the window may still be in touch mode, and `requestFocus` then refuses, so the menu would not move at all.
- **Known gap:** the native menu's custom slider is built from an invisible button and responds to touch only. Pad left and right don't adjust it. Fixing it means giving `ui::Slider` a nav-focus branch that applies `GamepadDpadLeft/Right`. I left it out of this patch to keep the risk down. The compatibility menu does adjust sliders.
- Text entry (the search box) still needs a keyboard.

## 7. The white overlay when a controller connects (LIKELY, with one VERIFIED bug on the way)

I couldn't see this in the recording, so this section is code evidence only.

**Most likely cause: Android's default focus highlight.** Connecting a controller moves the window out of touch mode. A focusable view then takes focus, and the framework paints its default focus highlight, a translucent white rectangle, over that view for as long as it holds focus. In your code several overlay layouts are `android:focusable="true"` (`overlay_autosprint_button`, `overlay_gyro_button`, `overlay_snaplook_button`, `overlay_zoom_button`, `overlay_virtual_cursor`), and nothing anywhere handles `defaultFocusHighlight`. A search for it finds no match in the whole source. That fits "appears when I connect a controller" and "never goes away".

**Verify before trusting it:** with the overlay on screen, tap the screen once. Touch mode returns and a focus highlight vanishes. Or run `adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp"`.

**A second, VERIFIED bug on the same path: the connection pill never animates in.** `ControllerToastView` calls `DynamicAnim.springAlphaTo(view, 1f)` and `springTranslationYTo(view, 0f)` but never calls `.start()` on them. Every other call site starts its spring. So the pill is added at alpha 0 and stays invisible. This is probably also why players never saw "controller connected". The pill's own background is `#44FFFFFF`, a translucent white, so if it ever does render it is whitish too.

**Fixes in the patch:**

- `FocusHighlightGuard.install(activity)` turns off the default highlight on every view now and on any view that later takes focus, installed when the game activity starts.
- Overlay buttons are `setFocusable(false)` and `setDefaultFocusHighlightEnabled(false)` in both creation paths. In game they are touch targets, and if one were focusable, a controller would focus it and the A button would press it.
- The pill now uses plain `ViewPropertyAnimator` calls that are started explicitly, and removal has a second independent timer, so the pill can't be left behind if an animation is cancelled.

If the white layer is still there after this, the cause is something other than focus. Send me `adb shell dumpsys activity top | grep -i -E "focus|View Hierarchy"` taken while it is on screen.

## 8. Device test plan

Run after applying both patches and rebuilding:

```bash
adb logcat -c
# launch the game, wait for the title screen, tap the menu button, then:
adb logcat -d | grep -i -E "Mod Menu|Swap frame boundary|native menu is not live|compatibility menu"
```

| Result | Meaning |
| --- | --- |
| `Mod Menu: live on the first present frame (WxH)` and the native menu opens | The deadlock was the cause, and your device is fine |
| `The native menu is not live: no present hook ...` and the compatibility menu opens | The renderer is Vulkan or libEGL isn't found. The compatibility menu is now your menu on this device |
| `... the GLES3 backend refused to initialise` | The hook is fine but the GL context isn't GLES3. Send me that line |
| Neither menu opens | The sweetloader library isn't loaded, or the button isn't reaching `show()`. Send the same logcat |

Controller checks: connect a pad before opening the menu, open it, use the D-pad and A, then press B. Connect a pad *after* the game starts and confirm no white layer remains.

## 9. What I could not verify

- Nothing was run on a device, and the Java and Kotlin are uncompiled.
- Which renderer your device uses. Section 8 answers it in one line.
- That the white layer is the focus highlight (section 7 gives the check).
- The native menu's behaviour after the first frame on a real GL context: ImGui initialisation was not exercised here. The gate fix removes the deadlock. It can't prove ImGui initialises on your driver.
- The logcat overlay's empty list, which I did not fix in this round.
