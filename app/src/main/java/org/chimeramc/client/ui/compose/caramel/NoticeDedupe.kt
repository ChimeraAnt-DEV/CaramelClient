package org.chimeramc.client.ui.compose.caramel

/**
 * The rule that stops one action from stacking the same notice five times.
 *
 * <p>A retry loop, a double tap or two screens reporting the same failure used to queue identical
 * toasts, so the last one outlived the moment it described. Only the same text, within a short
 * window, is dropped: a repeat after the window is a new event and must be seen.
 */
internal object NoticeDedupe {

    /** How long an identical message counts as the same event. */
    const val WINDOW_MS = 2_500L

    fun shouldDrop(lastText: String?, lastAt: Long, text: String, now: Long): Boolean {
        if (lastText != text) return false
        val age = now - lastAt
        return age in 0..WINDOW_MS
    }
}
