package org.chimeramc.client.ui.compose.caramel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPagesTest {

    @Test
    fun aSectionShowsOnlyOnItsOwnPage() {
        assertTrue(sectionVisible(SettingsPage.Storage, SettingsPage.Storage, searching = false))
        assertFalse(sectionVisible(SettingsPage.Storage, SettingsPage.General, searching = false))
    }

    @Test
    fun aSearchReachesEveryPage() {
        // A person searching for a setting does not know which page it lives on.
        SettingsPage.entries.forEach { section ->
            assertTrue(sectionVisible(section, SettingsPage.General, searching = true))
        }
    }

    @Test
    fun everyPageHasADistinctTitleResource() {
        val titles = SettingsPage.entries.map { it.title }
        assertEquals("page titles must not collide", titles.size, titles.toSet().size)
    }

    @Test
    fun thereAreSevenPagesAndGeneralIsFirst() {
        assertEquals(7, SettingsPage.entries.size)
        assertEquals(SettingsPage.General, SettingsPage.entries.first())
    }
}
