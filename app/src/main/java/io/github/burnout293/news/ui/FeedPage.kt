package io.github.burnout293.news.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.R
import io.github.burnout293.news.ai.Summary
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Entry
import io.github.burnout293.news.feed.NewsRepository
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Selection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SIDES = 18.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedPage(runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val look = LocalLook.current
    val config = LocalConfig.current
    val news by app.news.state.collectAsState()
    val online by app.online.collectAsState()
    val offline by app.offline.state.collectAsState()
    val summary by app.summary.collectAsState()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var pulled by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = SIDES, end = 7.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Actualités", Modifier.weight(1f).semantics { heading() }, style = Type.title)
            GlyphButton(R.drawable.g_search, "Rechercher") { shell.go(Screen.Search) }
            GlyphButton(R.drawable.g_bookmark, "Articles enregistrés") { shell.go(Screen.Saved) }
            GlyphButton(R.drawable.g_settings, "Réglages") { shell.go(Screen.Settings) }
        }
        val parts = listOf(Scope.All to "Tout") + config.followed.map { Scope.Subject(it) to "#$it" } + config.themes.map { Scope.Of(it) to it.label }
        // A theme can be taken away while it is on screen.
        LaunchedEffect(parts) { if (parts.none { it.first == shell.part }) shell.part = Scope.All }
        LazyRow(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), contentPadding = PaddingValues(horizontal = SIDES), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(parts, key = { it.second }) { (part, name) ->
                Chip(name, shell.part == part) {
                    shell.part = part
                    scope.launch { list.scrollToItem(0) }
                }
            }
        }
        if (!online) Row(
            Modifier.padding(start = SIDES, end = SIDES, bottom = 10.dp).fillMaxWidth().background(look.card, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Glyph(R.drawable.g_cloud_off, null)
            val n = offline.ready.size
            Text("Hors connexion. " + if (n > 1) "$n articles sont prêts à lire." else if (n == 1) "1 article est prêt à lire." else "Aucun article téléchargé.", style = Type.small)
        }
        PullToRefreshBox(
            isRefreshing = pulled,
            onRefresh = {
                scope.launch {
                    pulled = true
                    if (!app.news.refresh(force = true)) shell.say(if (online) "Aucune source ne répond. Réessaie plus tard." else "Pas de connexion")
                    pulled = false
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            val entries = shell.entries
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = SIDES, end = SIDES, bottom = bottomRoom())) {
                // Always there: the list stays at the very top when newer articles arrive.
                item("top") {
                    if (config.ai != null && shell.part == Scope.All && (online || summary != null)) SummaryCard(summary, runner)
                    else Box(Modifier.fillMaxWidth().height(1.dp))
                }
                if (entries.isNullOrEmpty()) item("empty") {
                    if (entries == null || (news.loading && news.articles.isEmpty())) Box(Modifier.fillMaxWidth().padding(top = 60.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), Color.White, 2.dp) }
                    else Hint(
                        when {
                            news.articles.isEmpty() && !online -> "Connecte-toi une première fois pour recevoir tes actualités."
                            news.failed && news.articles.isEmpty() -> "Aucune source ne répond pour le moment. Tire la page vers le bas pour réessayer."
                            shell.part == Scope.Of(Theme.LOCAL) && config.region == null -> "Choisis ta région dans les réglages, partie Sources, pour lire ton actualité locale."
                            else -> "Aucun article ici pour le moment. Vérifie tes sources et tes tags masqués dans les réglages."
                        },
                        Modifier.padding(vertical = 12.dp),
                    )
                } else stories(entries, runner, headline = true)
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: Summary?, runner: Runner) {
    val shell = LocalShell.current
    val name = LocalConfig.current.ai?.label.orEmpty()
    Column(
        Modifier.padding(top = 2.dp, bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalLook.current.card)
            .clickable(role = Role.Button) { if (summary == null) runner.summarize() else shell.go(Screen.Digest()) }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(R.drawable.g_sparkles, null, size = 18.dp, tint = LocalLook.current.dim)
            Hint(if (summary == null) name else "Résumé par ${summary.by}, ${ago(summary.at, shell.now)}")
        }
        if (summary != null) Text(summary.intro, Modifier.padding(top = 8.dp), style = Type.body, maxLines = 5, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (shell.summarizing) CircularProgressIndicator(Modifier.size(16.dp), Color.White, 2.dp)
            Text(if (shell.summarizing) "Ton IA lit les articles…" else if (summary == null) "Résumer mon fil" else "Lire le résumé", style = if (shell.summarizing) Type.small else LINK)
        }
    }
}

@Composable
fun SearchPage(runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val config = LocalConfig.current
    val news by app.news.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val found by produceState(emptyList<Entry>(), query, news.articles, config) {
        delay(120) // Lets fast typing go by.
        value = withContext(Dispatchers.Default) { Selection.search(NewsRepository.shown(news.articles, config), config, query).map { Entry(it) } }
    }
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = SIDES, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            GlyphButton(R.drawable.g_arrow_left, "Retour") { shell.back() }
            Box(Modifier.weight(1f)) {
                Field(
                    query, { query = it }, "Mot, tag ou média", Modifier.focusRequester(focus), R.drawable.g_search,
                    KeyboardOptions(imeAction = ImeAction.Search), KeyboardActions(onSearch = { keyboard?.hide() }),
                ) { if (query.isNotEmpty()) GlyphButton(R.drawable.g_x, "Effacer") { query = "" } }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = SIDES, end = SIDES, bottom = bottomRoom())) {
            item("count") {
                Hint(
                    if (query.isBlank()) "Cherche dans tous les articles de tes sources."
                    else "${found.size} ${if (found.size > 1) "articles" else "article"} pour « ${query.trim()} »",
                    Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
            }
            stories(found, runner, headline = false)
        }
    }
}

@Composable
fun SavedPage(runner: Runner) {
    val saved by LocalApp.current.store.saved.collectAsState()
    val shell = LocalShell.current
    Column(Modifier.fillMaxSize()) {
        TopBar("Enregistrés") { shell.back() }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = SIDES, end = SIDES, top = 6.dp, bottom = bottomRoom())) {
            if (saved.isEmpty()) item("empty") { Hint("Rien pour le moment. Touche les trois points d’un article, puis « Enregistrer ».") }
            stories(saved.map { Entry(it) }, runner, headline = false)
        }
    }
}

@Composable
fun DigestPage(titles: Boolean, runner: Runner) {
    val app = LocalApp.current
    val now by (if (titles) app.titles else app.summary).collectAsState()
    DigestList(titles, now, runner)
}

@Composable
private fun DigestList(titles: Boolean, now: Summary?, runner: Runner) {
    val shell = LocalShell.current
    Column(Modifier.fillMaxSize()) {
        TopBar("Résumé") { shell.back() }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = SIDES, end = SIDES, bottom = bottomRoom())) {
            if (now == null) item("none") { Hint("Aucun résumé pour le moment.", Modifier.padding(vertical = 8.dp)) }
            else {
                item("by") {
                    if (titles) Hint("Les titres principaux de ton fil, relevés ${ago(now.at, shell.now)}.", Modifier.padding(top = 4.dp, bottom = 16.dp))
                    else Hint(
                        "Écrit par ${now.by} ${ago(now.at, shell.now)}. Une IA peut se tromper" + if (now.points.any { it.articles.isNotEmpty() }) " : les articles utilisés sont sous chaque point." else ".",
                        Modifier.padding(top = 4.dp, bottom = 16.dp),
                    )
                }
                if (now.intro.isNotEmpty()) item("intro") { Text(now.intro, Modifier.padding(bottom = 18.dp), style = Type.body) }
                itemsIndexed(now.points) { _, point ->
                    Section(point.name.ifBlank { "À retenir" }) {
                        if (!titles && point.text.isNotEmpty()) Text(point.text, Modifier.padding(bottom = 6.dp), style = Type.body)
                        point.articles.forEach { article ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { runner.open(article) }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Glyph(R.drawable.g_newspaper, null, size = 18.dp)
                                Text(article.title, style = Type.small.copy(textDecoration = TextDecoration.Underline))
                            }
                        }
                        if (titles && point.text.isNotEmpty()) Text(point.text, Modifier.padding(bottom = 6.dp), style = Type.small)
                    }
                }
            }
            item("again") {
                if (titles) MainButton(if (shell.summarizing) "Lecture des sources…" else "Relever les titres", true, busy = shell.summarizing) { runner.gather() }
                else MainButton(if (shell.summarizing) "Ton IA lit les articles…" else if (now == null) "Résumer mon fil" else "Refaire le résumé", true, busy = shell.summarizing) { runner.summarize() }
            }
        }
    }
}
