package dev.tobins.mealplanner.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.Res
import dev.tobins.mealplanner.app.inter_bold
import dev.tobins.mealplanner.app.inter_extrabold
import dev.tobins.mealplanner.app.inter_medium
import dev.tobins.mealplanner.app.inter_regular
import dev.tobins.mealplanner.app.inter_semibold
import dev.tobins.mealplanner.app.systemColorScheme
import org.jetbrains.compose.resources.Font

/*
 * The app's look in one place: colours, type scale and spacing. Screens take all three from
 * here (through MaterialTheme and Spacing) and never write a colour of their own.
 */

/*
 * The palette is the approved redesign of December 2026 (docs/design/redesign/README.md, "Colours"): every
 * role has one value in light and one in dark, written out here so the app needs no colour library and the
 * palette is reviewable. The roles Material has a slot for fill the [ColorScheme]; the others (soft green,
 * offer, the four nutrient colours, ...) are in [AppColors]. Every text/background pair the screens use has a
 * contrast of at least 4.5:1 in both modes (WCAG AA); ThemeTest enforces it.
 */

/** The README's colour roles that Material's [ColorScheme] has no slot for, for one mode; see [MaterialTheme.appColors]. */
@Immutable
class AppColors(
    /** Links, a group's name, the fibre bar, the days' bars, the trend line. */
    val greenText: Color,
    /** A link under the pointer or finger. */
    val linkPressed: Color,
    /** "Log" on a pick, "Picked for this week", "On list". */
    val softGreen: Color,
    val onSoftGreen: Color,
    /** The dark panels: the picks bar on Recipes, the source panel of a new food. */
    val forest: Color,
    val onForest: Color,
    val mutedOnForest: Color,
    /** The one accent: a link or label on a forest panel. */
    val lime: Color,
    /** Secondary buttons, a food not picked yet. */
    val quietFill: Color,
    /** The empty part of the ring and the bars, the ground of a segmented control. */
    val track: Color,
    val selectedSegment: Color,
    /** The ground of the amount sheet's number while it is selected, so that the next key replaces it (issue 521). */
    val selectedNumber: Color,
    /** The timeline's line, a day's empty bar, the outline of a switched-off store. */
    val line: Color,
    /** A line between parts of a card, the chart's grid. */
    val divider: Color,
    val rowDivider: Color,
    /** The lines of the label's table, a day without entries in the week's chart. */
    val tableLine: Color,
    /** A deal's text, a saving. */
    val offer: Color,
    val offerTag: Color,
    /** The outline of a value that was read with doubt. */
    val checkThis: Color,
    /** The words of what is to check, on a card: a recipe that is not ranked, and why (`docs/design/recipes-ux/README.md`). */
    val checkText: Color,
    val protein: Color,
    val carbs: Color,
    val fat: Color,
    /** The target's dashed line and a day still going, in the week's chart. */
    val targetLine: Color,
    /** The dots of the weigh-ins in the chart. */
    val weighIn: Color,
    /** The ground where a recipe's photo goes. */
    val picture: Color,
    /** The hairline shadow of a card and a field: the 1 px ring around it and the soft drop below it. */
    val ring: Color,
    val drop: Color,
    /** The hairline above the bottom bar and a screen's footer. */
    val barLine: Color,
) {
    /** Fibre has no colour of its own: it uses green text. */
    val fibre: Color get() = greenText
}

private val LightApp = AppColors(
    greenText = Color(0xFF1F5C2E),
    linkPressed = Color(0xFF123C1D),
    softGreen = Color(0xFFDDF0DF),
    onSoftGreen = Color(0xFF14522C),
    forest = Color(0xFF123F26),
    onForest = Color(0xFFFDFDFD),
    mutedOnForest = Color(0xFFC9D0CA),
    lime = Color(0xFFCFF57A),
    quietFill = Color(0xFFE6ECE3),
    track = Color(0xFFE2E9DF),
    selectedSegment = Color(0xFFFFFFFF),
    selectedNumber = Color(0xFFCDE7D2),
    line = Color(0xFFD3DCD0),
    divider = Color(0xFFE7EAE5),
    rowDivider = Color(0xFFEEF0EC),
    tableLine = Color(0xFFDDE1DC),
    offer = Color(0xFF8A3D00),
    offerTag = Color(0xFFFFE9D1),
    checkThis = Color(0xFFB4610F),
    checkText = Color(0xFF8A4A0B),
    protein = Color(0xFF1D4F9C),
    carbs = Color(0xFF6B4BB3),
    fat = Color(0xFF96690A),
    targetLine = Color(0xFF8E978F),
    weighIn = Color(0xFFA9B2AB),
    picture = Color(0xFFDDE5DC),
    ring = Color(0xFF111312).copy(alpha = 0.05f),
    drop = Color(0xFF111312).copy(alpha = 0.06f),
    barLine = Color(0xFF111312).copy(alpha = 0.07f),
)

private val DarkApp = AppColors(
    greenText = Color(0xFF86E29B),
    linkPressed = Color(0xFFB5F0C1),
    softGreen = Color(0xFF183A24),
    onSoftGreen = Color(0xFFA8EDB6),
    forest = Color(0xFF183A24),
    onForest = Color(0xFFEAF2EA),
    mutedOnForest = Color(0xFFB8C4BB),
    lime = Color(0xFFCFF57A),
    quietFill = Color(0xFF1F2A23),
    track = Color(0xFF232E27),
    selectedSegment = Color(0xFF3A473E),
    // The theme's selection of text, the primary at 40 % over the surface, as docs/design/log-ux/README.md asks for dark.
    selectedNumber = Color(0xFF416B4B),
    line = Color(0xFF2A362E),
    divider = Color(0xFF232E27),
    rowDivider = Color(0xFF222B25),
    tableLine = Color(0xFF2A362E),
    offer = Color(0xFFFFB877),
    offerTag = Color(0xFF3A2410),
    checkThis = Color(0xFFE0943A),
    checkText = Color(0xFFE0943A),
    protein = Color(0xFF7FB0FF),
    carbs = Color(0xFFB9A2F5),
    fat = Color(0xFFE3B95A),
    targetLine = Color(0xFF6F7C72),
    weighIn = Color(0xFF5F6C62),
    picture = Color(0xFF1F2A23),
    ring = Color(0xFFEAF2EA).copy(alpha = 0.07f),
    drop = Color(0xFF000000).copy(alpha = 0.3f),
    barLine = Color(0xFFEAF2EA).copy(alpha = 0.09f),
)

/*
 * Material's slots, filled with the nearest README role. The README's "surface" (white cards, fields, the bottom
 * bar) is the container family, because Material's own `surface` is what a top bar and a screen are drawn on, and
 * that is the README's "ground". The slots the README has no role for:
 *  - error and its container keep the red of the earlier palette (the design shows no error);
 *  - tertiary is the offer colour, since the app uses it for deals and savings;
 *  - outline (the edge of a checkbox or switch) is the target line and outlineVariant the line, the nearest greys;
 *  - the inverse colours (a snackbar) are text and ground swapped;
 *  - the container stages are all the surface, except the highest, which is the quiet fill.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B6B3C),
    onPrimary = Color(0xFFFEFEFE),
    primaryContainer = LightApp.softGreen,
    onPrimaryContainer = LightApp.onSoftGreen,
    inversePrimary = Color(0xFF86E29B),
    secondary = LightApp.greenText,
    onSecondary = Color(0xFFFEFEFE),
    secondaryContainer = LightApp.softGreen,
    onSecondaryContainer = LightApp.onSoftGreen,
    tertiary = LightApp.offer,
    onTertiary = Color(0xFFFEFEFE),
    tertiaryContainer = LightApp.offerTag,
    onTertiaryContainer = LightApp.offer,
    background = Color(0xFFF1F5EE),
    onBackground = Color(0xFF111312),
    surface = Color(0xFFF1F5EE),
    onSurface = Color(0xFF111312),
    surfaceVariant = LightApp.quietFill,
    onSurfaceVariant = Color(0xFF56605A),
    surfaceTint = Color(0xFF1B6B3C),
    inverseSurface = Color(0xFF111312),
    inverseOnSurface = Color(0xFFF1F5EE),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = LightApp.targetLine,
    outlineVariant = LightApp.line,
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF1F5EE),
    surfaceDim = Color(0xFFF1F5EE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = LightApp.quietFill,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF86E29B),
    onPrimary = Color(0xFF06250F),
    primaryContainer = DarkApp.softGreen,
    onPrimaryContainer = DarkApp.onSoftGreen,
    inversePrimary = Color(0xFF1B6B3C),
    secondary = DarkApp.greenText,
    onSecondary = Color(0xFF06250F),
    secondaryContainer = DarkApp.softGreen,
    onSecondaryContainer = DarkApp.onSoftGreen,
    tertiary = DarkApp.offer,
    onTertiary = Color(0xFF3A2410),
    tertiaryContainer = DarkApp.offerTag,
    onTertiaryContainer = DarkApp.offer,
    background = Color(0xFF0B110D),
    onBackground = Color(0xFFEAF2EA),
    surface = Color(0xFF0B110D),
    onSurface = Color(0xFFEAF2EA),
    surfaceVariant = DarkApp.quietFill,
    onSurfaceVariant = Color(0xFF9DAB9F),
    surfaceTint = Color(0xFF86E29B),
    inverseSurface = Color(0xFFEAF2EA),
    inverseOnSurface = Color(0xFF0B110D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = DarkApp.targetLine,
    outlineVariant = DarkApp.line,
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF0B110D),
    surfaceDim = Color(0xFF0B110D),
    surfaceContainerLowest = Color(0xFF131B16),
    surfaceContainerLow = Color(0xFF131B16),
    surfaceContainer = Color(0xFF131B16),
    surfaceContainerHigh = Color(0xFF131B16),
    surfaceContainerHighest = DarkApp.quietFill,
)

/** The colour scheme for light or dark mode. */
fun appColorScheme(dark: Boolean): ColorScheme = if (dark) DarkColors else LightColors

/** The README's roles that [appColorScheme] has no slot for, for light or dark mode. */
fun appColors(dark: Boolean): AppColors = if (dark) DarkApp else LightApp

private val LocalAppColors = staticCompositionLocalOf { LightApp }

/** The colour roles of the current theme that Material has no slot for (soft green, offer, the nutrients, ...). */
val MaterialTheme.appColors: AppColors
    @Composable @ReadOnlyComposable get() = LocalAppColors.current

/**
 * The colour of warnings (text and icon on the screen's surfaces): an amber, since no slot of
 * the Material scheme reads as "careful" (tertiary is the offer colour here, and wallpaper colours would
 * make it anything). It keeps at least 4.5:1 on the surfaces in both schemes, and stays ours
 * when the scheme comes from the wallpaper.
 */
fun warningColor(dark: Boolean): Color = if (dark) Color(0xFFFFB95C) else Color(0xFF8A5100)

private val LocalWarningColor = staticCompositionLocalOf { warningColor(dark = false) }

/** The colour of warnings in the current theme; see [warningColor]. */
val MaterialTheme.warning: Color
    @Composable @ReadOnlyComposable get() = LocalWarningColor.current

/**
 * The type scale of the redesign (README, "Type"), in the platform's typeface; [MealPlannerTheme] sets it in
 * Inter. The names are Material's, mapped to the README's uses: headlineMedium is a screen's title,
 * titleMedium a section's title, titleSmall a row's name, labelLarge a button, labelSmall the bottom bar.
 */
val AppTypography: Typography = Typography().let { base ->
    base.copy(
        headlineMedium = base.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.025).em),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em),
        titleMedium = base.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em),
        titleSmall = base.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodySmall = base.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelMedium = base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    )
}

/** This type scale with every style set in [family]. */
private fun Typography.withFamily(family: FontFamily) = copy(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

/**
 * Inter, bundled with the app (composeResources/font, a Latin subset; the licence lies next to the files) so
 * nothing is downloaded at run time and no Google Play services are needed. In the browser the files load a
 * moment after the first frame; until then the text is in the platform's font.
 */
@Composable
private fun interFamily(): FontFamily = FontFamily(
    Font(Res.font.inter_regular, FontWeight.Normal),
    Font(Res.font.inter_medium, FontWeight.Medium),
    Font(Res.font.inter_semibold, FontWeight.SemiBold),
    Font(Res.font.inter_bold, FontWeight.Bold),
    Font(Res.font.inter_extrabold, FontWeight.ExtraBold),
)

/** The corners of the redesign (README, "Shapes"): a tag 8, a button, field or segmented control 14, a card 22. */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
)

/**
 * Figures of equal width (the OpenType "tnum" feature), so kcal, grams and euros line up in
 * columns and don't jitter when a value changes. The one style all number-heavy text uses.
 */
private val TabularFigures = TextStyle(fontFeatureSettings = "tnum")

/** This style with tabular figures: for text made of amounts. */
fun TextStyle.numeric(): TextStyle = merge(TabularFigures)

/** The distances between things; layout-specific sizes (icons, touch targets) stay literal. */
object Spacing {
    /** Between the screen's edge and its content. */
    val ScreenEdge = 16.dp

    /** Between the cards or sections of a screen. */
    val BetweenCards = 12.dp

    /** Inside a card, around its content. */
    val InsideCard = 16.dp

    /** Between the lines of a card, or the controls of a row. */
    val Related = 8.dp

    /** Between a label and its value, or the parts of a compact row. */
    val Tight = 4.dp

    /** Around a message that fills the empty part of a screen. */
    val Message = 24.dp
}

/**
 * Applies the app's colours, type scale and corners to [content]. With [systemColors] (where the
 * device offers them, see [systemColorScheme]) the colour scheme comes from the wallpaper;
 * the roles of [AppColors], the type scale and the corners stay the app's own.
 */
@Composable
fun MealPlannerTheme(dark: Boolean, systemColors: Boolean = false, content: @Composable () -> Unit) {
    val scheme = (if (systemColors) systemColorScheme(dark) else null) ?: appColorScheme(dark)
    val typography = AppTypography.withFamily(interFamily())
    CompositionLocalProvider(LocalWarningColor provides warningColor(dark), LocalAppColors provides appColors(dark)) {
        MaterialTheme(colorScheme = scheme, typography = typography, shapes = AppShapes, content = content)
    }
}
