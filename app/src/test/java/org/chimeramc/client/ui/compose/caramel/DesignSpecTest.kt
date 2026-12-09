package org.chimeramc.client.ui.compose.caramel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one-page design spec, checked against the code.
 *
 * <p>A spec that lives only in a document is stale within a month. Each token in the spec's
 * `tokens` block is compared with the constant that implements it, so a value edited in one place
 * and not the other fails the build instead of shipping as a slightly-wrong corner radius.
 */
class DesignSpecTest {

    private val doc = File("../docs/design-spec.md")
    private val theme = File("src/main/java/org/chimeramc/client/ui/compose/caramel/CaramelTheme.kt")
    private val glass = File("src/main/java/org/chimeramc/client/ui/compose/caramel/CaramelGlass.kt")
    private val controls = File("src/main/java/org/chimeramc/client/ui/compose/caramel/CaramelControls.kt")

    private fun tokens(): Map<String, String> {
        val text = doc.readText()
        val block = Regex("```tokens\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.get(1)
            ?: error("docs/design-spec.md has no tokens block")
        return block.lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line ->
                val (key, value) = line.split("=", limit = 2).map { it.trim() }
                key to value
            }
    }

    private fun dpConstant(name: String): Int {
        val m = Regex("val $name = (\\d+)\\.dp").find(theme.readText())
            ?: error("CaramelDimens.$name not found")
        return m.groupValues[1].toInt()
    }

    private fun colour(token: String, light: Boolean): String {
        // A text token may key on `CaramelContrast.useLightText(light)`, which is true for the
        // dark pair, so the captured halves swap relative to `light`.
        val m = Regex(
            "val $token: Color get\\(\\) = if \\((light|CaramelContrast\\.useLightText\\(light\\))\\) " +
                "Color\\(0xFF([0-9A-Fa-f]{6})\\) else Color\\(0xFF([0-9A-Fa-f]{6})\\)"
        ).find(theme.readText()) ?: error("colour $token not found")
        val firstIsLightMode = m.groupValues[1] == "light"
        return m.groupValues[if (firstIsLightMode == light) 2 else 3].uppercase()
    }

    @Test
    fun `every radius in the spec is the radius the code uses`() {
        val t = tokens()
        assertEquals(dpConstant("RadiusCard"), t.getValue("radius.card").toInt())
        assertEquals(dpConstant("RadiusHero"), t.getValue("radius.hero").toInt())
        assertEquals(dpConstant("RadiusPanel"), t.getValue("radius.panel").toInt())
        assertEquals(dpConstant("RadiusControl"), t.getValue("radius.control").toInt())
        assertEquals(dpConstant("RadiusButton"), t.getValue("radius.button").toInt())
    }

    @Test
    fun `every spacing token matches`() {
        val t = tokens()
        assertEquals(dpConstant("PagePad"), t.getValue("space.page").toInt())
        assertEquals(dpConstant("Gap"), t.getValue("space.gap").toInt())
        assertEquals(dpConstant("GapLarge"), t.getValue("space.gapLarge").toInt())
    }

    @Test
    fun `the gutter in the spec is the gutter the layout rule returns`() {
        val t = tokens()
        assertEquals(t.getValue("gutter.compact").toInt(), CaramelLayoutRule.gutter(360).value.toInt())
        assertEquals(t.getValue("gutter.medium").toInt(), CaramelLayoutRule.gutter(600).value.toInt())
        assertEquals(t.getValue("gutter.expanded").toInt(), CaramelLayoutRule.gutter(1280).value.toInt())
    }

    @Test
    fun `the modal and rail durations are still the ones in the code`() {
        val t = tokens()
        assertTrue("modal duration missing from CaramelGlass.kt",
            glass.readText().contains("caramelMotionMs(${t.getValue("motion.modal")})"))
        assertTrue("rail duration missing from CaramelShell.kt",
            File("src/main/java/org/chimeramc/client/ui/compose/caramel/launcher/CaramelShell.kt")
                .readText().contains("tween(${t.getValue("motion.rail")})"))
    }

    @Test
    fun `the stagger step and cap are the ones in the code`() {
        val t = tokens()
        val source = controls.readText()
        val lastIndex = t.getValue("motion.staggerCap").toInt() - 1
        assertTrue("stagger step drifted from the spec",
            source.contains("index.coerceIn(0, $lastIndex) * ${t.getValue("motion.staggerStep")}L"))
    }

    @Test
    fun `the four colours in the spec are the four in the palette`() {
        val t = tokens()
        assertEquals(t.getValue("colour.dark.text"), colour("Text", light = false))
        assertEquals(t.getValue("colour.light.text"), colour("Text", light = true))
        assertEquals(t.getValue("colour.dark.blue"), colour("Blue", light = false))
        assertEquals(t.getValue("colour.light.blue"), colour("Blue", light = true))
    }
}
