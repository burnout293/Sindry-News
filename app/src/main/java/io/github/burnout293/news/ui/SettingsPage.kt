package io.github.burnout293.news.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.BuildConfig
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.system.Channel
import io.github.burnout293.news.system.Notices
import kotlinx.coroutines.delay

/** The pages of the settings, in their order. The [common] ones are the same in every Sindry app. */
enum class Rubric(val label: String, @param:DrawableRes val glyph: Int, val common: Boolean = false) {
    FEED("Mon fil", R.drawable.g_newspaper),
    TASTE("Goûts et filtres", R.drawable.g_thumbs_up),
    READING("Lecture", R.drawable.g_book_open),
    NOTICES("Notifications et calme", R.drawable.g_bell),
    AI("Mon IA", R.drawable.g_sparkles),
    LOOK("Apparence", R.drawable.g_palette, true),
    TILE("Tuile rapide", R.drawable.g_layout_grid, true),
    UPDATES("Mises à jour", R.drawable.g_refresh_cw, true),
    BACKUP("Sauvegarde", R.drawable.g_upload, true),
    ABOUT("À propos", R.drawable.g_info, true),
}

private fun many(n: Int, one: String, more: String) = if (n > 1) "$n $more" else "$n $one"

private fun low(text: String) = text.replaceFirstChar(Char::lowercase)

/** Where a page stands, in a few words. */
@Composable
private fun state(rubric: Rubric, activity: MainActivity): String {
    val app = LocalApp.current
    val config = LocalConfig.current
    return when (rubric) {
        Rubric.FEED -> many(config.themes.size, "thème", "thèmes") + ", " + low(config.order.label)
        Rubric.TASTE -> listOfNotNull(
            config.followed.size.takeIf { it > 0 }?.let { many(it, "sujet suivi", "sujets suivis") },
            (config.boosted.size + config.muted.size).takeIf { it > 0 }?.let { many(it, "tag", "tags") },
            config.words.size.takeIf { it > 0 }?.let { many(it, "mot bloqué", "mots bloqués") },
            config.blocked.size.takeIf { it > 0 }?.let { many(it, "source bloquée", "sources bloquées") },
        ).joinToString(", ").ifEmpty { "Rien pour le moment" }
        Rubric.READING -> config.opening.label + if (config.offline) ", ${config.offlineCount} articles hors connexion" else ", en ligne seulement"
        Rubric.NOTICES -> {
            val returns by activity.returns.collectAsState()
            val allowed = remember(returns) { Notices.allowed(activity) }
            val on = Channel.on(config)
            when {
                on.isEmpty() -> "Aucune notification"
                !allowed -> "Bloquées par Android"
                on.size == 1 -> on[0].label
                else -> "${on.size} notifications actives"
            } + if (config.calm.isEmpty()) "" else ", " + many(config.calm.size, "horaire calme", "horaires calmes")
        }
        Rubric.AI -> config.ai?.let { "${it.label}, ${it.model}" } ?: "Aucune pour le moment"
        Rubric.LOOK -> {
            val shared by app.shared.collectAsState()
            (if (shared != null) "Choisie dans Sindry Core" else config.style.label) + ", texte " + low(config.textSize.label)
        }
        Rubric.TILE -> {
            val added by app.tiles.added.collectAsState()
            if (added) "Dans ton volet" else "Pas encore dans ton volet"
        }
        Rubric.UPDATES -> {
            val now by app.updates.state.collectAsState()
            if (now.relayed) "Par Sindry Core, version ${BuildConfig.VERSION_NAME}"
            else now.found?.let { "La version ${it.version} est disponible" } ?: "${now.mode.label}, version ${BuildConfig.VERSION_NAME}"
        }
        Rubric.BACKUP -> "Exporter ou restaurer"
        Rubric.ABOUT -> "Sindry News ${BuildConfig.VERSION_NAME}"
    }
}

/** The bar, the search and the room of a page of the settings. */
@Composable
fun SettingsFrame(title: String, search: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val shell = LocalShell.current
    val scroll = rememberScrollState()
    LaunchedEffect(shell.spot) {
        delay(2_000) // A section that is not there today must not be looked for later.
        shell.spot = null
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(title, { if (search) GlyphButton(R.drawable.g_search, SEARCH) { shell.go(Screen.Find) } }) { shell.back() }
        CompositionLocalProvider(LocalFrame provides remember(title, scroll) { Frame(title, scroll) }) {
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll).padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = bottomRoom()), content = content)
        }
    }
}

/** The list of the pages. */
@Composable
fun SettingsPage(activity: MainActivity) = SettingsFrame("Réglages", search = false) {
    val shell = LocalShell.current
    val look = LocalLook.current
    Row(
        Modifier.padding(bottom = 10.dp).fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape).background(look.card).clickable(role = Role.Button) { shell.go(Screen.Find) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Glyph(R.drawable.g_search, null, size = 20.dp)
        Text(SEARCH, style = Type.body, color = look.dim)
    }
    Rubrics(activity)
}

@Composable
fun Rubrics(activity: MainActivity) {
    val shell = LocalShell.current
    Rubric.entries.forEachIndexed { i, rubric ->
        val top = i == 0 || rubric.common != Rubric.entries[i - 1].common
        if (top && rubric.common) Hint("L’appli", Modifier.padding(top = 26.dp, bottom = 8.dp).semantics { heading() })
        RubricLine(rubric, rubric.label, state(rubric, activity), line = !top, chevron = true) { shell.settings(rubric) }
    }
}

@Composable
fun RubricLine(rubric: Rubric, name: String, detail: String, line: Boolean, chevron: Boolean = false, onClick: () -> Unit) {
    val look = LocalLook.current
    if (line) HorizontalDivider(color = look.rule)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Glyph(rubric.glyph, null)
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.strong)
            Hint(detail)
        }
        if (chevron) Glyph(R.drawable.g_chevron_down, null, Modifier.rotate(-90f), 20.dp, look.dim)
    }
}
