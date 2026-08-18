package com.classbell.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/**
 * Motion vocabulary: press depth, tilt, parallax and staggered entrances.
 *
 * Every effect here checks [LocalReduceMotion] and degrades to "no movement,
 * same layout" — the setting is an accessibility control and a low-end-device
 * escape hatch, so it must never change what is on screen, only how it arrives.
 */

/** When true: no tilt, no parallax, no entrance animation, no decorative blur. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** The house spring: quick but not twitchy. */
private val DepthSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioLowBouncy,
    stiffness = Spring.StiffnessMediumLow
)

/**
 * Press feedback: the card dips slightly and its shadow tightens, as if pushed
 * toward the background. Pair with [depthShadow] for the full effect.
 */
@Composable
fun Modifier.pressDepth(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.975f
): Modifier {
    val reduce = LocalReduceMotion.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduce) pressedScale else 1f,
        animationSpec = DepthSpring,
        label = "pressScale"
    )
    if (reduce) return this
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Touch-driven tilt with real perspective.
 *
 * `cameraDistance` is what stops the rotation looking like a cheap skew: without
 * it the default projection is so far away that an 8-degree turn reads as flat.
 * Capped deliberately low — past ~10 degrees the text starts to smear and this
 * is a card you read at a glance, not a toy.
 */
@Composable
fun Modifier.tiltOnDrag(
    maxDegrees: Float = 9f,
    enabled: Boolean = true
): Modifier {
    val reduce = LocalReduceMotion.current
    if (!enabled || reduce) return this

    var size by remember { mutableStateOf(IntSize.Zero) }
    var pointer by remember { mutableStateOf<Offset?>(null) }

    // Normalised -1..1 from the card centre.
    val nx = pointer?.let { p ->
        if (size.width == 0) 0f else ((p.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
    } ?: 0f
    val ny = pointer?.let { p ->
        if (size.height == 0) 0f else ((p.y / size.height) * 2f - 1f).coerceIn(-1f, 1f)
    } ?: 0f

    val rotY by animateFloatAsState(nx * maxDegrees, DepthSpring, label = "tiltY")
    val rotX by animateFloatAsState(-ny * maxDegrees, DepthSpring, label = "tiltX")

    return this
        .onSizeChanged { size = it }
        .pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { pointer = it },
                onDrag = { change, _ ->
                    pointer = change.position
                    change.consume()
                },
                // Springs back to flat rather than staying skewed.
                onDragEnd = { pointer = null },
                onDragCancel = { pointer = null }
            )
        }
        .graphicsLayer {
            rotationX = rotX
            rotationY = rotY
            cameraDistance = 14f * density
        }
}

/**
 * Layer parallax: pass a scroll offset in pixels and a [factor] below 1 to make
 * this layer lag behind the content that produced the scroll.
 */
@Composable
fun Modifier.parallaxOffset(scrollPx: Float, factor: Float = 0.25f): Modifier {
    val reduce = LocalReduceMotion.current
    if (reduce) return this
    return this.graphicsLayer { translationY = -scrollPx * factor }
}

/**
 * Staggered entrance: fade + rise + a touch of scale, delayed by position so a
 * list assembles itself instead of snapping in all at once.
 *
 * Runs once per composition key — scrolling a lazy list back to an item does not
 * replay it, which would be nauseating.
 */
@Composable
fun Modifier.entranceAnimation(
    index: Int = 0,
    staggerMillis: Int = 45,
    enabled: Boolean = true
): Modifier {
    val reduce = LocalReduceMotion.current
    if (!enabled || reduce) return this

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay((index.coerceAtMost(8) * staggerMillis).toLong())
        visible = true
    }

    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 320),
        label = "entrance"
    )

    return this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * 28f
        val s = 0.96f + 0.04f * progress
        scaleX = s
        scaleY = s
    }
}

/**
 * A float that eases to its target instead of jumping — used by the hero
 * countdown so the digits glide rather than tick.
 */
@Composable
fun smoothFloat(target: Float, label: String = "smooth"): Float {
    val reduce = LocalReduceMotion.current
    if (reduce) return target
    val value by animateFloatAsState(target, DepthSpring, label = label)
    return value
}

/** Remembers a mutable scroll-offset holder for parallax wiring. */
@Composable
fun rememberParallaxState(): androidx.compose.runtime.MutableFloatState =
    remember { mutableFloatStateOf(0f) }
