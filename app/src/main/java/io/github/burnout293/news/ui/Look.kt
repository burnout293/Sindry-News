package io.github.burnout293.news.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.LookStyle

/** Colours of everything drawn over the wallpaper. The same as in Sindry Launcher. */
@Immutable
data class Look(
    /** Behind the pages; transparent when the blurred wallpaper itself is the background. */
    val page: Color,
    val sheet: Color,
    val card: Color,
    val accent: Color,
    val onAccent: Color,
    val dim: Color,
    val rule: Color,
    val veil: Color,
) {
    companion object {
        /** [blurred]: the phone can blur what is behind the app. Without it the veil must hide more. */
        fun of(style: LookStyle, wallpaper: Int?, blurred: Boolean): Look = when (style) {
            LookStyle.GLASS -> Look(
                page = Color.Transparent, sheet = Color(0xFF1A202D), card = Color.White.copy(alpha = .13f), accent = Color.White, onAccent = Color(0xFF131A24),
                dim = Color.White.copy(alpha = .74f), rule = Color.White.copy(alpha = .16f), veil = Color(0xFF080B14).copy(alpha = if (blurred) .68f else .80f),
            )
            LookStyle.INK -> Look(
                page = Color(0xFF18222D), sheet = Color(0xFF18222D), card = Color(0xFF24313E), accent = Color(0xFFFFC42E), onAccent = Color(0xFF16202B),
                dim = Color(0xFFA5B2BE), rule = Color(0xFF33424F), veil = Color(0xFF0C1219).copy(alpha = .5f),
            )
            LookStyle.WALLPAPER -> {
                val (hue, strength) = tint(wallpaper ?: 0xFF5B6CF0.toInt())
                fun tone(saturation: Float, lightness: Float) = Color.hsl(hue, saturation * strength, lightness)
                Look(
                    page = tone(.36f, .13f), sheet = tone(.36f, .13f), card = tone(.34f, .21f), accent = tone(.78f, .78f), onAccent = tone(.55f, .14f),
                    dim = tone(.24f, .76f), rule = tone(.32f, .29f), veil = tone(.4f, .08f).copy(alpha = .5f),
                )
            }
        }

        /** Hue of a colour, and how much of it to use: a grey wallpaper must give a grey app. */
        fun tint(color: Int): Pair<Float, Float> {
            val r = (color shr 16 and 0xFF) / 255f
            val g = (color shr 8 and 0xFF) / 255f
            val b = (color and 0xFF) / 255f
            val high = maxOf(r, g, b)
            val low = minOf(r, g, b)
            val spread = high - low
            if (spread < .02f) return 220f to 0f
            val hue = 60f * when (high) {
                r -> ((g - b) / spread).mod(6f)
                g -> (b - r) / spread + 2f
                else -> (r - g) / spread + 4f
            }
            return hue to (spread / high * 1.6f).coerceIn(.25f, 1f)
        }
    }
}

val LocalApp = staticCompositionLocalOf<NewsApp> { error("NewsApp") }
val LocalConfig = compositionLocalOf { Config() }
val LocalLook = compositionLocalOf { Look.of(LookStyle.GLASS, null, true) }
val LocalShell = staticCompositionLocalOf<Shell> { error("Shell") }

@OptIn(ExperimentalTextApi::class)
private fun archivo(weight: Int, width: Float) = Font(
    R.font.archivo, weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

/** One typeface whose width changes with its part: wide for titles, regular for the text. */
object Type {
    private val regular = FontFamily(archivo(400, 100f), archivo(500, 100f), archivo(600, 100f))
    private val wide = FontFamily(archivo(640, 113f))

    val title = TextStyle(Color.White, 26.sp, FontWeight(640), fontFamily = wide, lineHeight = 30.sp)
    val heading = TextStyle(Color.White, 20.sp, FontWeight(640), fontFamily = wide, lineHeight = 25.sp)
    val strong = TextStyle(Color.White, 16.sp, FontWeight(600), fontFamily = regular, lineHeight = 21.sp)
    val body = TextStyle(Color.White, 16.sp, FontWeight(400), fontFamily = regular, lineHeight = 22.sp)
    val label = TextStyle(Color.White, 15.sp, FontWeight(600), fontFamily = regular, lineHeight = 20.sp)
    val small = TextStyle(Color.White, 14.sp, FontWeight(400), fontFamily = regular, lineHeight = 19.sp)
    val caption = TextStyle(Color.White, 12.sp, FontWeight(500), fontFamily = regular, lineHeight = 15.sp)
}
