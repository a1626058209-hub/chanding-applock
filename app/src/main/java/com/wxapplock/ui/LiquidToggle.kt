package com.wxapplock.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Authentic iOS 26 Liquid Glass Toggle adapted from Kyant0/AndroidLiquidGlass LiquidToggle.kt:
 * - Sleek 64dp × 28dp translucent glass track recorded into trackBackdrop
 * - Wide 40dp × 24dp optical glass pill thumb with real AGSL lens refraction + specular rim
 *   even at rest, swelling into a 1.45× crystal-clear chromatic magnifying water droplet when
 *   pressed or dragged across the track!
 * - LazyColumn-friendly gesture handling: vertical scroll passes through undisturbed while
 *   horizontal drag & tap anywhere on the 64dp track toggle smoothly.
 */
@Composable
fun LiquidToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBgBackdrop.current,
    enabled: Boolean = true,
    accentColor: Color = ZenEmerald
) {
    val latestChecked by rememberUpdatedState(checked)
    val latestOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val latestEnabled by rememberUpdatedState(enabled)

    val trackOffColor = Color(0xFF787880).copy(alpha = 0.24f)
    val trackOnColor = accentColor.copy(alpha = 0.88f)
    val capsuleShape = RoundedCornerShape(50)

    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val dragWidthPx = with(density) { 20f.dp.toPx() }
    val touchSlopPx = with(density) { 6f.dp.toPx() }
    val animationScope = rememberCoroutineScope()

    var fraction by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    val dampedDragAnimation = remember(animationScope) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = if (checked) 1f else 0f,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.45f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> }
        )
    }

    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        fraction = target
        dampedDragAnimation.animateToValue(target)
    }

    val trackBackdrop = rememberLayerBackdrop()
    val scaledTrackBackdrop = rememberBackdrop(trackBackdrop) { drawTrack ->
        val progress = dampedDragAnimation.pressProgress
        val sx = lerp(0.84f, 0.72f, progress)
        val sy = lerp(0.55f, 0.72f, progress)
        scale(sx, sy) {
            drawTrack()
        }
    }
    val thumbBackdrop = if (backdrop != null) {
        rememberCombinedBackdrop(backdrop, scaledTrackBackdrop)
    } else {
        scaledTrackBackdrop
    }

    Box(
        modifier = modifier
            .size(64f.dp, 28f.dp)
            .semantics { role = Role.Switch }
            .pointerInput(isLtr, dragWidthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture

                    dampedDragAnimation.press()
                    var didHorizontalDrag = false
                    var cancelledByVerticalScroll = false
                    var totalDx = 0f
                    var totalDy = 0f
                    var localFraction = if (latestChecked) 1f else 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                            break
                        }
                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y

                        if (!didHorizontalDrag) {
                            if (abs(totalDy) > touchSlopPx && abs(totalDy) > abs(totalDx)) {
                                // Let parent LazyColumn / ScrollView handle vertical scrolling
                                cancelledByVerticalScroll = true
                                break
                            }
                            if (abs(totalDx) > touchSlopPx) {
                                didHorizontalDrag = true
                            }
                        }

                        if (didHorizontalDrag && delta.x != 0f) {
                            change.consume()
                            val df = delta.x / dragWidthPx
                            localFraction = if (isLtr) {
                                (localFraction + df).fastCoerceIn(0f, 1f)
                            } else {
                                (localFraction - df).fastCoerceIn(0f, 1f)
                            }
                            fraction = localFraction
                            dampedDragAnimation.updateValue(localFraction)
                        }
                    }

                    if (cancelledByVerticalScroll) {
                        val snapBack = if (latestChecked) 1f else 0f
                        fraction = snapBack
                        dampedDragAnimation.updateValue(snapBack)
                        dampedDragAnimation.release()
                    } else {
                        val targetChecked = if (didHorizontalDrag) {
                            localFraction >= 0.5f
                        } else {
                            !latestChecked
                        }
                        val targetFloat = if (targetChecked) 1f else 0f
                        fraction = targetFloat
                        dampedDragAnimation.updateValue(targetFloat)
                        dampedDragAnimation.release()

                        if (targetChecked != latestChecked) {
                            latestOnCheckedChange(targetChecked)
                            // If parent intercepted toggle (e.g., opened supervisor OTP dialog),
                            // smoothly spring thumb back to authoritative `checked` state.
                            animationScope.launch {
                                delay(160L)
                                val authoritative = if (latestChecked) 1f else 0f
                                if (fraction != authoritative) {
                                    fraction = authoritative
                                    dampedDragAnimation.animateToValue(authoritative)
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Translucent recessed capsule track captured into trackBackdrop
        Box(
            modifier = Modifier
                .size(64f.dp, 28f.dp)
                .layerBackdrop(trackBackdrop)
                .clip(capsuleShape)
                .drawBehind {
                    val v = dampedDragAnimation.value.fastCoerceIn(0f, 1f)
                    val base = lerp(trackOffColor, trackOnColor, v)
                    drawRect(base.copy(alpha = base.alpha * if (enabled) 1f else 0.45f))
                    // Subtle inner top shadow for recessed glass groove
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.08f),
                                Color.Transparent,
                                Color.White.copy(alpha = 0.14f)
                            )
                        )
                    )
                }
                .border(0.75.dp, Color.White.copy(alpha = 0.65f), capsuleShape)
        )

        // Authentic Kyant0 AGSL Liquid Glass refractive thumb droplet (40dp × 24dp)
        Box(
            modifier = Modifier
                .graphicsLayer {
                    val v = dampedDragAnimation.value.fastCoerceIn(0f, 1f)
                    val paddingPx = 2f.dp.toPx()
                    translationX = if (isLtr) {
                        lerp(paddingPx, paddingPx + dragWidthPx, v)
                    } else {
                        lerp(-paddingPx, -(paddingPx + dragWidthPx), v)
                    }
                }
                .drawBackdrop(
                    backdrop = thumbBackdrop,
                    shape = { capsuleShape },
                    effects = {
                        val progress = dampedDragAnimation.pressProgress
                        vibrancy()
                        blur(lerp(2.dp.toPx(), 0.5.dp.toPx(), progress))
                        lens(
                            refractionHeight = lerp(4.5.dp.toPx(), 7.dp.toPx(), progress),
                            refractionAmount = lerp(11.dp.toPx(), 18.dp.toPx(), progress),
                            depthEffect = true,
                            chromaticAberration = true
                        )
                    },
                    highlight = {
                        val progress = dampedDragAnimation.pressProgress
                        Highlight.Default.copy(
                            alpha = lerp(0.85f, 1f, progress)
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 5.dp,
                            color = Color.Black.copy(alpha = 0.11f)
                        )
                    },
                    innerShadow = {
                        val progress = dampedDragAnimation.pressProgress
                        InnerShadow(
                            radius = lerp(4.dp.value, 6.dp.value, progress).dp,
                            alpha = lerp(0.24f, 0.85f, progress)
                        )
                    },
                    layerBlock = {
                        scaleX = dampedDragAnimation.scaleX
                        scaleY = dampedDragAnimation.scaleY
                        val velocity = dampedDragAnimation.velocity / 50f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = dampedDragAnimation.pressProgress
                        // At rest: luminous translucent crystal pill (refracts track & specular rim)
                        // When pressed/dragged: clears to a 100% pure optical water droplet!
                        val restFillAlpha = 0.62f * (1f - progress)
                        if (restFillAlpha > 0.005f) {
                            drawRect(Color.White.copy(alpha = restFillAlpha))
                        }
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = lerp(0.46f, 0.18f, progress)),
                                    Color.Transparent,
                                    Color.White.copy(alpha = lerp(0.16f, 0.06f, progress))
                                )
                            )
                        )
                    }
                )
                .size(40f.dp, 24f.dp)
        )
    }
}
