package org.chimeramc.client.ui.compose.caramel

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home, at the window sizes real devices report.
 *
 * <p>A build machine only ever shows one of these. Each row is a device the audit named — a 7, 8
 * and 10 inch tablet, a foldable's inner display, and a phone sharing the screen in split view — and
 * each asserts the arrangement rather than the pixels: one column or two, how many news cards, how
 * tall the hero, and whether the side column has room for its second card.
 */
class HomeLayoutDeviceMatrixTest {

    private data class Window(val name: String, val width: Int, val height: Int)

    private val windows = listOf(
        Window("7-inch tablet, portrait", 600, 960),
        Window("8-inch tablet, portrait", 800, 1280),
        Window("10-inch tablet, landscape", 1280, 800),
        Window("foldable, inner display", 673, 841),
        Window("phone, split-screen half", 411, 460),
    )

    @Test
    fun `every window keeps a usable hero`() {
        for (w in windows) {
            val hero = CaramelLayoutRule.heroHeight(w.width, w.height)
            assertTrue("${w.name}: hero $hero is too short", hero >= 180.dp)
            assertTrue("${w.name}: hero $hero takes the page", hero <= 320.dp)
            assertTrue("${w.name}: hero $hero leaves nothing below it",
                hero < (w.height * 0.65f).dp)
        }
    }

    @Test
    fun `the 7-inch tablet stacks and shows two news cards`() {
        assertEquals(2, CaramelLayoutRule.newsColumns(600))
        assertFalse(CaramelLayoutRule.homeSplitsSideBySide(600))
        assertNull(CaramelLayoutRule.sideColumnWidth(600))
    }

    @Test
    fun `the 8-inch tablet splits and fills its side column`() {
        assertTrue(CaramelLayoutRule.homeSplitsSideBySide(800))
        assertEquals(374.dp, CaramelLayoutRule.sideColumnWidth(800))
        assertEquals(2, CaramelLayoutRule.newsColumns(800))
        assertTrue(CaramelLayoutRule.showsSecondaryTile(1280))
    }

    @Test
    fun `the 10-inch landscape gets three news cards and a full hero`() {
        assertEquals(3, CaramelLayoutRule.newsColumns(1280))
        assertEquals(320.dp, CaramelLayoutRule.heroHeight(1280, 800))
        assertTrue(CaramelLayoutRule.showsSecondaryTile(800))
        assertEquals(1000.dp, CaramelLayoutRule.contentMaxWidth(1280))
    }

    @Test
    fun `the foldable inner display stacks rather than squeezing the side column`() {
        assertFalse(CaramelLayoutRule.homeSplitsSideBySide(673))
        assertEquals(2, CaramelLayoutRule.newsColumns(673))
        assertEquals(CaramelLayoutRule.SizeClass.Medium, CaramelLayoutRule.sizeClass(673))
    }

    @Test
    fun `a split-screen phone keeps the hero short and drops the second card`() {
        assertFalse(CaramelLayoutRule.homeSplitsSideBySide(411))
        assertFalse(CaramelLayoutRule.showsSecondaryTile(460))
        assertEquals(207.dp, CaramelLayoutRule.heroHeight(411, 460))
    }
}
