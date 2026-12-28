package org.chimeramc.client.launcher.core.mods.inbuilt.overlay;

import org.chimeramc.client.util.AppLog;
import org.chimeramc.client.util.MainThread;

import android.app.Activity;
import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;

import org.chimeramc.client.R;
import org.chimeramc.client.core.cosmetics.CosmeticCatalog;
import org.chimeramc.client.core.cosmetics.CosmeticStore;
import org.chimeramc.client.core.cosmetics.NativeCosmeticsRuntime;
import org.chimeramc.client.core.mods.inbuilt.ExternalModuleProvider;
import org.chimeramc.client.core.mods.inbuilt.InbuiltModuleProvider;
import org.chimeramc.client.core.mods.inbuilt.UnifiedMod;
import org.chimeramc.client.core.mods.inbuilt.manager.InbuiltModManager;
import org.chimeramc.client.core.mods.inbuilt.manager.ModProfileStore;
import org.chimeramc.client.core.mods.inbuilt.model.ModAvailability;
import org.chimeramc.client.core.mods.inbuilt.model.ModIds;
import org.chimeramc.client.core.voice.VoiceChatModule;
import org.chimeramc.client.core.mods.inbuilt.overlay.BaseOverlayButton;
import org.chimeramc.client.core.mods.inbuilt.overlay.InbuiltOverlayManager;
import org.chimeramc.client.core.mods.inbuilt.overlay.ModNotificationManager;
import org.chimeramc.client.launcher.controller.ControllerConnectionMonitor;
import org.chimeramc.client.launcher.controller.ControllerInputProcessor;
import org.chimeramc.client.launcher.controller.ControllerProfile;
import org.chimeramc.client.launcher.controller.ControllerProfileManager;
import org.chimeramc.client.launcher.controller.ControllerType;
import org.chimeramc.client.preloader.PreloaderMenu;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Drives the native in-game Mod Menu from the launcher side.
 *
 * <p>The menu itself is drawn natively (Dear ImGui, on the game's GL context — see {@link
 * PreloaderMenu}); this class is the bridge. It builds the module catalogue the menu shows, forwards
 * the game view's touch events into it, and applies the interactions the menu raises back onto the
 * real modules. That keeps the native side free of Android types and keeps this side testable.
 *
 * <p>The catalogue and the drained events cross as JSON. {@link #buildCatalogueJson} and {@link
 * #applyEvent} are pure with respect to the native library, so the shape of both documents is
 * pinned by unit tests rather than discovered on a device.
 *
 * <p><b>Honesty.</b> A module that cannot run in this build is sent with its reason and the menu
 * badges it; the menu never shows a toggle that would do nothing. The module list is the same one
 * the launcher shows, from the same providers, so a module cannot exist in one and be missing from
 * the other.
 */
public final class InGameMenuController {

    private static final String TAG = "InGameMenuController";

    private static volatile InGameMenuController instance;

    private final Activity activity;
    private final ModNotificationManager notifications;
    private final MenuOpenGate openGate = new MenuOpenGate();
    /** How long a tap waits for the native menu before the compatibility menu opens instead. */
    private static final long NATIVE_GRACE_MS = 2500L;
    private JavaModMenuPanel javaPanel;
    private HudEditorBar hudBar;
    /** The last-world card is refreshed when the menu opens, at most this often. */
    private static final long LAST_WORLD_REFRESH_MS = 20_000L;
    private long lastWorldAtMs;
    /** The controller pill state is re-read at this cadence while the menu is open. */
    private static final long CONTROLLER_STATE_REFRESH_MS = 1000L;
    private long lastControllerStateAtMs;
    /** The last cosmetics document sent, so an unchanged catalogue is not rebuilt every frame. */
    private int lastCosmeticsHash;
    /** The equipped ids that produced that document; the document is rebuilt only when they move. */
    private String lastCosmeticsKey;
    /** The last voice state sent, so an unchanged state is not re-sent every frame. */
    private String lastVoiceStateKey;
    private final java.util.concurrent.atomic.AtomicBoolean lastWorldLoading =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private long pendingSinceMs;
    /** Controller state, so a held stick or hat turns into one press and not a flood. */
    private int heldDirection = MenuPadMap.NONE;
    private long nextRepeatMs;
    private boolean installed;
    /** Throttles the native install retry so a per-frame drain does not retry every frame. */
    private long lastInstallAttemptMs;
    /** The catalogue revision last sent, so an unchanged list is not rebuilt every tick. */
    private int lastCatalogueHash;
    /**
     * The drain loop's cadence. The game's own tick can stall while a pause screen owns the frame,
     * and a toggle applied only on that tick is what the player feels as a delay. A 50 ms main
     * thread drain makes a module switch land in the next frame regardless of the game's loop.
     */
    private static final long DRAIN_INTERVAL_MS = 50L;
    private final Handler drainHandler = MainThread.handler();
    private boolean drainLoopRunning;
    private final Runnable drainTick = new Runnable() {
        @Override
        public void run() {
            if (!drainLoopRunning) return;
            try {
                drainAndApply();
            } catch (Throwable t) {
                AppLog.warnOnce(TAG, "menu-drain", "Draining Mod Menu events failed", t);
            }
            drainHandler.postDelayed(this, DRAIN_INTERVAL_MS);
        }
    };

    private InGameMenuController(Activity activity) {
        this.activity = activity;
        this.notifications = new ModNotificationManager(activity);
    }

    /**
     * The instance this session runs, so a controller profile picked in the menu is bound to it
     * rather than to the app as a whole. Set at launch; empty when the session has no instance.
     */
    private static volatile String sessionInstanceId = "";

    /** Records the instance this session runs. Called from the game activity at launch. */
    public static void setSessionInstanceId(String instanceId) {
        sessionInstanceId = instanceId == null ? "" : instanceId.trim();
    }

    /** The controller for an activity, or null before one is installed. */
    public static InGameMenuController getInstance() {
        return instance;
    }

    /** Installs the controller for a game session. Idempotent per activity. */
    public static InGameMenuController install(Activity activity) {
        if (activity == null) return null;
        InGameMenuController existing = instance;
        if (existing != null && existing.activity == activity) {
            existing.ensureNativeInstalled();
            return existing;
        }
        InGameMenuController controller = new InGameMenuController(activity);
        instance = controller;
        controller.ensureNativeInstalled();
        controller.registerFonts();
        controller.pushCatalogue();
        controller.startDrainLoop();
        return controller;
    }

    /** Drops the controller when the game session ends. */
    public static void release(Activity activity) {
        InGameMenuController current = instance;
        if (current == null) return;
        if (activity != null && current.activity != activity) return;
        current.stopDrainLoop();
        PreloaderMenu.setOpen(false);
        if (current.javaPanel != null) current.javaPanel.hide();
        if (current.hudBar != null) current.hudBar.hide();
        instance = null;
    }

    private void startDrainLoop() {
        if (drainLoopRunning) return;
        drainLoopRunning = true;
        drainHandler.post(drainTick);
    }

    private void stopDrainLoop() {
        drainLoopRunning = false;
        drainHandler.removeCallbacks(drainTick);
    }

    private void ensureNativeInstalled() {
        if (installed) return;
        // The sweetloader can load after this activity is created, so a failed install is retried
        // instead of being remembered as a permanent failure. The retry is paced because the drain
        // runs every frame.
        long now = System.nanoTime() / 1_000_000L;
        if (now - lastInstallAttemptMs < 500L) return;
        lastInstallAttemptMs = now;
        installed = PreloaderMenu.install();
        if (installed) {
            // The menu is drawn by the sweetloader, which keeps nothing between launches: hand it
            // the player's saved colours as soon as it exists.
            final String saved = MenuAppearanceStore.load(activity);
            if (saved != null) PreloaderMenu.setAppearance(saved);
        }
    }

    /** True when the native menu's ImGui context is up in the game process. */
    public boolean isMenuLive() {
        return PreloaderMenu.isMenuLive();
    }

    /** Whether a menu, native or compatibility, is currently open. */
    public boolean isMenuOpen() {
        return PreloaderMenu.isOpen() || isJavaMenuOpen();
    }

    /** Whether the view-based compatibility menu is open. It owns every touch while it is. */
    public boolean isJavaMenuOpen() {
        return (javaPanel != null && javaPanel.isShowing()) || isHudEditorOpen();
    }

    /** Whether the HUD layout editor is active. */
    public boolean isHudEditorOpen() {
        return hudBar != null && hudBar.isShowing();
    }

    /**
     * Reads the instance's last world off the main thread and hands it to the menu.
     *
     * <p>Reads folders and decodes a picture, so it runs on the disk pool, and it is throttled: the
     * card only needs to be fresh when the menu opens.
     */
    private void pushLastWorld() {
        final long now = SystemClock.elapsedRealtime();
        if (now - lastWorldAtMs < LAST_WORLD_REFRESH_MS) return;
        if (!lastWorldLoading.compareAndSet(false, true)) return;
        lastWorldAtMs = now;
        final String profileId = org.chimeramc.client.core.cosmetics.SkinSync.activeProfile();
        org.chimeramc.client.util.AppExecutors.run(org.chimeramc.client.util.AppExecutors.Kind.DISK,
                "menu-last-world", () -> {
                    try {
                        final LastWorldProvider.Info info = LastWorldProvider.find(activity, profileId);
                        if (info == null) {
                            PreloaderMenu.setLastWorld(false, "", "", "", 0, 0, null);
                        } else {
                            PreloaderMenu.setLastWorld(true, info.name, info.line1, info.line2,
                                    info.width, info.height, info.rgba);
                        }
                    } finally {
                        lastWorldLoading.set(false);
                    }
                });
    }

    private boolean hudEditing;

    /** True while the HUD layout editor owns the screen. */
    public boolean isHudEditing() {
        return hudEditing;
    }

    /**
     * Leaves the HUD editor on the system back gesture.
     *
     * <p>The editor used to have only its Done button, so if the bar was hidden behind the game
     * surface there was no way out at all. Back is the second, always-present exit.
     *
     * @return true when the press was consumed
     */
    public boolean onBackPressed() {
        if (!hudEditing) return false;
        finishHudEditor();
        return true;
    }

    /**
     * Closes the menu and puts the HUD overlays into their edit mode.
     *
     * <p>The HUD modules are the launcher's own overlays, which already know how to be dragged,
     * snap to a grid and save their position. This only gives the menu a way in, and the bar a way
     * out.
     */
    private boolean startHudEditor() {
        final InbuiltOverlayManager manager = InbuiltOverlayManager.getInstance();
        if (manager == null) return false;
        hide();
        hudEditing = true;
        manager.setHudEditorMode(true);
        sendHudWidgetSnapshot();
        if (hudBar == null) hudBar = new HudEditorBar(activity, manager);
        hudBar.show(this::finishHudEditor);
        return true;
    }

    /** Leaves the HUD editor and returns to the menu. */
    private void finishHudEditor() {
        hudEditing = false;
        final InbuiltOverlayManager manager = InbuiltOverlayManager.getInstance();
        if (manager != null) manager.setHudEditorMode(false);
        if (hudBar != null) hudBar.hide();
        show();
    }

    /**
     * Applies a HUD Studio edit raised by the menu. The JSON names a widget and the fields it
     * changed; every write goes through the launcher's real per-widget storage, and a live overlay
     * (when one exists) is moved, resized or re-coloured in place so the change is visible without
     * the editor bar.
     */
    private boolean applyHudConfig(String value) {
        final JSONObject json;
        try {
            json = new JSONObject(value);
        } catch (Exception e) {
            return false;
        }
        final String mod = json.optString("mod", "");
        if (mod.isEmpty()) return false;
        final InbuiltModManager manager = InbuiltModManager.getInstance(activity);
        if (manager == null) return false;
        final boolean reset = json.optInt("reset", 0) == 1;
        final float x = (float) json.optDouble("x", 0.5);
        final float y = (float) json.optDouble("y", 0.2);
        if (reset || json.has("x") || json.has("y")) {
            manager.setOverlayPositionFraction(mod, reset ? 0.5f : x, reset ? 0.5f : y);
        }
        if (json.has("size")) {
            manager.setOverlayButtonSize(mod, json.optInt("size", 40));
        }
        if (json.has("opacity")) {
            manager.setOverlayOpacity(mod, json.optInt("opacity", 80));
        }
        final InbuiltOverlayManager overlayManager = InbuiltOverlayManager.getInstance();
        if (overlayManager != null) {
            final BaseOverlayButton overlay = overlayManager.hudEditorOverlayFor(mod);
            if (overlay != null) {
                if (reset) {
                    overlay.centerInParent();
                } else if (json.has("x") || json.has("y")) {
                    final ViewGroup parent = (ViewGroup) overlay.getParent();
                    final int pw = parent != null && parent.getWidth() > 0
                            ? parent.getWidth()
                            : activity.getResources().getDisplayMetrics().widthPixels;
                    final int ph = parent != null && parent.getHeight() > 0
                            ? parent.getHeight()
                            : activity.getResources().getDisplayMetrics().heightPixels;
                    overlay.updatePosition(
                            Math.round(x * pw - overlay.getWidth() / 2f),
                            Math.round(y * ph - overlay.getHeight() / 2f));
                }
                overlay.applyConfigurationChanges();
            }
        }
        return false;
    }

    /**
     * Sends the HUD Studio its widget list, each with the stored position fractions, size and
     * opacity, so the native panel edits real values instead of a guessed layout.
     */
    private void sendHudWidgetSnapshot() {
        try {
            final InbuiltOverlayManager overlayManager = InbuiltOverlayManager.getInstance();
            final InbuiltModManager manager = InbuiltModManager.getInstance(activity);
            if (overlayManager == null || manager == null) return;
            final JSONObject root = new JSONObject();
            final JSONArray widgets = new JSONArray();
            for (String modId : overlayManager.hudEditorModIds()) {
                if (modId == null || modId.isEmpty()) continue;
                final JSONObject entry = new JSONObject();
                entry.put("mod", modId);
                entry.put("x", manager.getOverlayFractionX(modId, 0.5f));
                entry.put("y", manager.getOverlayFractionY(modId, 0.2f));
                entry.put("size", manager.getOverlayButtonSize(modId));
                entry.put("opacity", manager.getOverlayOpacity(modId));
                widgets.put(entry);
            }
            root.put("widgets", widgets);
            PreloaderMenu.setHudWidgets(root.toString());
        } catch (Exception e) {
            AppLog.warn(TAG, "HUD studio snapshot failed", e);
        }
    }


    /**
     * Opens the menu. The native menu when it is up; otherwise, if it cannot arrive soon, the
     * view-based compatibility menu, so a tap never ends in a dead end.
     */
    public void show() {
        ensureNativeInstalled();
        pushLastWorld();
        if (openGate.request(PreloaderMenu.isMenuLive())) {
            pushCatalogue();
            PreloaderMenu.setOpen(true);
            return;
        }
        final MenuStatus status = MenuStatus.parse(PreloaderMenu.status());
        AppLog.info(TAG, "The native menu is not live: " + status.reason);
        if (status.nativeMayStillArrive()) {
            // The present hook is running, so the first menu frame is a few presents away. Hold the
            // request; drainAndApply opens it, or falls back after the grace period.
            pendingSinceMs = SystemClock.elapsedRealtime();
            return;
        }
        // No present hook (a Vulkan renderer, or libEGL not found): waiting cannot help.
        openGate.clear();
        showJavaPanel(status);
    }

    /** Closes the native menu. */
    public void hide() {
        openGate.clear();
        PreloaderMenu.setOpen(false);
        if (javaPanel != null) javaPanel.hide();
        // A notice raised by the last toggle must not outlive the menu: a window whose dismiss
        // callback is lost (a detached token, a stalled choreographer) would otherwise sit on the
        // game screen until the activity dies.
        notifications.hideAll();
    }

    /** Taps closer together than this are one tap (a double-delivered touch must not open then close). */
    private static final long TOGGLE_DEBOUNCE_MS = 250L;
    private long lastToggleMs;

    /** Opens the menu when it is closed, closes it when it is open. */
    public void toggle() {
        final long now = SystemClock.elapsedRealtime();
        if (now - lastToggleMs < TOGGLE_DEBOUNCE_MS) {
            AppLog.info(TAG, "Ignored a menu toggle that arrived " + (now - lastToggleMs) + " ms after the last one");
            return;
        }
        lastToggleMs = now;
        AppLog.info(TAG, "Menu toggle: open=" + isMenuOpen() + " live=" + PreloaderMenu.isMenuLive());
        toggleNow();
    }

    private void toggleNow() {
        if (isMenuOpen()) {
            hide();
        } else {
            show();
        }
    }

    /**
     * Forwards a touch event to the native menu.
     *
     * @return true when the menu is open and therefore consuming the touch, so the game must not
     *     also see it.
     */
    public boolean handleTouch(MotionEvent event) {
        if (event == null || !PreloaderMenu.isOpen()) return false;
        final int action = event.getActionMasked();
        // Only the pointer the menu is following is forwarded: ImGui has one mouse, so a second
        // finger used to be dropped while the first stayed "down" forever, which left the menu
        // holding a press it never released.
        if (action == MotionEvent.ACTION_POINTER_DOWN) return true;
        if (action == MotionEvent.ACTION_POINTER_UP) {
            if (event.getActionIndex() != 0) return true;
            // The tracked finger lifted while another stayed down: release the press here, and let
            // the remaining finger land as a fresh touch on its next move.
            PreloaderMenu.pushTouch(MotionEvent.ACTION_UP, event.getX(), event.getY(), 0f, 0f);
            return true;
        }
        final float x = event.getX();
        final float y = event.getY();
        // The menu draws at the GL viewport size, which is the render target and not always the
        // window: a render scale below 1 makes every raw coordinate land on the wrong control.
        // The decor view is the coordinate space the event is already in, so the native side can
        // scale from it to the viewport.
        final android.view.View decor = activity == null ? null : activity.getWindow().getDecorView();
        final float viewWidth = decor == null ? 0f : decor.getWidth();
        final float viewHeight = decor == null ? 0f : decor.getHeight();
        PreloaderMenu.pushTouch(action, x, y, viewWidth, viewHeight);
        return true;
    }

    /** Forwards a back/close request (the back button or a controller's B). */
    public boolean handleBack() {
        if (isHudEditorOpen()) {
            finishHudEditor();
            return true;
        }
        if (isJavaMenuOpen()) {
            javaPanel.hide();
            return true;
        }
        if (!PreloaderMenu.isOpen()) return false;
        PreloaderMenu.pushBack();
        return true;
    }

    /**
     * Routes one controller key to whichever menu is open.
     *
     * <p>Called at the top of the game's key dispatch, so the menu gets the press before the game
     * can act on it. While a menu is open every pad button is swallowed, so a button the menu does
     * not use cannot also jump or attack in the world behind it.
     *
     * @return true when the key was consumed.
     */
    public boolean handleControllerKey(int keyCode, int action) {
        final boolean nativeOpen = PreloaderMenu.isOpen();
        final boolean javaOpen = isJavaMenuOpen();
        if (!nativeOpen && !javaOpen) return false;
        final int button = MenuPadMap.buttonFor(keyCode);
        if (button == MenuPadMap.NONE) return MenuPadMap.isPadKey(keyCode);
        final boolean down = action == KeyEvent.ACTION_DOWN;
        if (button == MenuPadMap.CLOSE) {
            if (down) handleBack();
            return true;
        }
        if (isHudEditorOpen()) return true; // the editor is touch-driven; the pad only leaves it
        if (javaOpen) {
            if (down) javaPanel.handlePad(button);
            return true;
        }
        PreloaderMenu.pushPadButton(button, down);
        return true;
    }

    /**
     * Routes the left stick and d-pad hat to the open menu.
     *
     * <p>The native menu takes the stick as an analogue value, and ImGui applies its own repeat. The
     * compatibility menu turns it into a direction press with a repeat delay of its own.
     *
     * @return true when the motion was consumed, so the game does not also treat it as look input.
     */
    public boolean handleControllerMotion(MotionEvent event) {
        if (event == null) return false;
        final boolean nativeOpen = PreloaderMenu.isOpen();
        final boolean javaOpen = isJavaMenuOpen();
        if (!nativeOpen && !javaOpen) return false;
        if ((event.getSource() & android.view.InputDevice.SOURCE_JOYSTICK)
                != android.view.InputDevice.SOURCE_JOYSTICK) return false;
        if (event.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        float x = event.getAxisValue(MotionEvent.AXIS_X);
        float y = event.getAxisValue(MotionEvent.AXIS_Y);
        final float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
        final float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (hatX != 0f || hatY != 0f) {
            x = hatX;
            y = hatY;
        }
        if (nativeOpen) {
            PreloaderMenu.pushPadStick(x, y);
            return true;
        }
        // The HUD editor is touch-driven: a stick has nothing to move there, but must not leak through.
        if (javaPanel == null || !javaPanel.isShowing()) return true;
        final int direction = MenuPadMap.directionOf(x, y);
        final long now = SystemClock.elapsedRealtime();
        if (direction == MenuPadMap.NONE) {
            heldDirection = MenuPadMap.NONE;
        } else if (direction != heldDirection) {
            heldDirection = direction;
            nextRepeatMs = now + 380L;                 // first repeat waits, then it is quick
            javaPanel.handlePad(direction);
        } else if (now >= nextRepeatMs) {
            nextRepeatMs = now + 110L;
            javaPanel.handlePad(direction);
        }
        return true;
    }

    private void showJavaPanel(MenuStatus status) {
        if (javaPanel == null) {
            javaPanel = new JavaModMenuPanel(activity, new JavaModMenuPanel.Host() {
                @Override
                public String catalogueJson() {
                    InbuiltModManager manager = InbuiltModManager.getInstance(activity);
                    boolean accepted = manager != null && manager.isServerRiskAccepted();
                    return buildCatalogueJson(loadMods(), favoriteKeys(), emptyReason(),
                            InGameMenuController.this::reasonMessage,
                            InGameMenuController.this::warningMessage, accepted);
                }

                @Override
                public boolean applyEvent(JSONObject event) {
                    return InGameMenuController.this.applyEvent(event);
                }
            });
        }
        AppLog.info(TAG, "Opened the compatibility menu because the native menu is unavailable: "
                + status.reason);
        javaPanel.show(activity.getString(R.string.mod_menu_fallback_banner, status.reason));
    }

    /**
     * Drains the interactions the menu raised and applies them to the real modules.
     *
     * <p>Called from the per-frame tick, on the main thread, so the module changes land on the same
     * thread the launcher's own toggles use.
     */
    public void drainAndApply() {
        ensureNativeInstalled();
        if (openGate.shouldOpenNow(PreloaderMenu.isMenuLive())) {
            pushCatalogue();
            pushCosmetics();
            pushControllerState();
            pushVoiceState();
            PreloaderMenu.setOpen(true);
        } else if (openGate.isPending() && !PreloaderMenu.isMenuLive()
                && SystemClock.elapsedRealtime() - pendingSinceMs >= NATIVE_GRACE_MS) {
            // The hook is running but the menu still did not come up: do not leave the tap hanging.
            openGate.clear();
            showJavaPanel(MenuStatus.parse(PreloaderMenu.status()));
        }
        if (!installed) return;
        // A pad can arrive or leave while the menu is open, and the Controller tab must follow it.
        if (PreloaderMenu.isOpen()) {
            // The menu can also open from its own in-game button or key, not only through
            // openGate. Push the cosmetic catalogue whenever it is up; the hash guard means an
            // unchanged list costs nothing, and a tab that opened without it no longer reads as
            // empty.
            pushCosmetics();
            pushVoiceState();
            final long now = SystemClock.elapsedRealtime();
            if (now - lastControllerStateAtMs >= CONTROLLER_STATE_REFRESH_MS) {
                lastControllerStateAtMs = now;
                pushControllerState();
            }
        }
        final String json = PreloaderMenu.drainEvents();
        if (json == null || json.isEmpty() || "[]".equals(json)) return;
        boolean changed = false;
        try {
            final JSONArray events = new JSONArray(json);
            for (int i = 0; i < events.length(); i++) {
                changed |= applyEvent(events.getJSONObject(i));
            }
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "drain", "Ignored a malformed menu event batch", e);
            return;
        }
        if (changed) pushCatalogue();
    }

    /**
     * Applies one menu event. Returns true when the module list changed and must be re-sent.
     *
     * <p>Package-private and free of Android view code so the mapping from a menu event to a module
     * change is unit-tested.
     */
    boolean applyEvent(JSONObject event) {
        final long startedNs = System.nanoTime();
        final boolean changed = applyEventUntimed(event);
        // A change makes the cached module list stale: the next catalogue must read the new state.
        if (changed) invalidateMods();
        final long tookMs = (System.nanoTime() - startedNs) / 1_000_000L;
        if (tookMs >= SLOW_EVENT_MS) {
            // A slow toggle is what the player feels as a delay, so say which one and how long.
            AppLog.info(TAG, "Menu event '" + event.optString("kind", "?") + "' for '"
                    + event.optString("key", "") + "' took " + tookMs + " ms");
        }
        return changed;
    }

    private boolean applyEventUntimed(JSONObject event) {
        final String kind = event.optString("kind", "");
        final String key = event.optString("key", "");
        final String value = event.optString("value", "");
        if ("appearance".equals(kind)) {
            // Saved so the colours survive a restart. The menu already shows them, so nothing else
            // has to change.
            MenuAppearanceStore.save(activity, value);
            return false;
        }
        if ("edit_hud".equals(kind)) {
            return startHudEditor();
        }
        if ("close".equals(kind)) {
            // The menu's X button. It carries no module key, so it has to be handled before the
            // empty-key check below, which used to discard it: the close case further down was
            // unreachable. The native side has already closed its own state; this drops a queued
            // open request and the compatibility menu so the next tap on the open button starts
            // from a clean slate.
            openGate.clear();
            PreloaderMenu.setOpen(false);
            if (javaPanel != null) javaPanel.hide();
            return false;
        }
        if ("toggle_cosmetic".equals(kind)) return applyCosmetic(key);
        if ("controller_profile".equals(kind)) return applyControllerProfile(value);
        if ("voice_enabled".equals(kind)) return applyVoiceEnabled("true".equals(value));
        if ("voice_config".equals(kind)) return applyVoiceConfig(value);
        if ("hud_config".equals(kind)) return applyHudConfig(value);
        if (key.isEmpty()) return false;
        final UnifiedMod mod = findMod(key);
        if (mod == null) return false;
        switch (kind) {
            case "accept_risk": {
                InbuiltModManager manager = InbuiltModManager.getInstance(activity);
                if (manager == null) return false;
                manager.setServerRiskAccepted(true);
                return true;
            }
            case "toggle_module":
                if (!ModAvailability.isInteractive(mod.getId())) return false;
                mod.applyEnabled("true".equals(value));
                InbuiltModManager manager = InbuiltModManager.getInstance(activity);
                if (manager != null && mod.isEnabled() && manager.isNotificationsEnabled()) {
                    notifications.show(mod.getName(), mod.getStableKey());
                }
                return true;
            case "set_config":
                return applyConfig(mod, value);
            case "set_profile":
                return applyModProfile(value);
            case "save_profile":
                return saveModProfile();
            case "toggle_favorite":
                return toggleFavorite(mod);
            case "close":
                // The menu's X button raises this. The native side closes its own state, but the
                // launcher must also drop a queued open request and the compatibility menu, or the
                // next tap on the open button would see a stale "pending" and do nothing.
                openGate.clear();
                PreloaderMenu.setOpen(false);
                if (javaPanel != null) javaPanel.hide();
                return false;
            default:
                return false;
        }
    }

    /**
     * Enables exactly the modules a saved profile holds, and makes it the instance's active profile.
     *
     * <p>Modules the profile does not list are turned off, which is what makes the profiles distinct
     * rather than additive: a PvP profile must not silently keep the building modules a Survival
     * profile had enabled.
     */
    private boolean applyModProfile(String name) {
        if (name == null || name.isEmpty()) return false;
        final ModProfileStore store = new ModProfileStore(activity, sessionInstanceId);
        final java.util.Set<String> wanted = store.enabledKeys(name);
        for (UnifiedMod mod : loadMods()) {
            if (!ModAvailability.isInteractive(mod.getId())) continue;
            final boolean shouldBeOn = wanted.contains(mod.getStableKey());
            if (mod.isEnabled() != shouldBeOn) mod.applyEnabled(shouldBeOn);
        }
        store.setActive(name);
        invalidateMods();
        return true;
    }

    /** Saves the currently enabled set as a new profile, named without needing a keyboard. */
    private boolean saveModProfile() {
        final ModProfileStore store = new ModProfileStore(activity, sessionInstanceId);
        final List<UnifiedMod> mods = loadMods();
        final List<String> enabled = new ArrayList<>();
        for (UnifiedMod mod : mods) {
            if (mod.isEnabled() && ModAvailability.isInteractive(mod.getId())) {
                enabled.add(mod.getStableKey());
            }
        }
        store.save(store.nextName(), enabled);
        invalidateMods();
        return true;
    }

    /**
     * Turns proximity voice on or off through the same module path the launcher's own toggle uses,
     * so the consent gate and the RECORD_AUDIO request run exactly as they do outside the menu.
     */
    private boolean applyVoiceEnabled(boolean enabled) {
        for (UnifiedMod mod : loadMods()) {
            if (!ModIds.VOICE_CHAT.equals(mod.getId())) continue;
            if (!ModAvailability.isInteractive(mod.getId())) return false;
            mod.applyEnabled(enabled);
            pushVoiceState();
            return true;
        }
        return false;
    }

    /** Applies a voice setting the Voice tab raised: "mic", "volume" (0..1) or "range" (0..1). */
    private boolean applyVoiceConfig(String keyValue) {
        final int sep = keyValue.indexOf('=');
        if (sep <= 0) return false;
        final String key = keyValue.substring(0, sep);
        final String value = keyValue.substring(sep + 1);
        InbuiltModManager manager = InbuiltModManager.getInstance(activity);
        if (manager == null) return false;
        switch (key) {
            case "mic":
                manager.setVoiceMicEnabled("true".equals(value));
                break;
            case "volume":
                try {
                    manager.setVoiceVolumePercent(Math.round(Float.parseFloat(value) * 100f));
                } catch (NumberFormatException e) {
                    return false;
                }
                break;
            case "range": {
                final float v;
                try {
                    v = Float.parseFloat(value);
                } catch (NumberFormatException e) {
                    return false;
                }
                final float min = InbuiltModManager.minVoiceRangeBlocks();
                final float max = InbuiltModManager.maxVoiceRangeBlocks();
                manager.setVoiceRangeBlocks(min + v * (max - min));
                break;
            }
            default:
                return false;
        }
        final VoiceChatModule module = VoiceChatModule.peek();
        if (module != null && module.isRunning()) module.applyConfig(manager);
        pushVoiceState();
        return false;
    }

    private boolean applyConfig(UnifiedMod mod, String keyValue) {
        final int sep = keyValue.indexOf('=');
        if (sep <= 0) return false;
        final String configKey = keyValue.substring(0, sep);
        final String configValue = keyValue.substring(sep + 1);
        mod.updateConfig(configKey, configValue);
        return false;
    }

    private boolean toggleFavorite(UnifiedMod mod) {
        InbuiltModManager manager = InbuiltModManager.getInstance(activity);
        if (manager == null) return false;
        final boolean nowFavorite = !manager.getFavoriteModKeys().contains(mod.getStableKey());
        manager.setModFavorite(mod.getStableKey(), nowFavorite);
        return true;
    }

    private UnifiedMod findMod(String stableKey) {
        for (UnifiedMod mod : loadMods()) {
            if (mod.getStableKey().equals(stableKey)) return mod;
        }
        return null;
    }

    /** Events slower than this are logged, so a laggy toggle names itself. */
    private static final long SLOW_EVENT_MS = 80L;
    /** How long a loaded module list is trusted before it is read again. */
    private static final long MODS_TTL_MS = 1500L;
    private List<UnifiedMod> cachedMods;
    private long cachedModsAtMs;

    /**
     * The module list, reused for a short while.
     *
     * <p>Building it creates every inbuilt and external module (strings, configs, saved state), and
     * the menu used to do that two or three times for a single toggle: once to find the module,
     * once to re-send the catalogue, and again for anything else that asked. On the game's main
     * thread that is the delay between tapping a switch and the module turning on. It is read once
     * and kept for {@link #MODS_TTL_MS}, and dropped as soon as an event changes something.
     */
    private List<UnifiedMod> loadMods() {
        final long now = SystemClock.elapsedRealtime();
        if (cachedMods != null && now - cachedModsAtMs < MODS_TTL_MS) return cachedMods;
        final long startedNs = System.nanoTime();
        List<UnifiedMod> mods = new ArrayList<>(InbuiltModuleProvider.load(activity));
        mods.addAll(ExternalModuleProvider.load(activity));
        cachedMods = mods;
        cachedModsAtMs = now;
        final long tookMs = (System.nanoTime() - startedNs) / 1_000_000L;
        if (tookMs >= SLOW_EVENT_MS) {
            AppLog.info(TAG, "Loading " + mods.size() + " modules took " + tookMs + " ms");
        }
        return mods;
    }

    private void invalidateMods() {
        cachedMods = null;
    }

    /** Rebuilds and sends the catalogue, unless it is unchanged since the last send. */
    public void pushCatalogue() {
        if (!installed) return;
        final List<UnifiedMod> mods = loadMods();
        final Set<String> favorites = favoriteKeys();
        InbuiltModManager manager = InbuiltModManager.getInstance(activity);
        final boolean riskAccepted = manager != null && manager.isServerRiskAccepted();
        final String json = buildCatalogueJson(mods, favorites, emptyReason(), this::reasonMessage,
                this::warningMessage, riskAccepted);
        final int hash = json.hashCode();
        if (hash != lastCatalogueHash) {
            lastCatalogueHash = hash;
            PreloaderMenu.setCatalogue(json);
        }
        pushProfiles();
    }

    /**
     * Sends this instance's mod profiles and marks the active one.
     *
     * <p>The Mods tab's Profiles column lists these; picking one enables exactly its set. It is
     * pushed with the catalogue so the column and the switches cannot disagree.
     */
    private void pushProfiles() {
        final ModProfileStore store = new ModProfileStore(activity, sessionInstanceId);
        final List<String> names = store.names();
        final String[] array = names.toArray(new String[0]);
        PreloaderMenu.setProfiles(array, store.activeIndex());
    }

    /**
     * Rebuilds and sends the cosmetic catalogue, unless it is unchanged since the last send.
     *
     * <p>The Cosmetics tab used to be a placeholder with no data and no action. The launcher owns
     * the real catalogue ({@link CosmeticCatalog}) and the equipped selection
     * ({@link CosmeticStore}), so the menu shows those and equipping goes back through the same
     * store the launcher's own cosmetics screen writes.
     */
    public void pushCosmetics() {
        if (!installed) return;
        final CosmeticStore store = new CosmeticStore(activity);
        final String key = store.getEquippedCapeId() + "\u0000"
                + store.getEquippedAccessoryId() + "\u0000" + store.getEquippedPetId();
        if (key.equals(lastCosmeticsKey)) return;
        lastCosmeticsKey = key;
        String json;
        try {
            json = buildCosmeticsJson(activity);
        } catch (Throwable error) {
            AppLog.warnOnce(TAG, "pushCosmetics", "Could not build the cosmetics catalogue", error);
            return;
        }
        final int hash = json.hashCode();
        if (hash == lastCosmeticsHash) return;
        lastCosmeticsHash = hash;
        PreloaderMenu.setCosmetics(json);
    }

    /** Builds the {@code {"cosmetics":[...]}} document the native Cosmetics tab reads. */
    static String buildCosmeticsJson(android.content.Context context) {
        final CosmeticStore store = new CosmeticStore(context);
        final String cape = store.getEquippedCapeId();
        final String accessory = store.getEquippedAccessoryId();
        final String pet = store.getEquippedPetId();
        final JSONArray rows = new JSONArray();
        try {
            for (CosmeticCatalog.Cape c : CosmeticCatalog.capes()) {
                addCosmetic(rows, "cape", c.id, c.name, c.id.equals(cape));
            }
        } catch (Throwable error) {
            // One broken catalogue source must not hide the other two tabs.
            AppLog.warnOnce(TAG, "capeCatalogue", "Could not read the cape catalogue", error);
        }
        try {
            for (CosmeticCatalog.Accessory a : CosmeticCatalog.accessories()) {
                addCosmetic(rows, "accessory", a.id, a.name, a.id.equals(accessory));
            }
        } catch (Throwable error) {
            AppLog.warnOnce(TAG, "accessoryCatalogue", "Could not read the accessory catalogue", error);
        }
        try {
            for (CosmeticCatalog.Pet p : CosmeticCatalog.pets()) {
                addCosmetic(rows, "pet", p.id, p.name, p.id.equals(pet));
            }
        } catch (Throwable error) {
            AppLog.warnOnce(TAG, "petCatalogue", "Could not read the pet catalogue", error);
        }
        final JSONObject root = new JSONObject();
        try {
            root.put("cosmetics", rows);
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "buildCosmeticsJson", "Could not build the cosmetics document", e);
        }
        return root.toString();
    }

    private static void addCosmetic(JSONArray rows, String category, String id, String name,
                                    boolean equipped) {
        try {
            rows.put(new JSONObject().put("key", category + ":" + id)
                    .put("name", name).put("category", category).put("equipped", equipped));
        } catch (Exception e) {
            // A single malformed row must not empty the whole catalogue, but a row that always
            // fails is a bug worth naming once.
            AppLog.warnOnce(TAG, "cosmetic-row", "A cosmetics row could not be built", e);
        }
    }

    /**
     * Equips or unequips one cosmetic and applies it live.
     *
     * <p>Tapping the equipped item clears the slot (the same toggle rule the launcher's screen
     * uses), so there is a way back to "None" without a second control.
     */
    private boolean applyCosmetic(String stableKey) {
        final int sep = stableKey.indexOf(':');
        if (sep <= 0) return false;
        final String category = stableKey.substring(0, sep);
        final String id = stableKey.substring(sep + 1);
        final CosmeticStore store = new CosmeticStore(activity);
        switch (category) {
            case "cape":
                store.setEquippedCape(id.equals(store.getEquippedCapeId())
                        ? CosmeticCatalog.NONE : id);
                break;
            case "pet":
                store.setEquippedPet(id.equals(store.getEquippedPetId())
                        ? CosmeticCatalog.NONE : id);
                break;
            case "accessory":
                store.setEquippedAccessory(id.equals(store.getEquippedAccessoryId())
                        ? CosmeticCatalog.NONE : id);
                break;
            default:
                return false;
        }
        try {
            NativeCosmeticsRuntime.syncEquipped(activity);
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "applyCosmetic", "Could not apply the cosmetic live", t);
        }
        pushCosmetics();
        return false;
    }

    /** Pushes the launcher's current voice state so the Voice tab reflects the running module. */
    public void pushVoiceState() {
        if (!installed) return;
        InbuiltModManager manager = InbuiltModManager.getInstance(activity);
        if (manager == null) return;
        VoiceChatModule module = VoiceChatModule.peek();
        final boolean enabled = module != null && module.isRunning();
        final boolean mic = manager.isVoiceMicEnabled();
        final float volume01 = Math.max(0f, Math.min(1f, manager.getVoiceVolumePercent() / 100f));
        final float min = InbuiltModManager.minVoiceRangeBlocks();
        final float span = Math.max(0.0001f, InbuiltModManager.maxVoiceRangeBlocks() - min);
        final float range01 = Math.max(0f, Math.min(1f, (manager.getVoiceRangeBlocks() - min) / span));
        final String key = enabled + "|" + mic + "|" + volume01 + "|" + range01;
        if (key.equals(lastVoiceStateKey)) return;
        lastVoiceStateKey = key;
        PreloaderMenu.setVoiceState(enabled, mic, volume01, range01);
    }

    /**
     * Reports the connected pad and its active profile to the menu.
     *
     * <p>The Controller tab is only shown while a gamepad is present, so the menu has to be told
     * both facts; a touch-only player never sees a tab with nothing behind it.
     */
    public void pushControllerState() {
        if (!installed) return;
        boolean connected = false;
        ControllerType type = null;
        try {
            for (int id : InputDevice.getDeviceIds()) {
                final InputDevice device = InputDevice.getDevice(id);
                if (device != null && ControllerConnectionMonitor.isGamepad(device)) {
                    connected = true;
                    type = ControllerType.from(device);
                    break;
                }
            }
        } catch (Throwable t) {
            // A missing InputManager is not fatal: report "no controller" and move on.
            AppLog.warnOnce(TAG, "controller-scan", "Could not list the input devices", t);
        }
        String name = "";
        String[] profileNames = new String[0];
        int activeSlot = 0;
        if (connected && type != null) {
            try {
                ControllerProfileManager manager = new ControllerProfileManager(activity);
                List<ControllerProfile> profiles = manager.getProfiles(type);
                profileNames = new String[profiles.size()];
                for (int i = 0; i < profiles.size(); i++) {
                    profileNames[i] = profiles.get(i).getName();
                }
                activeSlot = Math.max(0, Math.min(manager.getActiveSlot(type), profiles.size() - 1));
                name = profiles.get(activeSlot).getName();
            } catch (Throwable t) {
                // An unreadable profile still leaves the tab present with the default name.
                AppLog.warnOnce(TAG, "controller-profile", "Could not read the active profile", t);
            }
        }
        PreloaderMenu.setControllerState(connected, name == null ? "" : name, profileNames,
                activeSlot);
    }

    /**
     * Applies a profile the player picked in the Controller tab.
     *
     * <p>The pick is saved for the instance that is running, not for the whole app: that is what
     * makes two instances able to use two different pads' setups. Without a known instance id the
     * choice still becomes the active profile, so the tap is never a no-op.
     */
    boolean applyControllerProfile(String profileName) {
        if (profileName == null || profileName.trim().isEmpty()) return false;
        final ControllerType type = connectedControllerType();
        if (type == null) return false;
        final ControllerProfileManager manager = new ControllerProfileManager(activity);
        final List<ControllerProfile> profiles = manager.getProfiles(type);
        for (int slot = 0; slot < profiles.size(); slot++) {
            final ControllerProfile profile = profiles.get(slot);
            if (!profileName.equals(profile.getName())) continue;
            manager.setActiveSlot(type, slot);
            final String instance = sessionInstanceId;
            if (instance != null && !instance.isEmpty()) manager.bindInstance(instance, type, slot);
            ControllerInputProcessor.setActiveProfile(type, profile);
            pushControllerState();
            return false;
        }
        AppLog.warn(TAG, "The menu asked for a controller profile that is not saved: "
                + profileName);
        return false;
    }

    /** The pad type of the first connected gamepad, or null when none is connected. */
    private ControllerType connectedControllerType() {
        try {
            for (int id : InputDevice.getDeviceIds()) {
                final InputDevice device = InputDevice.getDevice(id);
                if (device != null && ControllerConnectionMonitor.isGamepad(device)) {
                    return ControllerType.from(device);
                }
            }
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "controller-scan", "Could not list the input devices", t);
        }
        return null;
    }

    private Set<String> favoriteKeys() {
        InbuiltModManager manager = InbuiltModManager.getInstance(activity);
        return manager == null ? java.util.Collections.emptySet() : manager.getFavoriteModKeys();
    }

    private String emptyReason() {
        return activity.getString(R.string.mod_menu_no_mods);
    }

    /**
     * The wording for a module's unavailable reason.
     *
     * <p>Every reason has its own message: a module waiting for an engine hook, one waiting for a
     * game feed this build cannot read, one a server decides, and one waiting on a backend feature
     * are four different situations with four different answers. A generic "unavailable" tells the
     * player none of them.
     */
    private String reasonMessage(String reasonId) {
        int res = reasonStringRes(reasonId);
        return res == 0 ? "" : activity.getString(res);
    }

    /** The one-time warning shown before a server-decided module may be enabled. */
    private String warningMessage(String modId) {
        return ModAvailability.isServerDecided(modId)
                ? activity.getString(R.string.mod_server_risk_warning) : "";
    }

    /** The string resource that words a reason id, or 0 when the id is unknown. */
    static int reasonStringRes(String reasonId) {
        if (ModAvailability.REASON_SERVER_DECIDED.equals(reasonId)) {
            return R.string.mod_unavailable_reason_server;
        }
        if (ModAvailability.REASON_NO_BACKEND.equals(reasonId)) {
            return R.string.mod_unavailable_reason_backend;
        }
        if (ModAvailability.REASON_NO_HOOK.equals(reasonId)) {
            return R.string.mod_unavailable_reason_hook;
        }
        if (ModAvailability.REASON_NO_GAME_DATA.equals(reasonId)) {
            return R.string.mod_unavailable_reason;
        }
        return 0;
    }

    /**
     * Builds the catalogue document the native menu reads.
     *
     * <p>Static and free of Android types other than the strings it is handed, so the shape is
     * unit-tested against the exact fields the native parser reads. The reason is already worded by
     * {@code messageFor}, so the native menu never shows a raw reason id.
     */
    static String buildCatalogueJson(List<UnifiedMod> mods, Set<String> favorites,
                                     String emptyReason,
                                     java.util.function.Function<String, String> messageFor) {
        return buildCatalogueJson(mods, favorites, emptyReason, messageFor, id -> "", false);
    }

    static String buildCatalogueJson(List<UnifiedMod> mods, Set<String> favorites,
                                     String emptyReason,
                                     java.util.function.Function<String, String> messageFor,
                                     java.util.function.Function<String, String> warningFor,
                                     boolean riskAccepted) {
        try {
            JSONArray array = new JSONArray();
            for (UnifiedMod mod : mods) {
                array.put(moduleJson(mod, favorites, messageFor, warningFor, riskAccepted));
            }
            JSONObject root = new JSONObject();
            root.put("modules", array);
            root.put("empty_reason", emptyReason == null ? "" : emptyReason);
            return root.toString();
        } catch (Exception e) {
            return "{\"modules\":[],\"empty_reason\":\"\"}";
        }
    }

    private static JSONObject moduleJson(UnifiedMod mod, Set<String> favorites,
                                         java.util.function.Function<String, String> messageFor)
            throws Exception {
        return moduleJson(mod, favorites, messageFor, id -> "", false);
    }

    private static JSONObject moduleJson(UnifiedMod mod, Set<String> favorites,
                                         java.util.function.Function<String, String> messageFor,
                                         java.util.function.Function<String, String> warningFor,
                                         boolean riskAccepted) throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("stable_key", mod.getStableKey());
        obj.put("name", mod.getName());
        obj.put("description", mod.getDescription());
        obj.put("group", mod.getGroupName());
        obj.put("enabled", mod.isEnabled());
        obj.put("favorite", favorites != null && favorites.contains(mod.getStableKey()));
        obj.put("has_config", mod.hasConfig());
        String reason = ModAvailability.unavailableReason(mod.getId());
        String message = reason == null ? "" : messageFor.apply(reason);
        obj.put("unavailable", message == null ? "" : message);
        String warning = !riskAccepted && ModAvailability.isServerDecided(mod.getId())
                ? warningFor.apply(mod.getId()) : "";
        obj.put("risk_warning", warning == null ? "" : warning);
        obj.put("risk_accepted", riskAccepted);
        obj.put("configs", configsJson(mod));
        return obj;
    }

    private static JSONArray configsJson(UnifiedMod mod) throws Exception {
        JSONArray configs = new JSONArray();
        for (UnifiedMod.ConfigEntry entry : mod.getConfigEntries()) {
            JSONObject cfg = new JSONObject();
            cfg.put("key", entry.key);
            cfg.put("label", entry.displayName);
            cfg.put("value", entry.currentValue == null ? "" : entry.currentValue);
            switch (entry.type) {
                case TOGGLE:
                    cfg.put("kind", "toggle");
                    cfg.put("float_value", "true".equalsIgnoreCase(entry.currentValue) ? 1.0 : 0.0);
                    break;
                case SLIDER_INT:
                case SLIDER_FLOAT:
                    cfg.put("kind", "slider");
                    cfg.put("float_value", parseFloat(entry.currentValue, 0f));
                    cfg.put("float_min", parseFloat(entry.minValue, 0f));
                    cfg.put("float_max", parseFloat(entry.maxValue, 1f));
                    break;
                default:
                    // A colour, a keybind or a text field has no in-game editor yet; it is shown
                    // read-only with its value rather than dropped from the panel.
                    cfg.put("kind", "readonly");
                    break;
            }
            configs.put(cfg);
        }
        return configs;
    }

    private static float parseFloat(String value, float fallback) {
        if (value == null || value.isEmpty()) return fallback;
        try {
            return Float.parseFloat(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void registerFonts() {
        // The pack's roles. Inter for body text, Poppins for titles; the launcher already ships both.
        registerFont(0, R.font.inter);
        registerFont(1, R.font.inter);
        registerFont(2, R.font.inter);
        registerFont(3, R.font.poppins);
        registerFont(4, R.font.poppins);
        // The alternate ("Minecraft") family: Minecraftia 2.0, a free pixel face, same role layout.
        registerFontAlt(0, R.font.minecraftia);
        registerFontAlt(1, R.font.minecraftia);
        registerFontAlt(2, R.font.minecraftia);
        registerFontAlt(3, R.font.minecraftia);
        registerFontAlt(4, R.font.minecraftia);
    }

    private void registerFont(int role, int fontRes) {
        try {
            byte[] bytes = readResource(fontRes);
            if (bytes != null) PreloaderMenu.registerFont(role, bytes);
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "font", "A menu font could not be read; the default is used", e);
        }
    }

    private void registerFontAlt(int role, int fontRes) {
        try {
            byte[] bytes = readResource(fontRes);
            if (bytes != null) PreloaderMenu.registerFontAlt(role, bytes);
        } catch (Exception e) {
            AppLog.warnOnce(TAG, "font", "The alternate menu font could not be read", e);
        }
    }

    private byte[] readResource(int resId) {
        try (java.io.InputStream in = activity.getResources().openRawResource(resId)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
