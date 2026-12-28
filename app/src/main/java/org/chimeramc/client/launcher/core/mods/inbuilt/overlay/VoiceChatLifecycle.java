package org.chimeramc.client.core.mods.inbuilt.overlay;

import org.chimeramc.client.core.mods.inbuilt.manager.InbuiltModManager;

/**
 * Voice lifecycle helpers that do not need InbuiltOverlayManager state.
 *
 * <p>Kept out of the (large) overlay manager so the file-size ratchet stays honest.
 */
public final class VoiceChatLifecycle {

    private VoiceChatLifecycle() {
    }

    /**
     * Stops the voice link, swallowing any failure.
     *
     * <p>This runs on the UI thread from the module toggle and from {@code hideAllOverlays}. A
     * throw here — a transport whose teardown races a reconnect, a device already released —
     * would otherwise propagate out of the click handler or out of overlay teardown and take the
     * session down, which is exactly the "turn voice off and the client crashes" report. Stopping
     * is best-effort: the module is left stopped and the UI stays alive either way.
     */
    public static void stop() {
        try {
            org.chimeramc.client.core.voice.VoiceChatModule module =
                    org.chimeramc.client.core.voice.VoiceChatModule.peek();
            if (module != null) module.stop();
        } catch (Throwable t) {
            android.util.Log.w("VoiceChatLifecycle", "Voice chat stop failed", t);
        }
    }

    /**
     * Called from the host Activity when the RECORD_AUDIO result for voice chat arrives.
     *
     * <p>The module already starts listen-only when the mic is unavailable, so a denial is a no-op.
     * A grant must switch a running module into transmit: {@code VoiceChatModule.applyConfig}
     * re-opens capture for exactly that case, without tearing the link down or restarting the game.
     */
    public static void onMicPermissionResult(android.content.Context context, boolean granted) {
        if (!granted) return;
        try {
            org.chimeramc.client.core.voice.VoiceChatModule module =
                    org.chimeramc.client.core.voice.VoiceChatModule.peek();
            if (module == null || !module.isRunning()) return;
            module.applyConfig(InbuiltModManager.getInstance(context));
        } catch (Throwable t) {
            android.util.Log.w("VoiceChatLifecycle", "Voice mic permission apply failed", t);
        }
    }
}