package io.github.maelmbange.thighhigh.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** Red of the delete action, the one color that never follows the cover. */
val DeleteRed = Color(0xFFE5534B)

/**
 * One color per kind of text, the same role on every screen. They follow the
 * cover of the track that is playing, through the theme.
 */
object TextColors {
    /** Track and download titles. */
    val title: Color @Composable get() = MaterialTheme.colorScheme.onSurface
    /** The track that is playing, and the accent of the small controls. */
    val playing: Color @Composable get() = MaterialTheme.colorScheme.primary
    val artist: Color @Composable get() = MaterialTheme.colorScheme.secondary
    val genre: Color @Composable get() = MaterialTheme.colorScheme.tertiary
    /** Durations, times, statuses and hints. */
    val info: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * The palette of the track fixed as the theme (Settings), or null when the
 * colors follow the track that plays. The player reads it too.
 */
val LocalThemeLock = androidx.compose.runtime.compositionLocalOf<CoverPalette?> { null }

/** Black or white, whichever reads best on [background]. */
fun contentOn(background: Color): Color =
    if (background.luminance() > 0.4f) Color(0xFF101010) else Color.White

/**
 * The whole interface takes the colors of the playing track's cover (the
 * same palette as the full player and the terminal app): its main color for
 * accents and the highlighted track, the second for artists, the third for
 * genres. They fade over when the track changes.
 */
@Composable
fun ThighHighTheme(palette: CoverPalette = CoverPalette.Default, content: @Composable () -> Unit) {
    val dark = when (Painterly.mode) {
        UiMode.System -> androidx.compose.foundation.isSystemInDarkTheme()
        UiMode.Light -> false
        UiMode.Dark -> true
    }
    // Read outside composition too (shapes, outlines, the painterly colors).
    if (Painterly.isDark != dark) Painterly.isDark = dark
    // One MaterialTheme whatever the style and mode: switching them in Settings
    // only changes its values, so the screens underneath (Settings open) stay.
    val colors = when {
        Painterly.on -> painterlyColors(palette, dark)
        !dark -> classicLightColors(palette)
        else -> classicDarkColors(palette)
    }
    MaterialTheme(
        colorScheme = colors,
        typography = if (Painterly.on) painterlyTypography() else ClassicTypography,
        shapes = if (Painterly.on) painterlyShapes() else ClassicShapes,
        content = content,
    )
}

private val ClassicTypography = androidx.compose.material3.Typography()
private val ClassicShapes = androidx.compose.material3.Shapes()

/** The classic dark colors (the app's original look). */
@Composable
private fun classicDarkColors(palette: CoverPalette): androidx.compose.material3.ColorScheme {
    val spec = tween<Color>(600)
    val primary by animateColorAsState(palette.primary, spec, label = "primary")
    val secondary by animateColorAsState(palette.secondary, spec, label = "secondary")
    val tertiary by animateColorAsState(palette.tertiary, spec, label = "tertiary")
    val colors = darkColorScheme(
        primary = primary,
        onPrimary = contentOn(primary),
        secondary = secondary,
        onSecondary = contentOn(secondary),
        tertiary = tertiary,
        onTertiary = contentOn(tertiary),
        // Containers are the primary over the dark background, so cards,
        // big buttons and chips never fall back to Material's purple.
        primaryContainer = androidx.compose.ui.graphics.lerp(Color(0xFF121212), primary, 0.32f),
        onPrimaryContainer = Color.White,
        secondaryContainer = primary.copy(alpha = 0.25f),
        onSecondaryContainer = Color.White,
        tertiaryContainer = androidx.compose.ui.graphics.lerp(Color(0xFF121212), tertiary, 0.28f),
        onTertiaryContainer = Color.White,
        inversePrimary = primary,
        surfaceTint = primary,
        error = DeleteRed,
        background = Color(0xFF121212),
        surface = Color(0xFF121212),
        surfaceContainerLowest = Color(0xFF0D0D0D),
        surfaceContainerLow = Color(0xFF181818),
        surfaceContainer = Color(0xFF1E1E1E),
        surfaceContainerHigh = Color(0xFF262626),
        surfaceContainerHighest = Color(0xFF2E2E2E),
        surfaceVariant = Color(0xFF2A2A2A),
        outline = Color(0xFF5C5C5C),
        outlineVariant = Color(0xFF333333),
        onBackground = Color(0xFFEDEDED),
        onSurface = Color(0xFFEDEDED),
        onSurfaceVariant = Color(0xFF9A9A9A),
    )
    return colors
}

/**
 * The painterly style: light paper, ink text, and the cover's colors brought
 * to soft pastels (containers) or inked hues (text and accents), in Nunito,
 * with trembling hand-painted edges on every Material shape.
 */
@Composable
private fun painterlyColors(palette: CoverPalette, dark: Boolean): androidx.compose.material3.ColorScheme {
    val spec = tween<Color>(600)
    // By day: inked hues on paper and pastel washes. At night: pastel hues on
    // the dark paper and deep washes.
    val primary by animateColorAsState(if (dark) palette.primary.pastel(PAINT_DARK_L, PAINT_SAT) else palette.primary.inked(PAINT_LIGHT_L, PAINT_SAT), spec, label = "primary")
    val secondary by animateColorAsState(if (dark) palette.secondary.pastel(PAINT_DARK_L, PAINT_SAT) else palette.secondary.inked(PAINT_LIGHT_L, PAINT_SAT), spec, label = "secondary")
    val tertiary by animateColorAsState(if (dark) palette.tertiary.pastel(PAINT_DARK_L, PAINT_SAT) else palette.tertiary.inked(PAINT_LIGHT_L, PAINT_SAT), spec, label = "tertiary")
    val wash by animateColorAsState(if (dark) palette.primary.withHsl(0.36f, 0.32f) else palette.primary.pastel(0.80f), spec, label = "wash")
    val washTertiary by animateColorAsState(if (dark) palette.tertiary.withHsl(0.34f, 0.3f) else palette.tertiary.pastel(0.82f), spec, label = "washTertiary")
    val ink = Painterly.Ink
    val onAccent = if (dark) Color(0xFF23262C) else Color.White
    val scheme = if (dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()
    val colors = scheme.copy(
        primary = primary,
        onPrimary = onAccent,
        secondary = secondary,
        onSecondary = onAccent,
        tertiary = tertiary,
        onTertiary = onAccent,
        primaryContainer = wash,
        onPrimaryContainer = ink,
        secondaryContainer = wash.copy(alpha = 0.7f),
        onSecondaryContainer = ink,
        tertiaryContainer = washTertiary,
        onTertiaryContainer = ink,
        inversePrimary = wash,
        surfaceTint = Color.Transparent,
        error = if (dark) Color(0xFFE88A84) else Color(0xFFC0443D),
        background = Painterly.Paper,
        surface = Painterly.Paper,
        surfaceContainerLowest = if (dark) Color(0xFF1C1F24) else Color(0xFFF7F5F1),
        surfaceContainerLow = if (dark) Color(0xFF292C33) else Color(0xFFEAE8E4),
        surfaceContainer = Painterly.Card,
        surfaceContainerHigh = Painterly.CardHigh,
        surfaceContainerHighest = if (dark) Color(0xFF404651) else Color(0xFFDAD7D2),
        surfaceVariant = if (dark) Color(0xFF3A3F48) else Color(0xFFDCD9D4),
        outline = if (dark) Color(0xFF8A9099) else Color(0xFF8A939C),
        outlineVariant = if (dark) Color(0xFF454B55) else Color(0xFFCBC7C1),
        onBackground = ink,
        onSurface = ink,
        onSurfaceVariant = Painterly.InkSoft,
        inverseSurface = ink,
        inverseOnSurface = Painterly.Paper,
        scrim = Color(0xFF15171B),
    )
    return colors
}

/** Nunito everywhere, heavier than Material's defaults. */
private fun painterlyTypography(): androidx.compose.material3.Typography {
    val base = androidx.compose.material3.Typography()
    fun androidx.compose.ui.text.TextStyle.n(weight: androidx.compose.ui.text.font.FontWeight? = null) =
        copy(fontFamily = Nunito, fontWeight = weight ?: fontWeight)
    val bold = androidx.compose.ui.text.font.FontWeight.Bold
    val black = androidx.compose.ui.text.font.FontWeight.ExtraBold
    val typography = androidx.compose.material3.Typography(
        displayLarge = base.displayLarge.n(black), displayMedium = base.displayMedium.n(black), displaySmall = base.displaySmall.n(black),
        headlineLarge = base.headlineLarge.n(black), headlineMedium = base.headlineMedium.n(black), headlineSmall = base.headlineSmall.n(black),
        titleLarge = base.titleLarge.n(black), titleMedium = base.titleMedium.n(bold), titleSmall = base.titleSmall.n(bold),
        bodyLarge = base.bodyLarge.n(androidx.compose.ui.text.font.FontWeight.SemiBold), bodyMedium = base.bodyMedium.n(androidx.compose.ui.text.font.FontWeight.SemiBold),
        bodySmall = base.bodySmall.n(androidx.compose.ui.text.font.FontWeight.SemiBold),
        labelLarge = base.labelLarge.n(bold), labelMedium = base.labelMedium.n(bold), labelSmall = base.labelSmall.n(bold),
    )
    return typography
}

/** Trembling hand-painted edges on every Material shape. */
private fun painterlyShapes(): androidx.compose.material3.Shapes {
    val s = Painterly.strength
    return androidx.compose.material3.Shapes(
        extraSmall = WobblyShape(6.dp, s, 1),
        small = WobblyShape(10.dp, s, 2),
        medium = WobblyShape(14.dp, s, 3),
        large = WobblyShape(18.dp, s, 4),
        extraLarge = WobblyShape(26.dp, s, 5),
    )
}

/**
 * The classic style by day: the same layout on off-white, white cards, near
 * black text; the cover's colors darkened so they read on white.
 */
@Composable
private fun classicLightColors(palette: CoverPalette): androidx.compose.material3.ColorScheme {
    val spec = tween<Color>(600)
    val primary by animateColorAsState(palette.primary.inked(0.40f, 0.75f), spec, label = "primary")
    val secondary by animateColorAsState(palette.secondary.inked(0.38f, 0.7f), spec, label = "secondary")
    val tertiary by animateColorAsState(palette.tertiary.inked(0.38f, 0.7f), spec, label = "tertiary")
    val background = Color(0xFFF7F5F2)
    val colors = androidx.compose.material3.lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        secondary = secondary,
        onSecondary = Color.White,
        tertiary = tertiary,
        onTertiary = Color.White,
        primaryContainer = androidx.compose.ui.graphics.lerp(Color.White, primary, 0.22f),
        onPrimaryContainer = Color(0xFF1D1B1E),
        secondaryContainer = primary.copy(alpha = 0.16f),
        onSecondaryContainer = Color(0xFF1D1B1E),
        tertiaryContainer = androidx.compose.ui.graphics.lerp(Color.White, tertiary, 0.2f),
        onTertiaryContainer = Color(0xFF1D1B1E),
        inversePrimary = primary,
        surfaceTint = primary,
        error = Color(0xFFC62828),
        background = background,
        surface = background,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFBFAF8),
        surfaceContainer = Color.White,
        surfaceContainerHigh = Color(0xFFEFEBE6),
        surfaceContainerHighest = Color(0xFFE6E2DC),
        surfaceVariant = Color(0xFFEAE6E0),
        outline = Color(0xFF8E8E95),
        outlineVariant = Color(0xFFDDD9D3),
        onBackground = Color(0xFF1D1B1E),
        onSurface = Color(0xFF1D1B1E),
        onSurfaceVariant = Color(0xFF5E5E66),
    )
    return colors
}
