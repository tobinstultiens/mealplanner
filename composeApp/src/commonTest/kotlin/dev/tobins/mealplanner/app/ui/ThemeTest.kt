package dev.tobins.mealplanner.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemeTest {
    private fun contrast(a: Color, b: Color): Double {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    /** The text colour and the background it sits on, for every pairing the components use. */
    private fun pairs(c: ColorScheme, app: AppColors, warning: Color, card: Color) = mapOf(
        "onPrimary/primary" to (c.onPrimary to c.primary),
        "onPrimaryContainer/primaryContainer" to (c.onPrimaryContainer to c.primaryContainer),
        "onSecondaryContainer/secondaryContainer" to (c.onSecondaryContainer to c.secondaryContainer),
        "onTertiaryContainer/tertiaryContainer" to (c.onTertiaryContainer to c.tertiaryContainer),
        "onError/error" to (c.onError to c.error),
        "onErrorContainer/errorContainer" to (c.onErrorContainer to c.errorContainer),
        "onSurface/surface" to (c.onSurface to c.surface),
        "onBackground/background" to (c.onBackground to c.background),
        "onSurfaceVariant/surface" to (c.onSurfaceVariant to c.surface),
        "onSurfaceVariant/card" to (c.onSurfaceVariant to card),
        "onSurface/card" to (c.onSurface to card),
        "onSurfaceVariant/surfaceContainerHighest" to (c.onSurfaceVariant to c.surfaceContainerHighest),
        "onSurface/surfaceContainerHighest" to (c.onSurface to c.surfaceContainerHighest),
        "inverseOnSurface/inverseSurface" to (c.inverseOnSurface to c.inverseSurface),
        // Coloured text straight on the screen and on a card: headers, errors, warnings, offers.
        "primary/surface" to (c.primary to c.surface),
        "primary/card" to (c.primary to card),
        "primary/secondaryContainer" to (c.primary to c.secondaryContainer),
        "error/surface" to (c.error to c.surface),
        "error/card" to (c.error to card),
        "tertiary/surface" to (c.tertiary to c.surface),
        "tertiary/card" to (c.tertiary to card),
        "warning/surface" to (warning to c.surface),
        "warning/card" to (warning to card),
        "warning/surfaceContainerHighest" to (warning to c.surfaceContainerHighest),
        // The roles Material has no slot for.
        "greenText/surface" to (app.greenText to c.surface),
        "greenText/card" to (app.greenText to card),
        "linkPressed/card" to (app.linkPressed to card),
        "onSoftGreen/softGreen" to (app.onSoftGreen to app.softGreen),
        "onForest/forest" to (app.onForest to app.forest),
        "mutedOnForest/forest" to (app.mutedOnForest to app.forest),
        "lime/forest" to (app.lime to app.forest),
        "offer/card" to (app.offer to card),
        "offer/surface" to (app.offer to c.surface),
        "offer/offerTag" to (app.offer to app.offerTag),
        "checkText/card" to (app.checkText to card),
        "protein/card" to (app.protein to card),
        "carbs/card" to (app.carbs to card),
        "fat/card" to (app.fat to card),
        "fibre/card" to (app.fibre to card),
        "onSurface/track" to (c.onSurface to app.track),
        "onSurfaceVariant/track" to (c.onSurfaceVariant to app.track),
        "onSurface/selectedSegment" to (c.onSurface to app.selectedSegment),
        "onSurface/selectedNumber" to (c.onSurface to app.selectedNumber),
    )

    @Test
    fun textMeetsWcagAaOnItsBackgroundInBothSchemes() {
        for (dark in listOf(false, true)) {
            val scheme = appColorScheme(dark)
            pairs(scheme, appColors(dark), warningColor(dark), scheme.surfaceContainer).forEach { (name, pair) ->
                val ratio = contrast(pair.first, pair.second)
                assertTrue(ratio >= 4.5, "$name in ${if (dark) "dark" else "light"} has contrast $ratio, below 4.5")
            }
        }
    }

    @Test
    fun theRolesOfTheDesignReadmeHaveItsValues() {
        val light = appColorScheme(false)
        val dark = appColorScheme(true)
        // Ground, surface (the cards), text, muted text, primary and text on primary of docs/design/redesign/README.md.
        assertEquals(listOf(0xFFF1F5EE, 0xFFFFFFFF, 0xFF111312, 0xFF56605A, 0xFF1B6B3C, 0xFFFEFEFE).map(::Color),
            listOf(light.background, light.surfaceContainer, light.onSurface, light.onSurfaceVariant, light.primary, light.onPrimary))
        assertEquals(listOf(0xFF0B110D, 0xFF131B16, 0xFFEAF2EA, 0xFF9DAB9F, 0xFF86E29B, 0xFF06250F).map(::Color),
            listOf(dark.background, dark.surfaceContainer, dark.onSurface, dark.onSurfaceVariant, dark.primary, dark.onPrimary))
        assertEquals(listOf(0xFFDDF0DF, 0xFFFFE9D1, 0xFF1D4F9C, 0xFF6B4BB3, 0xFF96690A).map(::Color),
            appColors(false).let { listOf(it.softGreen, it.offerTag, it.protein, it.carbs, it.fat) })
        assertEquals(listOf(0xFF183A24, 0xFF3A2410, 0xFF7FB0FF, 0xFFB9A2F5, 0xFFE3B95A).map(::Color),
            appColors(true).let { listOf(it.softGreen, it.offerTag, it.protein, it.carbs, it.fat) })
    }

    @Test
    fun theSchemesAreGreenNotTheDefaultPurple() {
        val light = appColorScheme(false)
        val dark = appColorScheme(true)
        assertTrue(light.background.luminance() > 0.5 && dark.background.luminance() < 0.1)
        for (scheme in listOf(light, dark)) {
            assertTrue(scheme.primary.green > scheme.primary.red && scheme.primary.green > scheme.primary.blue)
        }
    }

    @Test
    fun numericStyleTurnsOnTabularFiguresAndKeepsTheRest() {
        val base = AppTypography.bodyMedium
        val styled = base.numeric()
        assertEquals("tnum", styled.fontFeatureSettings)
        assertEquals(base.fontSize, styled.fontSize)
    }
}
