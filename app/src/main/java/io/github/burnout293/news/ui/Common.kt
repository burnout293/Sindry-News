package io.github.burnout293.news.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.R
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun Glyph(@DrawableRes id: Int, label: String?, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = Color.White) =
    Icon(painterResource(id), label, modifier.size(size), tint)

@Composable
fun GlyphButton(@DrawableRes id: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Glyph(id, label) }

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, @DrawableRes glyph: Int? = null, main: Boolean = false, onClick: () -> Unit) {
    val look = LocalLook.current
    val ink = if (main) look.onAccent else Color.White
    Row(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(9.dp)).background(if (main) look.accent else look.card)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Glyph(glyph, null, size = 19.dp, tint = ink)
        Text(text, style = Type.label, color = ink)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Flow(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
fun Chip(text: String, on: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.heightIn(min = 44.dp).clip(shape)
            .then(if (on) Modifier.background(look.accent) else Modifier.border(1.dp, look.rule, shape))
            .selectable(on, role = role, onClick = onClick).padding(horizontal = 15.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Type.small, color = if (on) look.onAccent else Color.White) }
}

@Composable
fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) = Flow {
    options.forEach { (value, text) -> Chip(text, value == chosen) { onChoose(value) } }
}

/** One of several choices, with what it does. */
@Composable
fun ChoiceLine(text: String, why: String, on: Boolean, onClick: () -> Unit) {
    val look = LocalLook.current
    Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(22.dp).border(if (on) 7.dp else 1.5.dp, if (on) look.accent else look.dim, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(text, style = if (on) Type.strong else Type.body)
            Hint(why)
        }
    }
}

/** What is there, then what is not. */
@Composable
fun Points(yes: List<String>, no: List<String> = emptyList()) = Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
    @Composable
    fun Line(text: String, there: Boolean) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val ink = if (there) Color.White else LocalLook.current.dim
        Glyph(if (there) R.drawable.g_check else R.drawable.g_x, if (no.isEmpty()) null else if (there) "Oui" else "Non", size = 20.dp, tint = ink)
        Text(text, Modifier.weight(1f), style = Type.small, color = ink)
    }
    yes.forEach { Line(it, true) }
    no.forEach { Line(it, false) }
}

@Composable
fun SwitchLine(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val look = LocalLook.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, Modifier.weight(1f), style = Type.body)
        Box(Modifier.size(48.dp, 28.dp).clip(CircleShape).background(if (on) look.accent else look.rule).padding(3.dp)) {
            Box(Modifier.size(22.dp).align(if (on) Alignment.CenterEnd else Alignment.CenterStart).background(if (on) look.onAccent else Color.White, CircleShape))
        }
    }
}

/** A setting whose value opens a list. */
@Composable
fun ValueLine(text: String, value: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 3.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(text, Modifier.weight(1f), style = Type.body)
    Box(
        Modifier.weight(1.25f).heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp)).background(LocalLook.current.card)
            .clickable(role = Role.DropdownList, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        Alignment.CenterStart,
    ) { Text(value, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** What to do, with its drawing: one line of a menu. */
@Composable
fun ActionLine(@DrawableRes glyph: Int, text: String, detail: String? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Glyph(glyph, null)
    Column(Modifier.weight(1f)) {
        Text(text, style = Type.body)
        if (detail != null) Text(detail, style = Type.small, color = LocalLook.current.dim)
    }
}

/** A choice made elsewhere, that a touch removes. */
@Composable
fun Removable(text: String, onRemove: () -> Unit) = Row(
    Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(LocalLook.current.card)
        .clickable(onClickLabel = "Retirer", role = Role.Button, onClick = onRemove).padding(horizontal = 15.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(text, Modifier.weight(1f, fill = false), style = Type.small)
    Glyph(R.drawable.g_x, null, size = 16.dp)
}

@Composable
fun <T> Removables(list: List<T>, empty: String, label: (T) -> String, onRemove: (T) -> Unit) {
    if (list.isEmpty()) Text(empty, style = Type.small, color = LocalLook.current.dim)
    else Flow { list.forEach { item -> Removable(label(item)) { onRemove(item) } } }
}

/** A button that stays quiet until everything it needs is there. */
@Composable
fun MainButton(text: String, ready: Boolean, modifier: Modifier = Modifier, busy: Boolean = false, onClick: () -> Unit) {
    val look = LocalLook.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(9.dp)).background(if (ready) look.accent else look.card)
            .clickable(ready && !busy, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), look.onAccent, 2.dp)
        Text(text, style = Type.label, color = if (ready) look.onAccent else look.dim)
    }
}

@Composable
fun TopBar(title: String, action: @Composable () -> Unit = {}, onBack: () -> Unit) = Row(
    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 7.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    GlyphButton(R.drawable.g_arrow_left, "Retour", onClick = onBack)
    Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = Type.title)
    action()
}

/** The page of the settings around its sections. */
class Frame(val title: String, val scroll: ScrollState)

val LocalFrame = compositionLocalOf<Frame?> { null }

/** Goes to the top of the page by itself when [Shell.spot] names it, and shines a moment: near the end of a page it cannot go that high. */
@Composable
private fun Modifier.spot(name: String, scroll: ScrollState): Modifier {
    val shell = LocalShell.current
    val y = remember { intArrayOf(0) }
    val light = remember { Animatable(0f) }
    val color = LocalLook.current.accent
    val beat = rememberCoroutineScope()
    LaunchedEffect(shell.spot) {
        if (shell.spot != name) return@LaunchedEffect
        withFrameNanos {} // Everything has its place after the first drawing.
        scroll.scrollTo(y[0])
        beat.launch {
            light.snapTo(.16f)
            light.animateTo(0f, tween(900, delayMillis = 700))
        }
        shell.spot = null
    }
    return onPlaced { y[0] = it.positionInParent().y.roundToInt() }.drawBehind {
        if (light.value > 0f) drawRoundRect(color, Offset(-8.dp.toPx(), 0f), Size(size.width + 16.dp.toPx(), size.height), CornerRadius(12.dp.toPx()), alpha = light.value)
    }
}

@Composable
fun Section(title: String, why: String? = null, modifier: Modifier = Modifier, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(
    (LocalFrame.current?.let { modifier.spot(title, it.scroll) } ?: modifier).fillMaxWidth().padding(bottom = 20.dp),
) {
    if (!first) HorizontalDivider(Modifier.padding(bottom = 16.dp), color = LocalLook.current.rule)
    // The name of the page is already above.
    if (title != LocalFrame.current?.title) Text(title, Modifier.padding(bottom = 8.dp).semantics { heading() }, style = Type.strong.copy(fontSize = Type.heading.fontSize * .88f))
    if (why != null) Text(why, Modifier.padding(bottom = 10.dp), style = Type.small, color = LocalLook.current.dim)
    content()
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Type.small, color = LocalLook.current.dim)

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, @DrawableRes glyph: Int? = null,
    options: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default,
    secret: Boolean = false, trailing: @Composable () -> Unit = {},
) {
    val look = LocalLook.current
    // The whole field stays above the keyboard, not only its text.
    val here = remember { BringIntoViewRequester() }
    var typing by remember { mutableStateOf(false) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(typing, keyboard) { if (typing) here.bringIntoView() }
    Row(
        Modifier.bringIntoViewRequester(here).onFocusChanged { typing = it.hasFocus }.fillMaxWidth().heightIn(min = 50.dp).background(look.card, CircleShape).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (glyph != null) Glyph(glyph, null, size = 20.dp)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = Type.body, color = look.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value, onChange, modifier.fillMaxWidth(), textStyle = Type.body, singleLine = true, cursorBrush = SolidColor(look.accent),
                keyboardOptions = options, keyboardActions = actions,
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
        trailing()
    }
}
