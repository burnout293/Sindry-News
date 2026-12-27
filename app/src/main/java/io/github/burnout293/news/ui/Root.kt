package io.github.burnout293.news.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.LookStyle
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.feed.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/** The few ready-made controls use the typeface of the app too. */
private val LETTERS = Typography().run {
    val family = Type.body.fontFamily
    copy(displayLarge = displayLarge.copy(fontFamily = family), displayMedium = displayMedium.copy(fontFamily = family), bodySmall = bodySmall.copy(fontFamily = family))
}

@Composable
fun Root(activity: MainActivity, app: NewsApp) {
    val config by app.store.config.collectAsState()
    val wallpaper by app.wallpaper.accent.collectAsState()
    val shared by app.shared.collectAsState()
    val style = shared?.style ?: config.style
    val accent = shared?.color ?: wallpaper
    val canBlur by activity.canBlur.collectAsState()
    val shell = activity.shell
    val runner = remember { Runner(activity, app, shell) }
    val look = remember(style, accent, canBlur) { Look.of(style, accent, canBlur) }

    LaunchedEffect(style, canBlur) { activity.blur(style == LookStyle.GLASS && canBlur) }
    val wanted by activity.wanted.collectAsState()
    LaunchedEffect(wanted) {
        val page = wanted ?: return@LaunchedEffect
        activity.wanted.value = null
        runner.visit(page)
    }
    LaunchedEffect(Unit) {
        // The chip in use may be gone.
        app.restored.drop(1).collect { shell.part = Scope.All }
    }
    LaunchedEffect(Unit) {
        while (true) {
            shell.now = System.currentTimeMillis()
            delay(60_000 - shell.now % 60_000)
        }
    }
    Entries(app, shell, config)
    BackHandler(shell.canGoBack) { shell.back() }

    CompositionLocalProvider(LocalApp provides app, LocalConfig provides config, LocalLook provides look, LocalShell provides shell) {
        MaterialTheme(darkColorScheme(primary = look.accent, onPrimary = look.onAccent, surface = look.sheet, surfaceContainerHighest = look.card, primaryContainer = look.accent, onPrimaryContainer = look.onAccent), typography = LETTERS) {
            BoxWithConstraints(Modifier.fillMaxSize().background(if (style == LookStyle.GLASS) look.veil else look.page)) {
                val height = maxHeight
                val kept = rememberSaveableStateHolder()
                AnimatedContent(
                    shell.screen,
                    transitionSpec = { (fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 24 }) togetherWith fadeOut(tween(120)) },
                    label = "screen",
                ) { screen ->
                    // Coming back to a page finds it where it was left; a closed page is forgotten.
                    DisposableEffect(screen) { onDispose { if (screen !in shell.screens) kept.removeState(screen.toString()) } }
                    kept.SaveableStateProvider(screen.toString()) {
                        when (screen) {
                            Screen.Feed -> FeedPage(runner)
                            Screen.Search -> SearchPage(runner)
                            Screen.Saved -> SavedPage(runner)
                            is Screen.Read -> ReadPage(screen, runner)
                            Screen.Settings -> Opaque { SettingsPage(activity) }
                            is Screen.Part -> Opaque { RubricPage(screen.rubric, activity, runner) }
                            Screen.Find -> Opaque { FindPage(activity) }
                            Screen.Sources -> Opaque { SourcesPage(runner) }
                            Screen.MyAi -> Opaque { AiPage(runner) }
                            Screen.Digest -> Opaque { DigestPage(runner) }
                            Screen.Notices -> Opaque { NoticesPage(activity, runner) }
                        }
                    }
                }
                Sheets(height, runner)
                Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Notice()
                    if (shell.sheets.isEmpty()) Player()
                }
            }
        }
    }
}

/** Computes the feed again when something it depends on changes. */
@Composable
private fun Entries(app: NewsApp, shell: Shell, config: Config) {
    val news by app.news.state.collectAsState()
    val read by app.store.read.collectAsState()
    val hidden = if (config.reads == ReadStyle.HIDE) read else null
    LaunchedEffect(news.articles, news.loaded, config, hidden, shell.part, shell.now) {
        if (news.loaded) shell.entries = app.feed(shell.part, config)
    }
}

/** Pages with long texts or many controls hide the wallpaper. */
@Composable
private fun Opaque(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(LocalLook.current.sheet)) { content() }

/** Room to leave under the lists: the system bar, and the player when an article is being read aloud. */
@Composable
fun bottomRoom(): Dp {
    val voice by LocalApp.current.voice.state.collectAsState()
    return WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (voice != null) 100.dp else 28.dp
}

@Composable
private fun Sheets(height: Dp, runner: Runner) {
    val shell = LocalShell.current
    val look = LocalLook.current
    val top = shell.sheets.lastOrNull()
    // Still shown while it slides away.
    var last by remember { mutableStateOf<Sheet?>(null) }
    if (top != null) last = top
    AnimatedVisibility(top != null, enter = fadeIn(tween(140)), exit = fadeOut(tween(140))) {
        Box(Modifier.fillMaxSize().background(Color(0xFF05080E).copy(alpha = .5f)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Fermer") { shell.closeSheet() })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(top != null, enter = slideInVertically(tween(220)) { it }, exit = slideOutVertically(tween(180)) { it }) {
            Box(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = height * .84f).clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(look.sheet)
                    // Touches between the controls must not close the sheet.
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding().imePadding(),
            ) { last?.let { key(it) { SheetContent(it, runner) } } }
        }
    }
}

@Composable
private fun Notice() {
    val shell = LocalShell.current
    var last by remember { mutableStateOf<Shell.Message?>(null) }
    shell.message?.let { last = it }
    AnimatedVisibility(shell.message != null, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 18.dp), enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier.background(Color(0xFFF4F6F8), RoundedCornerShape(10.dp)).heightIn(min = 44.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val ink = Color(0xFF16202B)
            Text(last?.text.orEmpty(), Modifier.weight(1f, fill = false).padding(vertical = 11.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.label, color = ink)
            last?.undo?.let { undo ->
                Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { shell.hush(); undo() }, Alignment.Center) {
                    Text("Annuler", style = Type.label.copy(textDecoration = TextDecoration.Underline), color = ink)
                }
            }
        }
    }
}

/** The article being read aloud. */
@Composable
private fun Player() {
    val look = LocalLook.current
    val voice = LocalApp.current.voice
    val state by voice.state.collectAsState()
    val now = state ?: return
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp).widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(look.sheet).background(look.card)
            .border(1.dp, look.rule, RoundedCornerShape(12.dp)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        GlyphButton(if (now.playing) R.drawable.g_pause else R.drawable.g_play, if (now.playing) "Mettre en pause" else "Reprendre") { voice.toggle() }
        Column(Modifier.weight(1f)) {
            Text(now.title, style = Type.small.copy(fontWeight = FontWeight(600)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (now.playing) "Écoute en cours" else "En pause", style = Type.caption, color = look.dim)
        }
        Box(Modifier.size(52.dp, 44.dp).clip(RoundedCornerShape(22.dp)).clickable(onClickLabel = "Changer la vitesse", role = Role.Button) { voice.faster() }, Alignment.Center) {
            Text(now.speed.toString().removeSuffix(".0").replace('.', ',') + "×", style = Type.label)
        }
        GlyphButton(R.drawable.g_x, "Arrêter l’écoute") { voice.stop() }
    }
}
