package org.chimeramc.client.ui.compose.caramel

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rail's page order is a pure rule, so it is pinned here rather than only exercised by hand.
 *
 * <p>What matters is that a saved order can never lose or duplicate a page: the store is a plain
 * string, and a build that adds or renames a page must still land on a full, sane list.
 */
class CaramelTabOrderTest {

    private val builtIn = CaramelTab.values().map { it.name }

    @Test
    fun emptySaveKeepsTheBuiltInOrder() {
        assertEquals(builtIn, CaramelTabOrder.order(builtIn, emptyList()))
    }

    @Test
    fun aSavedOrderIsApplied() {
        val saved = listOf("Servers", "Home", "Mods")
        val order = CaramelTabOrder.order(builtIn, saved)
        assertEquals(listOf("Servers", "Home", "Mods"), order.take(3))
        assertEquals(builtIn.size, order.size)
    }

    @Test
    fun everyPageAppearsExactlyOnce() {
        val order = CaramelTabOrder.order(builtIn, listOf("Settings", "Settings", "Gone", "Mods"))
        assertEquals(builtIn.size, order.size)
        assertEquals(builtIn.toSet(), order.toSet())
        assertEquals(listOf("Settings", "Mods"), order.take(2))
    }

    @Test
    fun moveSwapsWithItsNeighbour() {
        assertEquals(listOf("B", "A", "C"), CaramelTabOrder.move(listOf("A", "B", "C"), "B", true))
        assertEquals(listOf("A", "C", "B"), CaramelTabOrder.move(listOf("A", "B", "C"), "B", false))
    }

    @Test
    fun moveAtAnEdgeIsANoOp() {
        val order = listOf("A", "B", "C")
        assertEquals(order, CaramelTabOrder.move(order, "A", true))
        assertEquals(order, CaramelTabOrder.move(order, "C", false))
        assertEquals(order, CaramelTabOrder.move(order, "missing", true))
    }
}
