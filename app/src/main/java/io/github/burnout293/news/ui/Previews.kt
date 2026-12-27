package io.github.burnout293.news.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.LookStyle

/** The preview is drawn as if the screen were 120 wide; the places are those of [FeedPage]. */
private const val WIDE = 120f
private const val HIGH = 216f

/** The feed in small, as [style] would show it. Only for the eyes: the name of the style is written under it. */
@Composable
fun FeedPreview(style: LookStyle, accent: Int?, blurred: Boolean, chosen: Boolean) {
    val look = remember(style, accent, blurred) { Look.of(style, accent, blurred) }
    val shape = RoundedCornerShape(12.dp)
    val ring = RoundedCornerShape(16.dp)
    Canvas(
        Modifier.fillMaxWidth().then(if (chosen) Modifier.border(2.dp, LocalLook.current.accent, ring) else Modifier).padding(4.dp)
            .aspectRatio(WIDE / HIGH).clip(shape).border(1.dp, LocalLook.current.rule, shape),
    ) {
        scale(size.width / WIDE, Offset.Zero) {
            if (style == LookStyle.GLASS) {
                wallpaper(accent)
                drawRect(look.veil, size = Size(WIDE, HIGH))
            } else drawRect(look.page, size = Size(WIDE, HIGH))
            feed(look)
        }
    }
}

/** Waves in the colour of the real wallpaper: an app may not read the picture itself. */
private fun DrawScope.wallpaper(accent: Int?) {
    val (hue, strength) = Look.tint(accent ?: 0xFF5B6CF0.toInt())
    fun tone(turn: Float, light: Float) = Color.hsl((hue + turn).mod(360f), .5f * strength, light)
    fun wave(color: Color, y: Float) = drawPath(
        Path().apply {
            moveTo(0f, y)
            cubicTo(24f, y - 22f, 42f, y + 18f, 66f, y)
            cubicTo(86f, y - 16f, 102f, y - 14f, WIDE, y - 4f)
            lineTo(WIDE, HIGH)
            lineTo(0f, HIGH)
            close()
        },
        color,
    )
    drawRect(tone(0f, .62f), size = Size(WIDE, HIGH))
    wave(tone(24f, .5f), 74f)
    wave(tone(-24f, .42f), 118f)
    wave(tone(0f, .26f), 164f)
}

private fun DrawScope.feed(look: Look) {
    fun bar(x: Float, y: Float, w: Float, h: Float, color: Color = Color.White, round: Float = h / 2) = drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(round))
    bar(5f, 7f, 46f, 6f)
    bar(5f, 19f, 17f, 12f, look.accent)
    bar(9f, 24f, 9f, 2.5f, look.onAccent)
    listOf(25f to 21f, 49f to 21f, 73f to 18f, 94f to 30f).forEach { (x, w) ->
        drawRoundRect(look.rule, Offset(x, 19f), Size(w, 12f), CornerRadius(6f), Stroke(.8f))
        bar(x + 5f, 24f, w - 10f, 2.5f)
    }
    bar(5f, 37f, 110f, 58f, look.card, 4f)
    bar(5f, 101f, 104f, 5f)
    bar(5f, 109f, 72f, 5f)
    bar(5f, 119f, 54f, 3f, look.dim)
    listOf(130f, 160f, 190f).forEach { y ->
        drawRect(look.rule, Offset(5f, y), Size(110f, .8f))
        bar(5f, y + 7f, 68f, 4f)
        bar(5f, y + 14f, 44f, 4f)
        bar(5f, y + 22f, 48f, 2.5f, look.dim)
        bar(87f, y + 5f, 28f, 21f, look.card, 3f)
    }
}

/** The panel of Android with the tile of the app in it. Only for the eyes: its words stay whole even with the largest text. */
@Composable
fun ShadePreview(added: Boolean) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) { Shade(added) }
}

@Composable
private fun Shade(added: Boolean) {
    val look = LocalLook.current
    @Composable
    fun RowScope.Tile(glyph: Int, name: String, mine: Boolean = false) {
        val shape = RoundedCornerShape(28.dp)
        val ink = if (!mine) Color(0xFF8D98A8) else if (added) look.onAccent else Color.White
        Row(
            Modifier.weight(1f).heightIn(min = 60.dp).then(
                if (!mine) Modifier.background(Color(0xFF232A36), shape)
                else if (added) Modifier.background(look.accent, shape)
                else Modifier.drawBehind {
                    drawRoundRect(look.dim, cornerRadius = CornerRadius(28.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
                },
            ).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Glyph(glyph, null, size = 20.dp, tint = ink)
            Text(name, style = Type.small, color = ink)
        }
    }
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF0B0F17), RoundedCornerShape(18.dp)).padding(14.dp).clearAndSetSemantics {},
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.drawable.g_wifi, "Wi-Fi")
            Tile(R.drawable.g_bluetooth, "Bluetooth")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(R.drawable.g_download, "Télécharger les actus", mine = true)
            Tile(R.drawable.g_lightbulb, "Lampe torche")
        }
    }
}

/** The icon of the app, cut as most phones do. */
@Composable
fun AppIcon() = Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)), Alignment.Center) {
    // Android shows 72 of the 108 points of an icon.
    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(96.dp))
    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(96.dp))
}
