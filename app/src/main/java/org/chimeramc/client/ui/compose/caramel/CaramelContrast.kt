package org.chimeramc.client.ui.compose.caramel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Keeps the launcher's text readable over a background image.
 *
 * The text colours used to depend only on the theme, light or dark. With a background image and a
 * transparent UI the text sits on a picture the theme knows nothing about: a bright picture under
 * pale text, or a dark one under dark text, and the words all but disappeared. This measures the
 * picture, works out what the glass over it really looks like, and picks the text colour that
 * contrasts with that.
 *
 * The decision is plain arithmetic on luminance, so it is pure and unit-tested. White and black text
 * contrast equally against a background of relative luminance 0.179; darker than that wants light
 * text, lighter wants dark text.
 */
object CaramelContrast {

    /** Luminance at which white and black text have the same contrast (WCAG relative luminance). */
    internal const val CROSSOVER = 0.179f

    /**
     * What the text colour should be right now: true light, false dark, null to follow the theme.
     * Null whenever there is no background image, so a plain launcher looks exactly as before.
     */
    var lightText: Boolean? by mutableStateOf(null)
        private set

    /** Whether text is light: the override when there is one, otherwise whatever the theme says. */
    internal fun useLightText(themeIsLight: Boolean): Boolean = lightText ?: !themeIsLight

    /** Called when there is no background image, so the theme decides again. */
    fun clear() {
        if (lightText != null) lightText = null
    }

    /** Records the decision for the current picture and settings. */
    fun update(
        imageLuminance: Float,
        brightness: Float,
        veil: Float,
        scrimLuminance: Float,
        glassOpacity: Float,
        panelLuminance: Float,
    ) {
        val decided = lightTextWins(
            effectiveLuminance(imageLuminance, brightness, veil, scrimLuminance, glassOpacity, panelLuminance),
        )
        if (lightText != decided) lightText = decided
    }

    /** WCAG relative luminance of one 0xAARRGGBB pixel, 0 (black) to 1 (white). */
    internal fun pixelLuminance(argb: Int): Float {
        fun lin(channel: Int): Float {
            val c = channel / 255f
            return if (c <= 0.03928f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * lin((argb shr 16) and 0xFF) +
            0.7152f * lin((argb shr 8) and 0xFF) +
            0.0722f * lin(argb and 0xFF)
    }

    /** The mean luminance of a small sample of a picture. An empty sample reads as mid-dark. */
    internal fun averageLuminance(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 0.18f
        var sum = 0f
        for (p in pixels) sum += pixelLuminance(p)
        return sum / pixels.size
    }

    /**
     * The luminance the text actually sits on.
     *
     * The picture is dimmed by the brightness scrim and then the blur veil, both of which blend
     * toward the scrim colour; the glass panel then covers it at [glassOpacity] with its own
     * colour. What is left is a blend of the panel and the dimmed picture.
     */
    internal fun effectiveLuminance(
        imageLuminance: Float,
        brightness: Float,
        veil: Float,
        scrimLuminance: Float,
        glassOpacity: Float,
        panelLuminance: Float,
    ): Float {
        val scrim = (1f - brightness).coerceIn(0f, 0.9f)
        val dimmed = imageLuminance * (1f - scrim) + scrimLuminance * scrim
        val veiled = dimmed * (1f - veil.coerceIn(0f, 1f)) + scrimLuminance * veil.coerceIn(0f, 1f)
        val opacity = glassOpacity.coerceIn(0f, 1f)
        return opacity * panelLuminance + (1f - opacity) * veiled
    }

    /** Light text wins on anything darker than the crossover. */
    internal fun lightTextWins(effectiveLuminance: Float): Boolean = effectiveLuminance <= CROSSOVER
}
