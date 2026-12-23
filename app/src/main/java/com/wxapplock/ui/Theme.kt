package com.wxapplock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

// Crisp Light iOS 26 Liquid Glass Palette
val ZenPageBg = Color(0xFFF1F5F9)
val ZenSurface = Color(0xFFFFFFFF)
val ZenSurfaceSubtle = Color(0xFFF4F7FA)
val ZenBorder = Color(0xFFE2E8F0)
val ZenEmerald = Color(0xFF10A36C)
val ZenEmeraldSoft = Color(0xFFE6F7F0)
val ZenBlue = Color(0xFF007AFF)
val ZenAmber = Color(0xFFD97706)
val ZenAmberSoft = Color(0xFFFFF7E6)
val ZenCoral = Color(0xFFE53935)
val ZenCoralSoft = Color(0xFFFFEBEE)
val ZenInk = Color(0xFF111827)
val ZenSecondary = Color(0xFF4B5563)
val ZenMuted = Color(0xFF8390A2)

val LocalBgBackdrop = staticCompositionLocalOf<Backdrop?> { null }

private val CrispLightColorScheme = lightColorScheme(
    primary = ZenEmerald,
    onPrimary = Color.White,
    primaryContainer = ZenEmeraldSoft,
    onPrimaryContainer = ZenEmerald,
    secondary = ZenBlue,
    onSecondary = Color.White,
    background = ZenPageBg,
    onBackground = ZenInk,
    surface = ZenSurface,
    onSurface = ZenInk,
    surfaceVariant = ZenSurfaceSubtle,
    onSurfaceVariant = ZenSecondary,
    outline = ZenBorder,
    error = ZenCoral,
    onError = Color.White
)

@Composable
fun WxAppLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CrispLightColorScheme,
        content = content
    )
}

/**
 * Clean light background with luminous optical color light orbs captured into bgBackdrop so every
 * LiquidGlassPanel, LiquidGlassButton, LiquidGlassChip, and LiquidToggle visibly refracts
 * living light through Kyant0's AGSL 3D lens shader.
 */
@Composable
fun LiquidGlassStage(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(bgBackdrop: Backdrop) -> Unit
) {
    val bgBackdrop = rememberLayerBackdrop {
        drawRect(ZenPageBg)
        drawContent()
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(bgBackdrop)
                .background(ZenPageBg)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Luminous airy iOS 26 light orbs positioned behind panels & buttons for visible refraction
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x5A10A36C), Color.Transparent),
                        center = Offset(w * 0.14f, h * 0.12f),
                        radius = w * 0.65f
                    ),
                    radius = w * 0.65f,
                    center = Offset(w * 0.14f, h * 0.12f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x4E007AFF), Color.Transparent),
                        center = Offset(w * 0.90f, h * 0.28f),
                        radius = w * 0.62f
                    ),
                    radius = w * 0.62f,
                    center = Offset(w * 0.90f, h * 0.28f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x4038BDF8), Color.Transparent),
                        center = Offset(w * 0.22f, h * 0.54f),
                        radius = w * 0.56f
                    ),
                    radius = w * 0.56f,
                    center = Offset(w * 0.22f, h * 0.54f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x4A14B8A6), Color.Transparent),
                        center = Offset(w * 0.82f, h * 0.78f),
                        radius = w * 0.62f
                    ),
                    radius = w * 0.62f,
                    center = Offset(w * 0.82f, h * 0.78f)
                )
            }
        }

        CompositionLocalProvider(LocalBgBackdrop provides bgBackdrop) {
            content(bgBackdrop)
        }
    }
}

/**
 * Real AGSL Liquid Glass Panel (for status cards, settings sections, and dialogs).
 */
@Composable
fun LiquidGlassPanel(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBgBackdrop.current,
    tint: Color = Color(0xFFFAFAFA),
    surfaceAlpha: Float = 0.52f,
    cornerRadius: Dp = 24.dp,
    contentPadding: Dp = 18.dp,
    refractionHeight: Dp = 14.dp,
    refractionAmount: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val panelMod = if (backdrop != null) {
        modifier
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(5.dp.toPx())
                    lens(
                        refractionHeight = refractionHeight.toPx(),
                        refractionAmount = refractionAmount.toPx(),
                        depthEffect = true,
                        chromaticAberration = true
                    )
                },
                highlight = { Highlight.Default },
                shadow = { Shadow.Default },
                innerShadow = { InnerShadow(radius = 5.dp, alpha = 0.14f) },
                onDrawSurface = {
                    drawRect(tint.copy(alpha = surfaceAlpha))
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.26f),
                                Color.Transparent
                            )
                        )
                    )
                }
            )
    } else {
        modifier
            .fillMaxWidth()
            .background(tint, shape)
    }

    Box(modifier = panelMod) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * Authentic Kyant0/AndroidLiquidGlass LiquidButton:
 * - Real AGSL lens(12dp, 24dp, depthEffect = true, chromaticAberration = true) + light 2dp blur
 * - Luminous translucent crystal glass (BlendMode.Hue + translucent tint + top glass specular sheen
 *   + InnerShadow depth + Highlight.Default curved rim), NEVER a flat opaque matte rectangle
 * - Finger-following AGSL InteractiveHighlight glow + liquid jelly drag stretch & press magnification
 */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBgBackdrop.current,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
    contentColor: Color = if (tint == Color.Unspecified) ZenInk else Color.White,
    height: Dp = 48.dp,
    content: @Composable RowScope.() -> Unit
) {
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(animationScope = animationScope)
    }
    val shape = RoundedCornerShape(50)
    val hasTint = tint.isSpecified
    val effectiveAlpha = if (enabled) 1f else 0.48f

    val drawMod = if (backdrop != null) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(2.dp.toPx())
                lens(
                    refractionHeight = 12.dp.toPx(),
                    refractionAmount = 24.dp.toPx(),
                    depthEffect = true,
                    chromaticAberration = true
                )
            },
            highlight = { Highlight.Default },
            shadow = {
                Shadow(
                    radius = 10.dp,
                    color = if (hasTint) tint.copy(alpha = 0.22f * effectiveAlpha) else Color.Black.copy(alpha = 0.08f)
                )
            },
            innerShadow = {
                val p = interactiveHighlight.pressProgress
                InnerShadow(
                    radius = lerp(5f, 8f, p).dp,
                    alpha = lerp(if (hasTint) 0.26f else 0.16f, 0.55f, p)
                )
            },
            layerBlock = if (enabled) {
                {
                    val width = size.width.coerceAtLeast(1f)
                    val heightPx = size.height.coerceAtLeast(1f)
                    val progress = interactiveHighlight.pressProgress
                    val baseScale = lerp(1f, 1f + 4.dp.toPx() / heightPx, progress)

                    val maxOffset = size.minDimension.coerceAtLeast(1f)
                    val offset = interactiveHighlight.offset
                    translationX = maxOffset * tanh(0.05f * offset.x / maxOffset)
                    translationY = maxOffset * tanh(0.05f * offset.y / maxOffset)

                    val maxDragScale = 4.dp.toPx() / heightPx
                    val angle = atan2(offset.y, offset.x)
                    scaleX = baseScale +
                        maxDragScale * abs(cos(angle) * offset.x / size.maxDimension.coerceAtLeast(1f)) *
                        (width / heightPx).fastCoerceAtMost(1f)
                    scaleY = baseScale +
                        maxDragScale * abs(sin(angle) * offset.y / size.maxDimension.coerceAtLeast(1f)) *
                        (heightPx / width).fastCoerceAtMost(1f)
                }
            } else {
                null
            },
            onDrawSurface = {
                if (hasTint) {
                    drawRect(tint, blendMode = BlendMode.Hue)
                    drawRect(tint.copy(alpha = 0.54f * effectiveAlpha))
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.36f * effectiveAlpha),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.08f * effectiveAlpha)
                            )
                        )
                    )
                } else {
                    drawRect(Color.White.copy(alpha = 0.28f * effectiveAlpha))
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.48f * effectiveAlpha),
                                Color.Transparent,
                                Color.White.copy(alpha = 0.12f * effectiveAlpha)
                            )
                        )
                    )
                }
            }
        )
    } else {
        Modifier.background(
            color = if (hasTint) tint.copy(alpha = 0.75f * effectiveAlpha) else Color.White.copy(alpha = 0.8f),
            shape = shape
        )
    }

    Row(
        modifier = modifier
            .then(drawMod)
            .clip(shape)
            .clickable(
                enabled = enabled,
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .then(
                if (enabled) {
                    Modifier
                        .then(interactiveHighlight.modifier)
                        .then(interactiveHighlight.gestureModifier)
                } else {
                    Modifier
                }
            )
            .height(height)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor.copy(alpha = if (enabled) 1f else 0.65f)) {
            content()
        }
    }
}

/**
 * Tactile AGSL Liquid Glass Chip (for minute presets & status pills, guaranteed single-line no-wrap).
 */
@Composable
fun LiquidGlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBgBackdrop.current,
    accentColor: Color = ZenEmerald
) {
    val animationScope = rememberCoroutineScope()
    val interactiveHighlight = remember(animationScope) {
        InteractiveHighlight(animationScope = animationScope)
    }
    val shape = RoundedCornerShape(50)

    val drawMod = if (backdrop != null) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(2.dp.toPx())
                lens(
                    refractionHeight = 9.dp.toPx(),
                    refractionAmount = 18.dp.toPx(),
                    depthEffect = true,
                    chromaticAberration = true
                )
            },
            highlight = { Highlight.Default },
            shadow = {
                Shadow(
                    radius = 6.dp,
                    color = if (selected) accentColor.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.07f)
                )
            },
            innerShadow = {
                val p = interactiveHighlight.pressProgress
                InnerShadow(
                    radius = lerp(4f, 6f, p).dp,
                    alpha = lerp(if (selected) 0.24f else 0.14f, 0.45f, p)
                )
            },
            layerBlock = {
                val p = interactiveHighlight.pressProgress
                val s = lerp(1f, 1.07f, p)
                scaleX = s
                scaleY = s
            },
            onDrawSurface = {
                if (selected) {
                    drawRect(accentColor, blendMode = BlendMode.Hue)
                    drawRect(accentColor.copy(alpha = 0.56f))
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.34f),
                                Color.Transparent
                            )
                        )
                    )
                } else {
                    drawRect(Color.White.copy(alpha = 0.28f))
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.44f),
                                Color.Transparent
                            )
                        )
                    )
                }
            }
        )
    } else {
        Modifier.background(if (selected) accentColor else Color.White, shape)
    }

    Box(
        modifier = modifier
            .then(drawMod)
            .clip(shape)
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .then(interactiveHighlight.modifier)
            .then(interactiveHighlight.gestureModifier)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else ZenInk
        )
    }
}

@Composable
fun ZenLogoMark(
    size: Dp = 32.dp,
    accentColor: Color = ZenEmerald,
    secondaryColor: Color = ZenBlue,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val stroke = w * 0.11f

        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFFFFFF), Color(0xFFEDF8F4)),
                start = Offset(0f, 0f),
                end = Offset(w, w)
            ),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, w * 0.5f)
        )
        drawCircle(
            color = Color(0xCCFFFFFF),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, w * 0.5f),
            style = Stroke(width = w * 0.045f)
        )

        val inset = w * 0.22f
        drawArc(
            brush = Brush.linearGradient(
                colors = listOf(accentColor, secondaryColor),
                start = Offset(inset, inset),
                end = Offset(w - inset, w - inset)
            ),
            startAngle = -30f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(w - inset * 2, w - inset * 2),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )

        drawCircle(
            color = accentColor,
            radius = w * 0.085f,
            center = Offset(w * 0.5f, w * 0.5f)
        )
    }
}
