package org.chimeramc.client.ui.compose.caramel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeDedupeTest {

    @Test
    fun sameTextInsideTheWindowIsDropped() {
        assertTrue(NoticeDedupe.shouldDrop("Saved", 1_000L, "Saved", 2_000L))
    }

    @Test
    fun sameTextAfterTheWindowIsShownAgain() {
        assertFalse(NoticeDedupe.shouldDrop("Saved", 1_000L, "Saved", 1_000L + NoticeDedupe.WINDOW_MS + 1))
    }

    @Test
    fun differentTextIsAlwaysShown() {
        assertFalse(NoticeDedupe.shouldDrop("Saved", 1_000L, "Deleted", 1_100L))
        assertFalse(NoticeDedupe.shouldDrop(null, 0L, "Saved", 0L))
    }
}
