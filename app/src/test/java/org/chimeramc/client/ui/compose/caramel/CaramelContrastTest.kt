package org.chimeramc.client.ui.compose.caramel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The arithmetic behind "text you can read over a background picture". */
class CaramelContrastTest {

    private fun effective(image: Float, opacity: Float, brightness: Float = 1f) =
        CaramelContrast.effectiveLuminance(
            imageLuminance = image,
            brightness = brightness,
            veil = 0f,
            scrimLuminance = 0.006f,
            glassOpacity = opacity,
            panelLuminance = 0.006f,
        )

    @Test
    fun aBrightPictureUnderVeryTransparentGlassNeedsDarkText() {
        // This is the reported case: lots of transparency over a picture, text barely visible.
        val lum = effective(image = 0.85f, opacity = 0.15f)
        assertFalse("pale text on a bright picture is unreadable", CaramelContrast.lightTextWins(lum))
    }

    @Test
    fun aDarkPictureWantsLightText() {
        assertTrue(CaramelContrast.lightTextWins(effective(image = 0.02f, opacity = 0.15f)))
    }

    @Test
    fun anOpaqueDarkPanelWantsLightTextWhateverThePictureIs() {
        assertTrue(CaramelContrast.lightTextWins(effective(image = 0.95f, opacity = 1f)))
    }

    @Test
    fun dimmingABrightPictureCanFlipTheDecisionBackToLightText() {
        val bright = effective(image = 0.8f, opacity = 0.1f, brightness = 1f)
        val dimmed = effective(image = 0.8f, opacity = 0.1f, brightness = 0.1f)
        assertFalse(CaramelContrast.lightTextWins(bright))
        assertTrue("the brightness slider darkens the picture, so light text works again",
            CaramelContrast.lightTextWins(dimmed))
    }

    @Test
    fun blackAndWhitePixelsHaveTheExtremeLuminances() {
        assertEquals(0f, CaramelContrast.pixelLuminance(0xFF000000.toInt()), 0.0001f)
        assertEquals(1f, CaramelContrast.pixelLuminance(0xFFFFFFFF.toInt()), 0.001f)
    }

    @Test
    fun greenCountsForMoreThanBlueInLuminance() {
        assertTrue(CaramelContrast.pixelLuminance(0xFF00FF00.toInt()) >
            CaramelContrast.pixelLuminance(0xFF0000FF.toInt()))
    }

    @Test
    fun theAverageOfASampleIsItsMeanAndAnEmptySampleIsMidDark() {
        val mean = CaramelContrast.averageLuminance(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()))
        assertEquals(0.5f, mean, 0.01f)
        assertEquals(0.18f, CaramelContrast.averageLuminance(IntArray(0)), 0.0001f)
    }

    @Test
    fun withNoPictureTheThemeDecides() {
        CaramelContrast.clear()
        assertTrue(CaramelContrast.useLightText(themeIsLight = false))
        assertFalse(CaramelContrast.useLightText(themeIsLight = true))
    }
}
