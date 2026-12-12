package io.github.maelmbange.thighhigh.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.maelmbange.thighhigh.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** The look of the whole app (Settings > Apparence > Style). */
enum class UiStyle { Classic, Painterly }

/** Light or dark interface, or following the phone (the default). */
enum class UiMode { System, Light, Dark }

/**
 * The style chosen in Settings, readable anywhere (shapes are built outside
 * composition too). It is snapshot state: screens redraw when it changes.
 */
object Painterly {
    var style by mutableStateOf(UiStyle.Classic)
    /** Light paper texture over the whole screen. */
    var grain by mutableStateOf(true)
    /** How much the edges tremble, 0 (clean) to 1 (very painted). */
    var strength by mutableFloatStateOf(DEFAULT_STRENGTH)

    val on: Boolean get() = style == UiStyle.Painterly

    const val DEFAULT_STRENGTH = 0.55f

    /** Light, dark, or as the phone says (Settings > Apparence > Mode), for both styles. */
    var mode by mutableStateOf(UiMode.System)
    /** The mode as resolved by the theme: true when the app is dark right now. */
    var isDark by mutableStateOf(true)

    // The painterly palette (canvas sections "8 · Variante painterly" and
    // "10 · Mode clair / sombre"): paper by day, blue-grey "painted at night".
    val Paper: Color get() = if (isDark) Color(0xFF23262C) else Color(0xFFE4E2DF)
    val Card: Color get() = if (isDark) Color(0xFF2E323A) else Color(0xFFEFEDE9)
    val CardHigh: Color get() = if (isDark) Color(0xFF363B44) else Color(0xFFF5F3EF)
    val Ink: Color get() = if (isDark) Color(0xFFECE6DC) else Color(0xFF3E4A57)
    val InkSoft: Color get() = if (isDark) Color(0xFFB4B9C0) else Color(0xFF5B6773)
    val Teal: Color get() = if (isDark) Color(0xFF5E9E9E) else Color(0xFF7CC4C4)
    val Pink: Color get() = if (isDark) Color(0xFF9A6476) else Color(0xFFF2B3C4)
    val Rose: Color get() = if (isDark) Color(0xFF7E4E62) else Color(0xFFD98BA5)
    val Lavender: Color get() = if (isDark) Color(0xFF6F6494) else Color(0xFFB8A6D9)
    val Sky: Color get() = if (isDark) Color(0xFF4E7489) else Color(0xFFA9D3EC)
    val Butter: Color get() = if (isDark) Color(0xFF8C7B48) else Color(0xFFF3DFA2)
}

val Nunito = FontFamily(
    Font(R.font.nunito_500, FontWeight.Normal),
    Font(R.font.nunito_500, FontWeight.Medium),
    Font(R.font.nunito_700, FontWeight.SemiBold),
    Font(R.font.nunito_800, FontWeight.Bold),
    Font(R.font.nunito_900, FontWeight.ExtraBold),
    Font(R.font.nunito_900, FontWeight.Black),
)

/**
 * The app's rounded rectangle: plain in the classic style, with a trembling
 * hand-painted edge in the painterly one. Use it in place of RoundedCornerShape.
 */
fun appShape(radius: Dp): Shape =
    if (Painterly.on) WobblyShape(radius, Painterly.strength) else RoundedCornerShape(radius)

/** Same as [appShape], for the top corners only (sheets, strips). */
fun appTopShape(radius: Dp): Shape =
    if (Painterly.on) WobblyShape(radius, Painterly.strength, topOnly = true)
    else RoundedCornerShape(topStart = radius, topEnd = radius)

/**
 * A rounded rectangle whose edge wanders a little, like a brush stroke. The
 * wobble depends only on the size and the seed, so it stays put between frames.
 */
class WobblyShape(
    private val radius: Dp,
    private val strength: Float,
    private val seed: Int = 0,
    private val topOnly: Boolean = false,
) : CornerBasedShape(
    CornerSize(radius), CornerSize(radius),
    CornerSize(if (topOnly) 0.dp else radius), CornerSize(if (topOnly) 0.dp else radius),
) {
    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) = this

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        // Pixels per dp, from the corner (the base class only gives pixels).
        val px = if (radius.value > 0f) topStart / radius.value else 2.75f
        val amp = (0.8f + 3.4f * strength) * px * min(1f, min(size.width, size.height) / (40f * px))
        val r = min(topStart, min(size.width, size.height) / 2f)
        return Outline.Generic(wobblyPath(size, r, amp, seed, topOnly, 10f * px))
    }

    override fun equals(other: Any?) =
        other is WobblyShape && other.radius == radius && other.strength == strength && other.seed == seed && other.topOnly == topOnly

    override fun hashCode() = ((radius.hashCode() * 31 + strength.hashCode()) * 31 + seed) * 31 + topOnly.hashCode()
}

/** Points along a rounded rectangle, each pushed in or out by smooth noise. */
private fun wobblyPath(size: Size, r: Float, amp: Float, seed: Int, topOnly: Boolean, step: Float): Path {
    val w = size.width
    val h = size.height
    val rnd = Random(seed * 7919 + (w.toInt() shl 12) + h.toInt())
    // A few sine waves with random phases: smooth and cheap.
    val waves = List(4) { Triple(1 + it * 2 + rnd.nextInt(2), rnd.nextFloat() * 2f * PI.toFloat(), 1f / (it + 1.4f)) }
    val norm = waves.sumOf { it.third.toDouble() }.toFloat()
    fun noise(t: Float): Float = waves.sumOf { (a, p, k) -> (k * sin(2f * PI.toFloat() * a * t + p)).toDouble() }.toFloat() / norm

    val rb = if (topOnly) 0f else r
    // The perimeter as a list of (x, y, nx, ny): point and outward normal.
    val pts = ArrayList<FloatArray>()
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, nx: Float, ny: Float) {
        val len = kotlin.math.hypot(x1 - x0, y1 - y0)
        val n = max(1, (len / step).toInt())
        for (i in 0 until n) {
            val t = i / n.toFloat()
            pts += floatArrayOf(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, nx, ny)
        }
    }
    fun arc(cx: Float, cy: Float, rad: Float, from: Float) {
        if (rad <= 0f) return
        val n = max(2, (rad * PI.toFloat() / 2f / step).toInt())
        for (i in 0 until n) {
            val a = from + (PI.toFloat() / 2f) * i / n
            pts += floatArrayOf(cx + rad * cos(a), cy + rad * sin(a), cos(a), sin(a))
        }
    }
    val pi = PI.toFloat()
    line(r, 0f, w - r, 0f, 0f, -1f)
    arc(w - r, r, r, -pi / 2f)
    line(w, r, w, h - rb, 1f, 0f)
    arc(w - rb, h - rb, rb, 0f)
    line(w - rb, h, rb, h, 0f, 1f)
    arc(rb, h - rb, rb, pi / 2f)
    line(0f, h - rb, 0f, r, -1f, 0f)
    arc(r, r, r, pi)

    val path = Path()
    val count = pts.size
    for (i in 0..count) {
        val p = pts[i % count]
        // Keep the shape inside its bounds: the edge only goes inward.
        val d = amp * (0.5f + 0.5f * noise(i / count.toFloat()))
        val x = (p[0] - p[2] * d).coerceIn(0f, w)
        val y = (p[1] - p[3] * d).coerceIn(0f, h)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/**
 * The ink line of the painterly style: a second trembling outline drawn a
 * little off the fill, as when the brush and the pen don't quite agree.
 * Does nothing in the classic style.
 */
fun Modifier.inkOutline(radius: Dp = 16.dp, alpha: Float = 0.7f, color: Color = Painterly.Ink): Modifier =
    drawWithContent {
        drawContent()
        if (!Painterly.on) return@drawWithContent
        val outline = WobblyShape(radius, Painterly.strength, seed = 11).createOutline(size, layoutDirection, this)
        val off = 1.dp.toPx()
        translate(off, -off) {
            drawOutline(outline, color.copy(alpha = alpha), style = Stroke(width = 1.8.dp.toPx()))
        }
    }

/** One small tile of paper grain, made once and repeated over the screen. */
private val grainTile: Bitmap by lazy {
    val n = 128
    val rnd = Random(4)
    val pixels = IntArray(n * n) {
        val a = (rnd.nextFloat() * rnd.nextFloat() * 255).toInt()
        (a shl 24) or 0x5A544F
    }
    Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
}

/** The same grain in light specks, for the dark paper. */
private val grainTileLight: Bitmap by lazy {
    val n = 128
    val rnd = Random(4)
    val pixels = IntArray(n * n) {
        val a = (rnd.nextFloat() * rnd.nextFloat() * 200).toInt()
        (a shl 24) or 0xF1ECE3
    }
    Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
}

/** Paper grain over everything drawn inside, in the painterly style with the grain setting on. */
fun Modifier.paperGrain(): Modifier = drawWithCache {
    val dark = ShaderBrush(ImageShader(grainTile.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    val light = ShaderBrush(ImageShader(grainTileLight.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    onDrawWithContent {
        drawContent()
        if (Painterly.on && Painterly.grain) {
            if (Painterly.isDark) drawRect(light, alpha = 0.14f) else drawRect(dark, alpha = 0.22f)
        }
    }
}

/** A color brought to the painterly pastel: lighter and less saturated. */
fun Color.pastel(lightness: Float = 0.8f, maxSaturation: Float = 0.55f): Color = withHsl(lightness, maxSaturation)

/** A color made readable as text or ink on the paper, keeping its hue. */
fun Color.inked(lightness: Float = 0.40f, maxSaturation: Float = 0.45f): Color = withHsl(lightness, maxSaturation)

internal fun Color.withHsl(lightness: Float, maxSaturation: Float): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.RGBToHSL((red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt(), hsl)
    hsl[1] = min(hsl[1], maxSaturation)
    hsl[2] = lightness
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

/**
 * How light the painterly cover colors are (dark and light mode) and how
 * saturated they may stay: vivid enough that a red cover still reads red.
 */
internal const val PAINT_DARK_L = 0.64f
internal const val PAINT_LIGHT_L = 0.44f
internal const val PAINT_SAT = 0.80f

/** The cover palette as the painterly style shows it: inked hues that read on paper. */
fun CoverPalette.styled(): CoverPalette = when {
    Painterly.on && Painterly.isDark -> CoverPalette(primary.pastel(PAINT_DARK_L, PAINT_SAT), secondary.pastel(PAINT_DARK_L, PAINT_SAT), tertiary.pastel(PAINT_DARK_L, PAINT_SAT))
    Painterly.on -> CoverPalette(primary.inked(PAINT_LIGHT_L, PAINT_SAT), secondary.inked(PAINT_LIGHT_L, PAINT_SAT), tertiary.inked(PAINT_LIGHT_L, PAINT_SAT))
    !Painterly.isDark -> CoverPalette(primary.inked(0.40f, 0.75f), secondary.inked(0.38f, 0.7f), tertiary.inked(0.38f, 0.7f))
    else -> this
}

/**
 * The big word painted in teal behind a header, like lettering on a wall.
 * Only in the painterly style.
 */
@Composable
fun PaintedWord(text: String, fontSize: TextUnit, modifier: Modifier = Modifier, color: Color = Painterly.Teal) {
    if (!Painterly.on) return
    Box(modifier.graphicsLayer { alpha = if (Painterly.isDark) 0.24f else 0.32f }) {
        Text(
            text,
            fontFamily = Nunito,
            fontWeight = FontWeight.Black,
            fontSize = fontSize,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}
