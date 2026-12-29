package dev.losku.volna

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class ThemeTest {
    @Test fun panelAndButtonContrast() {
        fun contrast(light: Color, dark: Color) =
            (light.compositeOver(dark).luminance() + .05f) / (dark.luminance() + .05f)

        for (hue in GRAPHITE..360) {
            val colors = themeColors(hue)
            for (text in listOf(colors.primary, colors.onSurface, colors.onSurfaceVariant)) {
                assertTrue("Panel at $hue", contrast(text, colors.surfaceContainer) >= 4.5f)
            }
            assertTrue("Button at $hue", contrast(colors.primaryContainer, colors.onPrimaryContainer) >= 4.5f)
        }
    }

    @Test fun originalAndCustomColors() {
        assertEquals(Color(0xFFFFB787), themeColors(SUNSET).primary)
        assertEquals(themeColors(0).primary, themeColors(360).primary)
        assertNotEquals(themeColors(215).primary, themeColors(156).primary)
        val grey = themeColors(GRAPHITE).primary
        assertEquals(grey.blue, grey.red, .001f)
        assertEquals(grey.green, grey.red, .001f)
    }
}
