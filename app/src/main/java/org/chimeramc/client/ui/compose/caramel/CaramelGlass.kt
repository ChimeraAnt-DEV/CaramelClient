package org.chimeramc.client.ui.compose.caramel

import androidx.compose.runtime.SideEffect
import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.chimeramc.client.util.ApiLevels

/**
 * The Caramel glass surface, ported from the pack's `components/Glass.kt`.
 *
 * <p>The pack frosts its glass with Haze, a Compose Multiplatform backdrop-blur library that samples
 * the window behind the card. Android's Compose has no equivalent (a `RenderEffect` can blur a
 * view's own content, not what is behind it), so a card is drawn with the recipe the pack itself
 * falls back to for ImGui: layered translucent fills that read as glass without a blur pass. What
 * Android 12 can do is blur the page while a modal is over it — [caramelBackdropBlur] — which is
 * the moment the frost is actually being imitated.
 *
 * <p>Two layers, and the light is what sells it: a cool blue-tinted fill at low alpha, then a
 * vertical sheen that is brightest at the top and falls to nothing, so the card catches light from
 * above. The hairline is a diagonal gradient rather than a flat colour, bright at the top-left and
 * dim at the bottom-right, which is the cheap trick that stops a rounded rectangle reading as a
 * flat outline.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(caramelPrefs.cardRadiusDp.dp),
    popup: Boolean = false,
    elevation: Dp = 24.dp,
    tint: Color = Color(0xFF9DB4FF).copy(alpha = if (popup) 0.10f else 0.06f),
    // A dialog needs its own readable surface even when "UI Transparency" is at 100%, or the page
    // behind it shows through and the dialog looks broken. Panels that are part of the page leave
    // this at 0 and follow the slider.
    opacityFloor: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    // "Glass blur strength" scales the frost and the sheen together: Android has no backdrop blur,
    // so the only honest knob is how much light the layered fills hold. A low strength reads as a
    // near-flat card, a high one as heavier glass; neither claims a blur the platform cannot do.
    val glass = caramelPrefs.glassStrength
    // High contrast makes the card opaque whatever the transparency slider says: a user who needs
    // contrast cannot be asked to also find the slider and drag it to the other end.
    val contrast = C.highContrast
    val fill = if (contrast) 1f
    else maxOf(glassFill(caramelPrefs.uiTransparency), opacityFloor.coerceIn(0f, 1f))
    // On a light page a white fill has nothing to separate it from the page, so the cool tint is
    // carried a little further there. The card then reads as tinted glass in both palettes.
    val tintWeight = if (C.light) 1.8f else 1f
    // A platform shadow behind a translucent card shows through the fill as a grey rectangle, so
    // separation comes from the hairline and the sheen instead. `elevation` stays in the signature
    // because call sites use it as a depth hint for the border.
    val edge = if (elevation > 12.dp) 0.38f else 0.30f
    Box(
        modifier
            .clip(shape)
            .background(C.Glass.copy(alpha = fill))
            .background(tint.copy(alpha = (tint.alpha * tintWeight).coerceAtMost(0.30f) * glass * fill))
            .background(
                Brush.verticalGradient(
                    listOf(C.sheen(0.075f * glass * fill), C.sheen(0.015f * glass * fill)),
                ),
            )
            .border(
                if (contrast) 2.dp else 1.dp,
                Brush.linearGradient(
                    listOf(C.sheen(if (contrast) 0.9f else edge), C.sheen(0.05f)),
                ),
                shape,
            ),
        content = content,
    )
}

/**
 * The glass card's base opacity for a "UI Transparency" setting in 0..1.
 *
 * <p>100% transparency means the card keeps only a hairline and a faint tint; 0% means a solid
 * card. The setting used to be wired the other way round (100% = opaque), so the slider read
 * backwards and its 0.30 floor meant "fully transparent" was unreachable.
 */
internal fun glassFill(uiTransparency: Float): Float =
    0.06f + 0.94f * (1f - uiTransparency.coerceIn(0f, 1f))

/**
 * The navy wallpaper with soft colour pools, ported from the pack's `Backdrop`.
 *
 * <p>The pools exist so the glass has something to sit on: a flat fill under translucent cards
 * leaves them looking like slightly lighter rectangles. Four radial gradients, drawn once on a
 * Canvas, give the glass a light source to refract.
 */
@Composable
fun CaramelBackdrop(modifier: Modifier = Modifier) {
    val light = C.light
    // A few dp of drift per axis: enough that a tilt is felt, small enough that the pools never
    // read as a moving wallpaper.
    val tilt = rememberTilt()
    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (light) listOf(Color(0xFFF8FAFE), Color(0xFFE9EEF9))
                    else listOf(Color(0xFF070D22), Color(0xFF050918)),
                ),
            )
            // The four radial pools are static; caching their brushes and centres keeps a
            // recomposition from rebuilding them for a frame that did not move.
            .drawWithCache {
                val strength = if (light) 0.30f else 1f
                val pools = listOf(
                    Triple(0.18f, 0.20f, Color(0xFF3660FF).copy(0.55f * strength)),
                    Triple(0.82f, 0.10f, Color(0xFF28AAFF).copy(0.32f * strength)),
                    Triple(0.62f, 0.92f, Color(0xFF563CFF).copy(0.38f * strength)),
                    Triple(0.06f, 0.95f, Color(0xFFF5A742).copy(0.20f * strength)),
                )
                val brushes = pools.map { (x, y, c) ->
                    val centre = Offset(size.width * x, size.height * y)
                    val radius = size.width * 0.42f
                    Brush.radialGradient(listOf(c, Color.Transparent), centre, radius) to centre
                }
                val drift = 10.dp.toPx()
                onDrawBehind {
                    val t = tilt.value
                    brushes.forEach { (brush, centre) ->
                        drawCircle(
                            brush,
                            radius = size.width * 0.42f,
                            center = centre + Offset(-t.x * drift, t.y * drift),
                        )
                    }
                }
            },
    )
}

/**
 * The duration a decorative transition should take.
 *
 * <p>Honours two settings, in order: "Reduce motion" collapses every transition to a single frame
 * so a panel or toast appears rather than animates (the switch used to be stored and never read, so
 * it had no effect in the Compose launcher), and "Animation Speed" then scales whatever remains.
 */
@Composable
fun caramelMotionMs(baseMs: Int): Int {
    if (caramelPrefs.motionScale <= 0f) return 1
    val speed = caramelPrefs.animationSpeed.coerceIn(0.5f, 3f)
    return (baseMs / speed).toInt().coerceAtLeast(1)
}

/**
 * Draws the user's chosen launcher background, when there is one.
 *
 * <p>Android Compose has no backdrop blur, so "blur" is honest here too: the blur slider scales a
 * translucent navy scrim over the image (a soft veil) rather than a real blur pass, and brightness
 * is a colour filter. The image itself is scaled to fill, cropped to the centre. When no image is
 * stored this draws nothing and the navy backdrop shows through.
 */
@Composable
fun CaramelBackgroundImage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pm = remember(context) { org.chimeramc.client.util.PersonalizationManager(context) }
    // Re-read on every store change: the panel can pick, clear or restyle the image while this
    // composition is alive, and without the key it would keep drawing the first image it decoded.
    val generation = CaramelPersonalizationSignal.generation
    val bitmap by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(
        initialValue = null,
        context,
        generation,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (pm.hasBackgroundImage()) pm.loadBackgroundBitmap() else null
            } catch (t: Throwable) {
                null
            }
        }
    }
    if (bitmap == null) {
        // No picture: the theme decides the text colour again.
        SideEffect { CaramelContrast.clear() }
        return
    }
    // ProduceState backs `bitmap`, so it is a delegated property and cannot be smart-cast; bind a
    // local non-null view once past the null check.
    val bmp = requireNotNull(bitmap)
    val brightness = pm.getBackgroundImageBrightness() / 100f
    val veil = (pm.getBackgroundImageBlur() / 25f) * 0.5f
    // Pick the text colour that contrasts with what is really behind it: this picture, dimmed by the
    // brightness and blur settings, under the glass at the chosen transparency.
    val imageLuminance = remember(bitmap) {
        try {
            val sample = android.graphics.Bitmap.createScaledBitmap(bmp, 16, 16, true)
            val pixels = IntArray(16 * 16)
            sample.getPixels(pixels, 0, 16, 0, 0, 16, 16)
            if (sample !== bmp) sample.recycle()
            CaramelContrast.averageLuminance(pixels)
        } catch (t: Throwable) {
            0.18f
        }
    }
    val glassOpacity = glassFill(caramelPrefs.uiTransparency)
    val themeIsLight = C.light
    SideEffect {
        CaramelContrast.update(
            imageLuminance = imageLuminance,
            brightness = brightness,
            veil = veil,
            scrimLuminance = if (themeIsLight) 0.90f else 0.006f,
            glassOpacity = glassOpacity,
            panelLuminance = if (themeIsLight) 0.93f else 0.006f,
        )
    }
    // Dimming is a scrim drawn over the image, not a `ColorFilter.tint`: a tint with alpha 0 is a
    // SrcIn blend whose result is transparent, so the default brightness of 100% erased the image
    // entirely — which is why picking a background looked like nothing happened.
    val scrim = (1f - brightness).coerceIn(0f, 0.9f)
    val scrimColor = if (C.light) Color(0xFFF2F5FB) else Color(0xFF050918)
    Box(modifier.fillMaxSize()) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (scrim > 0f) {
            Box(Modifier.fillMaxSize().background(scrimColor.copy(alpha = scrim)))
        }
        if (veil > 0f) {
            Box(Modifier.fillMaxSize().background(scrimColor.copy(alpha = veil)))
        }
    }
}

/**
 * Where the last tap landed, as a fraction of the window.
 *
 * <p>A modal grows from this point instead of from its own centre, so opening the Friends card and
 * opening the Servers card do not look like the same animation from nowhere. A modal opened by
 * keyboard or D-pad keeps the centre, which is where the eye already is.
 */
object CaramelTapOrigin {
    var x by mutableFloatStateOf(0.5f)
    var y by mutableFloatStateOf(0.5f)
}

/** Dimmed scrim plus a centred glass modal with a scale/fade entrance, from the pack's `Modal`. */
@Composable
fun CaramelModal(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    // A modal closes from its own X, from the system back gesture, and from nothing else. The scrim
    // used to be the dismiss target, so a stray tap anywhere on the screen — the commonest thing to
    // do while reading a dialog — threw it away. The scrim still swallows the tap so it cannot
    // reach the screen behind, it just no longer closes the dialog.
    BackHandler(enabled = visible) { onDismiss() }
    val fade = tween<Float>(durationMillis = caramelMotionMs(160))
    val scale = tween<Float>(durationMillis = caramelMotionMs(160))
    AnimatedVisibility(visible, enter = fadeIn(fade), exit = fadeOut(fade)) {
        Box(
            Modifier
                .fillMaxSize()
                // A near-black slab over a light page reads as a different app; dim with the page's
                // own colour instead.
                .background(if (C.light) Color(0xCCF2F5FB) else Color(0xAA030714))
                .clickable(remember { MutableInteractionSource() }, null) {},
            Alignment.Center,
        ) {
            val origin = androidx.compose.ui.graphics.TransformOrigin(CaramelTapOrigin.x, CaramelTapOrigin.y)
            AnimatedVisibility(
                visible,
                enter = scaleIn(scale, initialScale = 0.86f, transformOrigin = origin) + fadeIn(fade),
                exit = scaleOut(scale, targetScale = 0.96f, transformOrigin = origin) + fadeOut(fade),
            ) {
                // Callers size their card for the big layout (980 x 680 dp and up), which is larger
                // than a phone in landscape. Clamping here rather than at every call site keeps the
                // card on screen: Modifier.size() honours the incoming constraints, so the caller's
                // size is squeezed into the window instead of running off the bottom edge.
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val fit = Modifier.sizeIn(
                        maxWidth = (maxWidth - 24.dp).coerceAtLeast(240.dp),
                        maxHeight = (maxHeight - 24.dp).coerceAtLeast(200.dp),
                    )
                    Box(fit) {
                        Box(modifier.clickable(remember { MutableInteractionSource() }, null) {}) {
                            GlassPanel(
                                Modifier.fillMaxSize(),
                                RoundedCornerShape(26.dp),
                                popup = true,
                                elevation = 40.dp,
                                opacityFloor = 0.92f,
                                content = content,
                            )
                            ModalGrabHandle(onDismiss, Modifier.align(Alignment.TopCenter))
                        }
                    }
                }
            }
        }
    }
}

/**
 * The grab strip at the top of a modal: drag it down past a short threshold to close.
 *
 * <p>It sits over the panel rather than above the content, so a sheet keeps the height it was
 * given and no layout shifts by the handle's thickness.
 */
@Composable
private fun ModalGrabHandle(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    var dragged by remember { mutableFloatStateOf(0f) }
    Box(
        modifier
            .padding(top = 8.dp)
            .size(width = 40.dp, height = 14.dp)
            .pointerInput(onDismiss) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (dragged > 60.dp.toPx()) onDismiss()
                        dragged = 0f
                    },
                    onDragCancel = { dragged = 0f },
                ) { _, delta -> dragged += delta }
            },
        Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(50))
                .background(C.sheen(0.30f)),
        )
    }
}

/**
 * Blurs this element's own content on Android 12+, and does nothing below it.
 *
 * <p>Compose cannot sample what is *behind* a surface, so the blur is applied to the page itself
 * while a modal covers it: the dialog stays sharp and everything under it softens, which is the
 * effect the layered fills have been imitating since the first build. Below API 31 the page stays
 * as it is and the fills carry the illusion alone.
 */
@SuppressLint("NewApi") // the guard is ApiLevels.atLeastS(), which lint cannot see through
fun Modifier.caramelBackdropBlur(radius: Dp): Modifier {
    if (radius <= 0.dp || !ApiLevels.atLeastS()) return this
    return graphicsLayer {
        renderEffect = android.graphics.RenderEffect.createBlurEffect(
            radius.toPx(), radius.toPx(), android.graphics.Shader.TileMode.CLAMP,
        ).asComposeRenderEffect()
    }
}

/** The pack's `Pill`: a rounded chip used by the title bar and the account row. */
@Composable
fun CaramelPill(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .height(26.dp)
            .clip(shape)
            .background(C.sheen(0.07f))
            .border(1.dp, C.sheen(0.16f), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        content = content,
    )
}
