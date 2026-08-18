package com.classbell.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme

/**
 * The depth system: layered shadows, glass surfaces and a graded background, so
 * cards read as physically stacked rather than as flat Material elevation.
 *
 * Everything here is *flat surfaces arranged in depth* — no 3D scene, no extra
 * render passes beyond one static blur on the background.
 */

/** How high a surface floats. Drives shadow spread, offset and opacity. */
@Immutable
enum class DepthLevel(
    /** Soft, wide ambient shadow — the "room light". */
    val ambient: Dp,
    /** Tighter, offset key shadow — the "lamp". */
    val key: Dp,
    val keyOffsetY: Dp
) {
    /** Flat against the background: list rows, inert chips. */
    FLUSH(0.dp, 0.dp, 0.dp),

    /** Secondary cards that should recede behind the hero. */
    RESTING(10.dp, 3.dp, 2.dp),

    /** Interactive cards. */
    RAISED(18.dp, 6.dp, 4.dp),

    /** The Now/Next hero — the highest thing on any screen. */
    HERO(34.dp, 12.dp, 8.dp),

    /** Sheets and dialogs floating over everything. */
    OVERLAY(48.dp, 16.dp, 10.dp)
}

/**
 * Two stacked shadows instead of Material's single one: a wide low-opacity
 * ambient pass plus a tighter offset key pass. That is what makes the card look
 * lit rather than merely elevated.
 *
 * [accent] tints the key shadow, which is what produces the subject-coloured
 * glow under each card.
 */
@Composable
fun Modifier.depthShadow(
    level: DepthLevel,
    shape: Shape = RoundedCornerShape(24.dp),
    accent: Color? = null
): Modifier {
    if (level == DepthLevel.FLUSH) return this

    val dark = LocalIsDarkTheme.current
    // Dark themes need a denser shadow to register at all against a dark bg.
    val ambientColor = if (dark) Color.Black.copy(alpha = 0.9f) else Color(0xFF2A2A35)
    val keyColor = accent?.copy(alpha = if (dark) 0.55f else 0.38f)
        ?: (if (dark) Color.Black else Color(0xFF3A3A48))

    return this
        .shadow(
            elevation = level.ambient,
            shape = shape,
            clip = false,
            ambientColor = ambientColor,
            spotColor = ambientColor
        )
        .shadow(
            elevation = level.key,
            shape = shape,
            clip = false,
            ambientColor = Color.Transparent,
            spotColor = keyColor
        )
}

/**
 * Glass: a translucent fill, a 1px light rim along the top edge, and a faint
 * inner glow.
 *
 * Note on "background blur": Compose cannot blur *what is behind* an arbitrary
 * composable — there is no backdrop capture without a third-party library. So
 * the blur lives in [DepthBackground], which blurs its own decorative blobs
 * once, statically; the glass surfaces here are translucent enough to let that
 * already-blurred backdrop through. Same look, none of the per-frame cost.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color = MaterialTheme.colorScheme.surface,
    /** 0f = clear, 1f = opaque. Raised automatically when contrast demands it. */
    opacity: Float = 0.72f,
    accent: Color? = null
): Modifier {
    val dark = LocalIsDarkTheme.current
    val rim = if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.65f)

    // Text has to stay readable in direct sunlight, so the fill never goes below
    // a floor — "glass" must not mean "unreadable".
    val safeOpacity = opacity.coerceAtLeast(if (dark) 0.62f else 0.70f)

    return this
        .clip(shape)
        .background(tint.copy(alpha = safeOpacity))
        .then(
            if (accent != null) {
                Modifier.drawBehind {
                    // Faint inner glow bleeding up from the accent.
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to accent.copy(alpha = 0.10f),
                            0.55f to Color.Transparent
                        )
                    )
                }
            } else {
                Modifier
            }
        )
        .border(1.dp, Brush.verticalGradient(0f to rim, 1f to Color.Transparent), shape)
}

/**
 * The depth-graded backdrop every screen sits on: a vertical gradient plus two
 * soft accent blobs, blurred so cards visibly float above them.
 *
 * [parallax] shifts the blobs against the content — pass a scroll offset in
 * pixels and the background drifts at a fraction of the rate.
 */
@Composable
fun DepthBackground(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    parallax: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDarkTheme.current
    val blobColor = (accent ?: scheme.primary).copy(alpha = if (dark) 0.30f else 0.24f)

    Box(modifier.fillMaxSize()) {
        // Base gradient — subtle, so it never fights the cards.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            scheme.surfaceContainerLowest.compositeOver(scheme.background),
                            scheme.background,
                            scheme.surfaceContainerLow.compositeOver(scheme.background)
                        )
                    )
                )
        )

        // Decorative blobs. Blurred exactly once: this layer never animates, so
        // the expensive pass happens on composition, not per frame.
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(72.dp)
                    } else {
                        // Modifier.blur is a no-op below API 31, so the blobs are
                        // drawn softer and fainter instead of hard-edged.
                        Modifier
                    }
                )
                .drawBehind {
                    val soften = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    val alphaScale = if (soften) 0.45f else 1f

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                blobColor.copy(alpha = blobColor.alpha * alphaScale),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.82f, size.height * 0.10f + parallax),
                            radius = size.minDimension * 0.62f
                        ),
                        radius = size.minDimension * 0.62f,
                        center = Offset(size.width * 0.82f, size.height * 0.10f + parallax)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                scheme.tertiary.copy(alpha = 0.16f * alphaScale),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.05f, size.height * 0.42f + parallax * 0.6f),
                            radius = size.minDimension * 0.55f
                        ),
                        radius = size.minDimension * 0.55f,
                        center = Offset(size.width * 0.05f, size.height * 0.42f + parallax * 0.6f)
                    )
                }
        )

        content()
    }
}
