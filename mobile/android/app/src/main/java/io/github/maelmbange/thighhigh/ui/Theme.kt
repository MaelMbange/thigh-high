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
    if (Painterly.on) {
        PainterlyTheme(palette, content)
        return
    }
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
    MaterialTheme(colorScheme = colors, content = content)
}

/**
 * The painterly style: light paper, ink text, and the cover's colors brought
 * to soft pastels (containers) or inked hues (text and accents), in Nunito,
 * with trembling hand-painted edges on every Material shape.
 */
@Composable
private fun PainterlyTheme(palette: CoverPalette, content: @Composable () -> Unit) {
    val spec = tween<Color>(600)
    val primary by animateColorAsState(palette.primary.inked(0.42f), spec, label = "primary")
    val secondary by animateColorAsState(palette.secondary.inked(0.38f), spec, label = "secondary")
    val tertiary by animateColorAsState(palette.tertiary.inked(0.36f), spec, label = "tertiary")
    val wash by animateColorAsState(palette.primary.pastel(0.80f), spec, label = "wash")
    val washTertiary by animateColorAsState(palette.tertiary.pastel(0.82f), spec, label = "washTertiary")
    val ink = Painterly.Ink
    val colors = androidx.compose.material3.lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        secondary = secondary,
        onSecondary = Color.White,
        tertiary = tertiary,
        onTertiary = Color.White,
        primaryContainer = wash,
        onPrimaryContainer = ink,
        secondaryContainer = wash.copy(alpha = 0.7f),
        onSecondaryContainer = ink,
        tertiaryContainer = washTertiary,
        onTertiaryContainer = ink,
        inversePrimary = wash,
        surfaceTint = Color.Transparent,
        error = Color(0xFFC0443D),
        background = Painterly.Paper,
        surface = Painterly.Paper,
        surfaceContainerLowest = Color(0xFFF7F5F1),
        surfaceContainerLow = Color(0xFFEAE8E4),
        surfaceContainer = Painterly.Card,
        surfaceContainerHigh = Painterly.CardHigh,
        surfaceContainerHighest = Color(0xFFDAD7D2),
        surfaceVariant = Color(0xFFDCD9D4),
        outline = Color(0xFF8A939C),
        outlineVariant = Color(0xFFCBC7C1),
        onBackground = ink,
        onSurface = ink,
        onSurfaceVariant = Painterly.InkSoft,
        inverseSurface = ink,
        inverseOnSurface = Painterly.Paper,
        scrim = Color(0xFF3E4A57),
    )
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
    val s = Painterly.strength
    val shapes = androidx.compose.material3.Shapes(
        extraSmall = WobblyShape(6.dp, s, 1),
        small = WobblyShape(10.dp, s, 2),
        medium = WobblyShape(14.dp, s, 3),
        large = WobblyShape(18.dp, s, 4),
        extraLarge = WobblyShape(26.dp, s, 5),
    )
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
}
