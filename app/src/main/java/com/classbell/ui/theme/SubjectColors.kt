package com.classbell.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/**
 * Every subject gets its own accent, derived from its course string so the same
 * subject is the same colour on every screen, in every timetable, forever — no
 * storage needed and no two-subjects-same-colour drift when classes are edited.
 */
@Immutable
data class SubjectPalette(
    /** Saturated accent: rails, dots, chip borders. */
    val accent: Color,
    /** Tinted card background. */
    val container: Color,
    /** Text/icon colour that is legible on [container]. */
    val onContainer: Color
)

object SubjectColors {

    /**
     * Hues chosen to stay visually distinct from each other and to read well in
     * both schemes. 12 stops around the wheel, skipping the muddy yellow-greens.
     */
    private val HUES = floatArrayOf(
        4f, 24f, 42f, 90f, 140f, 168f, 190f, 210f, 232f, 262f, 292f, 328f
    )

    /**
     * Stable hash of the course string. Uses only the leading course code when
     * one is present ("23CS2046 Theory of Computation" -> "23CS2046"), so a typo
     * fix in the title does not change the colour.
     */
    private fun hueIndexOf(course: String): Int {
        val key = course.trim().substringBefore(' ').ifBlank { course.trim() }.lowercase()
        // FNV-1a: small, stable across processes, unlike String.hashCode() ordering quirks.
        var hash = -2128831035
        for (ch in key) {
            hash = hash xor ch.code
            hash *= 16777619
        }
        return abs(hash % HUES.size)
    }

    fun paletteFor(course: String, dark: Boolean): SubjectPalette {
        val hue = HUES[hueIndexOf(course)]
        return if (dark) {
            SubjectPalette(
                accent = hsl(hue, 0.62f, 0.68f),
                container = hsl(hue, 0.30f, 0.20f),
                onContainer = hsl(hue, 0.55f, 0.88f)
            )
        } else {
            SubjectPalette(
                accent = hsl(hue, 0.58f, 0.44f),
                container = hsl(hue, 0.62f, 0.94f),
                onContainer = hsl(hue, 0.70f, 0.24f)
            )
        }
    }

    /**
     * Colour for a whole timetable (used on the list cards), derived from its
     * seed rather than a course string.
     */
    fun timetableAccent(seed: Int, dark: Boolean): Color {
        val hue = HUES[abs(seed % HUES.size)]
        return if (dark) hsl(hue, 0.60f, 0.70f) else hsl(hue, 0.56f, 0.46f)
    }

    /** HSL -> sRGB. Compose has no HSL constructor that takes plain floats pre-1.4 semantics. */
    private fun hsl(hueDegrees: Float, saturation: Float, lightness: Float): Color {
        val c = (1f - abs(2f * lightness - 1f)) * saturation
        val hPrime = (hueDegrees % 360f) / 60f
        val x = c * (1f - abs(hPrime % 2f - 1f))
        val (r1, g1, b1) = when {
            hPrime < 1f -> Triple(c, x, 0f)
            hPrime < 2f -> Triple(x, c, 0f)
            hPrime < 3f -> Triple(0f, c, x)
            hPrime < 4f -> Triple(0f, x, c)
            hPrime < 5f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = lightness - c / 2f
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f)
        )
    }
}

/** Convenience: resolves the palette against the current light/dark scheme. */
@Composable
@ReadOnlyComposable
fun subjectPalette(course: String): SubjectPalette =
    SubjectColors.paletteFor(course, LocalIsDarkTheme.current)

@Composable
@ReadOnlyComposable
fun timetableAccent(seed: Int): Color =
    SubjectColors.timetableAccent(seed, LocalIsDarkTheme.current)
