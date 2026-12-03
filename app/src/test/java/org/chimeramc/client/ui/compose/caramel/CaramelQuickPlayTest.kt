package org.chimeramc.client.ui.compose.caramel

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Quick Play row is a pure rule: starred servers first, then stored order, capped at eight. */
class CaramelQuickPlayTest {

    private fun server(name: String, favourite: Boolean) = CaramelServerInfo(
        name = name,
        address = "$name.example.net",
        port = 19132,
        online = null,
        ping = null,
        version = "",
        favourite = favourite,
        iconKey = "",
        featured = false,
    )

    @Test
    fun starredServersComeFirstAndKeepTheirOrder() {
        val servers = listOf(server("a", false), server("b", true), server("c", false), server("d", true))
        assertEquals(listOf("b", "d", "a", "c"), CaramelQuickPlay.order(servers).map { it.name })
    }

    @Test
    fun theRowIsCapped() {
        val servers = (1..12).map { server("s$it", false) }
        assertEquals(CaramelQuickPlay.SLOTS, CaramelQuickPlay.order(servers).size)
        assertEquals("s1", CaramelQuickPlay.order(servers).first().name)
    }

    @Test
    fun anEmptyListStaysEmpty() {
        assertEquals(emptyList<CaramelServerInfo>(), CaramelQuickPlay.order(emptyList()))
    }
}
