package io.github.maelmbange.thighhigh.ui

import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale

/** How the blurred cover behind the player moves (Settings). */
enum class CoverMotion { Drift, Breathe, Still }

/** The player's background cover settings: on/off, its movement and how visible it is (0 to 1). */
data class Backdrop(val enabled: Boolean = true, val motion: CoverMotion = CoverMotion.Drift, val intensity: Float = DEFAULT_INTENSITY) {
    /** The cover's opacity: 0.10 at "Discret", 0.50 at "Marqué"; the default gives about 0.22. */
    val alpha: Float get() = 0.10f + 0.40f * intensity.coerceIn(0f, 1f)

    companion object {
        const val DEFAULT_INTENSITY = 0.3f
    }
}

val LocalBackdrop = staticCompositionLocalOf { Backdrop() }

/**
 * The player's background: the theme gradient, then the cover, enlarged, very
 * blurred and faint, then a veil of the background color that turns opaque
 * from about two thirds of the height so the controls sit on a near-plain color.
 */
@Composable
fun CoverBackdrop(
    cover: Bitmap?,
    primary: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val background = MaterialTheme.colorScheme.background
    val settings = LocalBackdrop.current
    Box(modifier.background(Brush.verticalGradient(listOf(lerp(background, primary, 0.35f), background)))) {
        if (settings.enabled && cover != null) {
            BlurredCover(cover, settings)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0.15f),
                        0.4f to background.copy(alpha = 0.55f),
                        0.66f to background,
                    ),
                ),
            )
        }
        content()
    }
}

@Composable
private fun BlurredCover(cover: Bitmap, settings: Backdrop) {
    // A tiny copy drawn large blurs on every Android version; the real blur
    // (Android 12+) smooths what is left of its pixels.
    val small = remember(cover) { cover.scale(16, 16) }
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val motion = if (reduceMotion) CoverMotion.Still else settings.motion
    val transition = rememberInfiniteTransition(label = "backdrop")
    val drift by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (motion == CoverMotion.Drift) 40_000 else 12_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "drift",
    )
    Image(
        small.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = FilterQuality.High,
        alpha = settings.alpha,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val t = if (motion == CoverMotion.Still) 0.5f else drift
                val base = 1.6f
                when (motion) {
                    // Glides from one corner to the other and back, zooming a little.
                    CoverMotion.Drift -> {
                        val zoom = base * (1.05f + 0.07f * t)
                        scaleX = zoom; scaleY = zoom
                        translationX = (t - 0.5f) * size.width * 0.18f
                        translationY = (t - 0.5f) * size.height * 0.08f
                    }
                    // Swells and relaxes in place, like a slow breath.
                    CoverMotion.Breathe -> {
                        val zoom = base * (1.08f + 0.10f * t)
                        scaleX = zoom; scaleY = zoom
                    }
                    CoverMotion.Still -> {
                        scaleX = base * 1.08f; scaleY = base * 1.08f
                    }
                }
            }
            .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(40.dp) else Modifier),
    )
}
