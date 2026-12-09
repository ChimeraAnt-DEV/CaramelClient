package org.chimeramc.client.ui.compose.caramel

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * WCAG AA for the palette: body text on every surface, in both modes.
 *
 * <p>The audit is a test rather than a spreadsheet so a colour edited for looks cannot quietly take
 * body text below 4.5:1. The palette is shared byte-for-byte with the UI pack and the in-game ImGui
 * twin, so the pairs that fail today are listed as known debt instead of being retuned here alone;
 * fixing one forces its entry to be deleted, because a debt entry that starts passing fails too.
 */
class PaletteContrastTest {

    private val surfaces = listOf("Navy", "Abyss", "DeepBlue")
    private val bodyTokens = listOf("Text", "Text2")
    private val accentTokens = listOf("Text3", "Blue", "Caramel", "Green", "Red", "Orange", "Yellow")

    /** Pairs that are below 4.5:1 today, with the reason they were left alone. */
    private val knownDebt = setOf(
        // Text3 is the caption grey; it sits at 3.1-4.3:1 in both modes.
        "dark Text3 on Navy", "dark Text3 on Abyss", "dark Text3 on DeepBlue",
        "light Text3 on Navy", "light Text3 on Abyss", "light Text3 on DeepBlue",
        // Blue on the deepest blue card is 4.3:1 in dark mode only.
        "dark Blue on DeepBlue",
        // The light-mode accents are brand colours darkened for text; four are still under 4.5:1.
        "light Caramel on Navy", "light Caramel on Abyss", "light Caramel on DeepBlue",
        "light Green on Navy", "light Green on Abyss", "light Green on DeepBlue",
        "light Orange on Navy", "light Orange on Abyss", "light Orange on DeepBlue",
        "light Yellow on Navy", "light Yellow on Abyss", "light Yellow on DeepBlue",
    )

    @Test
    fun bodyTextMeetsAaOnEverySurface() {
        for (light in listOf(false, true)) {
            val mode = if (light) "light" else "dark"
            for (token in bodyTokens) {
                for (surface in surfaces) {
                    val ratio = ratio(palette(light).getValue(token), palette(light).getValue(surface))
                    assertTrue("$mode $token on $surface is ${"%.2f".format(ratio)}:1",
                        ratio >= 4.5)
                }
            }
        }
    }

    @Test
    fun noNewContrastFailures() {
        val unexpected = mutableListOf<String>()
        for (light in listOf(false, true)) {
            val mode = if (light) "light" else "dark"
            val colours = palette(light)
            for (token in accentTokens) {
                for (surface in surfaces) {
                    val key = "$mode $token on $surface"
                    val ratio = ratio(colours.getValue(token), colours.getValue(surface))
                    if (ratio < 4.5 && key !in knownDebt) {
                        unexpected += "$key is ${"%.2f".format(ratio)}:1"
                    }
                }
            }
        }
        if (unexpected.isNotEmpty()) {
            fail("New contrast failures:\n" + unexpected.joinToString("\n"))
        }
    }

    @Test
    fun knownDebtIsStillDebt() {
        val stale = mutableListOf<String>()
        for (light in listOf(false, true)) {
            val mode = if (light) "light" else "dark"
            val colours = palette(light)
            for (token in accentTokens) {
                for (surface in surfaces) {
                    val key = "$mode $token on $surface"
                    if (key in knownDebt && ratio(colours.getValue(token), colours.getValue(surface)) >= 4.5) {
                        stale += key
                    }
                }
            }
        }
        if (stale.isNotEmpty()) {
            fail("These pairs now pass; delete them from knownDebt:\n" + stale.joinToString("\n"))
        }
    }

    /** The token values, read from the theme so the test cannot drift from the UI. */
    private fun palette(light: Boolean): Map<String, Int> {
        val source = File("src/main/java/org/chimeramc/client/ui/compose/caramel/CaramelTheme.kt")
            .readText()
        // Text tokens may key on `CaramelContrast.useLightText(light)` instead of `light`: that
        // condition is true when the *dark* pair is wanted, so the colour halves swap.
        val token = Regex(
            "val (\\w+): Color get\\(\\) = if \\((light|CaramelContrast\\.useLightText\\(light\\))\\) " +
                "Color\\(0xFF([0-9A-Fa-f]{6})\\) else Color\\(0xFF([0-9A-Fa-f]{6})\\)"
        )
        val out = mutableMapOf<String, Int>()
        for (m in token.findAll(source)) {
            val firstIsLightMode = m.groupValues[2] == "light"
            val index = if (firstIsLightMode == light) 3 else 4
            out[m.groupValues[1]] = m.groupValues[index].toInt(16)
        }
        check(out.isNotEmpty()) { "Could not read the palette from CaramelTheme.kt" }
        return out
    }

    private fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(rgb: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel((rgb shr 16) and 0xFF) +
            0.7152 * channel((rgb shr 8) and 0xFF) +
            0.0722 * channel(rgb and 0xFF)
    }
}
