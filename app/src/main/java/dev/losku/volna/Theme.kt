package dev.losku.volna

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix

// Negative values reserve the original artwork and the monochrome theme.
const val SUNSET = -1
const val GRAPHITE = -2
val themes = linkedMapOf(
    SUNSET to "Закат", 43 to "Янтарь", 156 to "Мята", 185 to "Лагуна",
    215 to "Океан", 266 to "Сирень", 336 to "Роза", GRAPHITE to "Графит"
)

fun themeName(hue: Int) = themes[hue] ?: "Свой оттенок · $hue°"

fun themeColor(hue: Int, saturation: Float, lightness: Float): Color =
    Color.hsl(if (hue < 0) 24f else hue.toFloat(), if (hue == GRAPHITE) 0f else saturation, lightness)

fun themeColors(hue: Int): ColorScheme {
    val original = hue == SUNSET
    val text = if (original) Color(0xFFFFF8EE) else themeColor(hue, .65f, .97f)
    val accent = if (original) Color(0xFFFFB787) else themeColor(hue, .94f, .78f)
    val dark = if (original) Color(0xFF211917) else themeColor(hue, .32f, .105f)
    val button = if (original) text else themeColor(hue, .95f, .84f)
    val panel = if (original) Color(0xFF211B1B) else themeColor(hue, .31f, .12f)
    val variant = if (original) Color(0xFF534543) else themeColor(hue, .20f, .29f)
    val base = if (original) Color(0xFF100D0E) else themeColor(hue, .34f, .055f)
    return darkColorScheme(
        primary = accent, onPrimary = dark, primaryContainer = button, onPrimaryContainer = dark,
        secondary = accent, onSecondary = dark, secondaryContainer = variant, onSecondaryContainer = text,
        background = base, onBackground = text, surface = dark, onSurface = text,
        surfaceContainer = panel, surfaceContainerHigh = variant, surfaceTint = accent,
        surfaceVariant = variant, onSurfaceVariant = text.copy(.72f),
        outline = text.copy(.32f), outlineVariant = text.copy(.20f)
    )
}

val foreground: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
val muted: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
val accent: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val buttonFill: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primaryContainer
val ink: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary

// Only the built-in sunset uses this filter. Keep its lighting without decoding another bitmap.
private fun duskFilter(hue: Int): ColorFilter? {
    if (hue == SUNSET) return null
    val tint = themeColor(hue, .82f, .57f)
    val gain = .55f / (.26f * tint.red + .65f * tint.green + .09f * tint.blue).coerceIn(.48f, .8f)
    val r = gain * tint.red
    val g = gain * tint.green
    val b = gain * tint.blue
    return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        .60f*r, .32f*r, .08f*r, 0f, 0f,
        .60f*g, .32f*g, .08f*g, 0f, 0f,
        .60f*b, .32f*b, .08f*b, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )))
}

val LocalDuskFilter = compositionLocalOf<ColorFilter?> { null }

@Composable
fun VolnaTheme(hue: Int, content: @Composable () -> Unit) {
    val colors = remember(hue) { themeColors(hue) }
    val filter = remember(hue) { duskFilter(hue) }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalDuskFilter provides filter,
            LocalContentColor provides colors.onSurface,
            content = content
        )
    }
}
