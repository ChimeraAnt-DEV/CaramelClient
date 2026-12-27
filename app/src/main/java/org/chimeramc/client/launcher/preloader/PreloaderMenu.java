package org.chimeramc.client.preloader;

import org.chimeramc.client.util.AppLog;

/**
 * The in-game Mod Menu, drawn natively with Dear ImGui on the game's own GL context.
 *
 * <p>This is the client half of the menu the UI pack ships as {@code imgui/src/CaramelMenu.cpp}
 * (Lynxifyy/CaramelClient-UI-pack). The pack's desktop GLFW backend has no Android path, so the
 * menu is rendered from the sweetloader's present hook instead, where the game's GLES context is
 * current. The layout, glass widget kit and tokens are the pack's; the module data is this client's
 * real catalogue.
 *
 * <p><b>Fail-closed.</b> Every entry point is a no-op when the sweetloader is absent or its present
 * hook is not live, and {@link #isMenuLive()} then reports false, so the launcher can badge the menu
 * rather than open a menu that cannot draw.
 */
public final class PreloaderMenu {

    private static final String TAG = "PreloaderMenu";

    /** Controller button codes shared with the native menu (see MenuHost.hpp kPad*). */
    public static final int PAD_UP = 0;
    public static final int PAD_DOWN = 1;
    public static final int PAD_LEFT = 2;
    public static final int PAD_RIGHT = 3;
    public static final int PAD_ACTIVATE = 4;
    public static final int PAD_PREV_TAB = 8;
    public static final int PAD_NEXT_TAB = 9;

    private PreloaderMenu() {
    }

    /**
     * Asks the sweetloader to prepare the menu. Safe to call repeatedly.
     *
     * @return true when the native install call was accepted. False means the sweetloader is not
     *     loaded yet (or the call failed), so the caller must retry rather than treat the menu as
     *     permanently unavailable — the library can arrive after the game activity is created.
     */
    public static boolean install() {
        try {
            nativeInstallMenu();
            return true;
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:install", "The sweetloader is not loaded", e);
            return false;
        } catch (Throwable t) {
            AppLog.warnOnce(TAG, "PreloaderMenu:install", "The menu install failed", t);
            return false;
        }
    }

    /**
     * A JSON snapshot of why the native menu is or is not up: {@code wanted}, {@code hook} (the
     * present hook is installed), {@code imgui}, {@code live}, {@code open}, {@code presents},
     * {@code frames}, the viewport {@code w}/{@code h}, and a plain-English {@code reason}.
     *
     * <p>Never throws. When the library is absent the reason says so, instead of the caller
     * having to guess from a silent {@code false}.
     */
    public static String status() {
        try {
            String json = nativeMenuStatus();
            return json == null ? "" : json;
        } catch (UnsatisfiedLinkError e) {
            return "{\"wanted\":false,\"hook\":false,\"imgui\":false,\"live\":false,"
                    + "\"open\":false,\"presents\":0,\"frames\":0,\"w\":0,\"h\":0,"
                    + "\"reason\":\"the sweetloader library is not loaded\"}";
        }
    }

    /** True once the menu's ImGui context and GLES backend are up in the game process. */
    public static boolean isMenuLive() {
        try {
            return nativeIsMenuLive();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /** Opens or closes the menu. */
    public static void setOpen(boolean open) {
        try {
            nativeSetMenuOpen(open);
        } catch (UnsatisfiedLinkError e) {
            // The menu cannot exist without the library; a failure to open or close it is worth a
            // line in the log, not silence.
            AppLog.warnOnce(TAG, "PreloaderMenu:setOpen", "The sweetloader is not loaded", e);
        }
    }

    public static boolean isOpen() {
        try {
            return nativeIsMenuOpen();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /**
     * Forwards a touch event to the menu.
     *
     * @param action   the {@code MotionEvent} action mask (0 = down, 1 = up, 2 = move, 3 = cancel).
     * @param x        the touch x in the view's coordinate space.
     * @param y        the touch y in the view's coordinate space.
     * @param viewWidth  the view width the coordinate is in, or 0 to skip scaling.
     * @param viewHeight the view height the coordinate is in, or 0 to skip scaling.
     */
    public static void pushTouch(int action, float x, float y, float viewWidth, float viewHeight) {
        try {
            nativePushTouch(action, x, y, viewWidth, viewHeight);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:pushTouch", "The sweetloader is not loaded", e);
        }
    }

    /**
     * Pushes the player's saved appearance (accent, panel colour, glass, text contrast) to the
     * native menu. Returns whether the native side accepted it.
     */
    public static boolean setAppearance(String encoded) {
        try {
            return nativeSetAppearance(encoded);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:setAppearance", "The sweetloader is not loaded", e);
            return false;
        }
    }

    /**
     * Sets the "last world" card on the Mods tab. {@code rgba} is {@code width} x {@code height}
     * 8-bit RGBA, or null for a world with no picture; {@code present} false clears the card.
     */
    public static boolean setLastWorld(boolean present, String name, String line1, String line2,
                                       int width, int height, byte[] rgba) {
        try {
            return nativeSetLastWorld(present, name, line1, line2, width, height, rgba);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:setLastWorld", "The sweetloader is not loaded", e);
            return false;
        }
    }

    /** Forwards one controller button to the native menu's navigation. */
    public static void pushPadButton(int button, boolean down) {
        try {
            nativePushPadButton(button, down);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:pushPadButton", "The sweetloader is not loaded", e);
        }
    }

    /** Forwards the left stick (each axis in [-1, 1]) to the native menu's navigation. */
    public static void pushPadStick(float x, float y) {
        try {
            nativePushPadStick(x, y);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:pushPadStick", "The sweetloader is not loaded", e);
        }
    }

    /** Reports a back/close request (the back button or a controller's B). */
    public static void pushBack() {
        try {
            nativePushBack();
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "PreloaderMenu:pushBack", "The sweetloader is not loaded", e);
        }
    }

    /**
     * Replaces the module catalogue the Mods tab shows.
     *
     * @param json a {@code {"modules":[...],"empty_reason":"..."}} document, built by
     *             {@code InGameMenuCatalog}.
     * @return true when the catalogue was accepted; false when it was rejected as malformed.
     */
    public static boolean setCatalogue(String json) {
        try {
            return nativeSetCatalogue(json);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /**
     * Replaces the cosmetic catalogue the Cosmetics tab shows.
     *
     * @param json a {@code {"cosmetics":[{"key","name","category","equipped"}]}} document.
     * @return true when the catalogue was accepted; false when it was rejected as malformed.
     */
    public static boolean setCosmetics(String json) {
        try {
            return nativeSetCosmetics(json);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /**
     * Reports whether a controller is connected and the active profile's name. The Controller tab
     * is only shown while {@code connected} is true.
     */
    public static void setControllerState(boolean connected, String profileName) {
        setControllerState(connected, profileName, new String[0], 0);
    }

    /**
     * Reports the connected pad, its active profile, and every profile saved for that pad type.
     *
     * <p>The Controller tab needs the whole list to offer a choice, and the index to show which one
     * is active; without them the tab could only ever report a name.
     */
    public static void setControllerState(boolean connected, String profileName,
                                          String[] profileNames, int activeIndex) {
        try {
            nativeSetControllerState(connected, profileName == null ? "" : profileName,
                    profileNames == null ? new String[0] : profileNames, activeIndex);
        } catch (UnsatisfiedLinkError e) {
            // A missing symbol is a different problem from a missing library: it means this
            // launcher and this sweetloader were built apart, and the tab would stay hidden.
            AppLog.warnOnce(TAG, "menu-controller-state",
                    "The sweetloader has no controller-state entry point", e);
        }
    }

    /**
     * Drains the interactions the menu raised since the last call, as a JSON array of
     * {@code {"kind":...,"key":...,"value":...}} objects.
     */
    public static String drainEvents() {
        try {
            return nativeDrainEvents();
        } catch (UnsatisfiedLinkError e) {
            return "[]";
        }
    }

    /** Registers a font face for a menu role (see {@code InGameMenuCatalog.ROLE_*}). */
    public static boolean registerFont(int role, byte[] data) {
        try {
            return nativeRegisterFont(role, data);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /** Registers a face for the alternate ("Minecraft") family, same role layout. */
    public static boolean registerFontAlt(int role, byte[] data) {
        try {
            return nativeRegisterFontAlt(role, data);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /**
     * Shares the launcher's HUD widgets with the native HUD Studio. Each entry carries the stored
     * position fractions, size and opacity, so the studio edits real values without re-reading prefs.
     */
    public static boolean setHudWidgets(String json) {
        if (json == null) return false;
        try {
            return nativeSetHudWidgets(json);
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    private static native void nativeInstallMenu();

    private static native boolean nativeIsMenuLive();

    private static native String nativeMenuStatus();

    private static native boolean nativeSetAppearance(String encoded);

    private static native boolean nativeSetLastWorld(boolean present, String name, String line1,
                                                     String line2, int width, int height, byte[] rgba);

    private static native void nativePushPadButton(int button, boolean down);

    private static native void nativePushPadStick(float x, float y);

    private static native void nativeSetMenuOpen(boolean open);

    private static native boolean nativeIsMenuOpen();

    private static native void nativePushTouch(int action, float x, float y, float viewWidth,
                                               float viewHeight);

    private static native void nativePushBack();

    private static native boolean nativeSetCatalogue(String json);

    private static native boolean nativeSetCosmetics(String json);

    private static native void nativeSetControllerState(boolean connected, String profileName,
                                                        String[] profileNames, int activeIndex);

    /**
     * Sends the instance's mod profiles and the active one's index.
     *
     * <p>The Mods tab's Profiles column is these names; before this existed it was a fixed list of
     * three that changed nothing, so every instance showed the same profile.
     */
    public static void setProfiles(String[] names, int activeIndex) {
        try {
            nativeSetProfiles(names == null ? new String[0] : names, activeIndex);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "profiles", "Mod Menu profile bridge is missing", e);
        }
    }

    private static native void nativeSetProfiles(String[] names, int activeIndex);

    /**
     * Sends the launcher's current voice state so the Voice tab reflects it.
     *
     * <p>{@code enabled} is whether proximity voice is running, {@code micEnabled} is the mic
     * (transmit) flag, and the two fractions are the output volume and proximity range normalised to
     * 0..1. Without this the tab would show defaults that do not match the running module.
     */
    public static void setVoiceState(boolean enabled, boolean micEnabled, float volume01,
                                     float range01) {
        try {
            nativeSetVoiceState(enabled, micEnabled, volume01, range01);
        } catch (UnsatisfiedLinkError e) {
            AppLog.warnOnce(TAG, "voice-state", "Mod Menu voice bridge is missing", e);
        }
    }

    private static native void nativeSetVoiceState(boolean enabled, boolean micEnabled,
                                                   float volume01, float range01);

    private static native String nativeDrainEvents();

    private static native boolean nativeRegisterFont(int role, byte[] data);

    private static native boolean nativeRegisterFontAlt(int role, byte[] data);

    private static native boolean nativeSetHudWidgets(String json);
}
