package org.chimeramc.client.ui.compose.caramel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * The layout-bounds and recomposition overlay, behind Settings → Developer mode.
 *
 * <p>It answers the two questions a UI report always starts with — where does this card actually
 * sit, and what is redrawing — without a debugger attached to a phone that has no USB. The state is
 * in memory only: a support build must not start with the overlay on.
 */
object CaramelDebug {

    var enabled by mutableStateOf(false)

    private val counts = mutableStateMapOf<String, Int>()

    fun bump(tag: String) {
        if (enabled) counts[tag] = (counts[tag] ?: 0) + 1
    }

    fun count(tag: String): Int = counts[tag] ?: 0

    fun reset() {
        counts.clear()
    }

    /** Every tag seen since the last reset, for the chip in the title bar. */
    fun snapshot(): List<Pair<String, Int>> = counts.entries.sortedBy { it.key }.map { it.key to it.value }
}

/** Counts one recomposition of the composable that calls it, when the overlay is on. */
@Composable
fun DebugRecomposition(tag: String) {
    if (CaramelDebug.enabled) CaramelDebug.bump(tag)
}

/** Outlines the element when the overlay is on; a no-op otherwise. */
fun Modifier.caramelDebugBounds(): Modifier = drawWithContent {
    drawContent()
    if (CaramelDebug.enabled) {
        drawRect(Color(0xCCFF4081), style = Stroke(width = 1.dp.toPx()))
    }
}
