package io.github.burnout293.news.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.data.LookStyle
import io.github.burnout293.news.data.Opening
import io.github.burnout293.news.data.Order
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Tags
import io.github.burnout293.news.system.Channel
import io.github.burnout293.news.update.UpdateMode

const val SEARCH = "Chercher un réglage"

/**
 * A section of the settings, for the search. [names]: the settings it holds, as they are written there.
 * [about]: what it explains, and other words one may type. [inside]: the page opened from that of [rubric].
 */
class Setting(val rubric: Rubric, val section: String, val names: List<String> = emptyList(), val about: String = "", val inside: Screen? = null)

val SETTINGS: List<Setting> = listOf(
    Setting(Rubric.FEED, "Thèmes", Theme.entries.map { it.label }, "en haut du fil, dans le launcher, catégories"),
    Setting(Rubric.FEED, "Sources", listOf("Choisir mes sources", "Actualité locale"), "médias, sites, journaux, région, ville, ajouter un site"),
    Setting(Rubric.FEED, "Ordre du fil", Order.entries.map { it.label } + "Regrouper la même information", "tri, trier, classer, doublons"),
    Setting(Rubric.FEED, "Articles lus", ReadStyle.entries.map { it.label }, "déjà lus, cacher"),
    Setting(Rubric.TASTE, "Sujets suivis", about = "suivre un sujet"),
    Setting(Rubric.TASTE, "Tags mis en avant", about = "plus d’articles comme celui-ci, préférences"),
    Setting(Rubric.TASTE, "Tags masqués", about = "moins d’articles comme celui-ci, cacher"),
    Setting(Rubric.TASTE, "Mots bloqués", listOf("Ajouter un mot"), "titre, cacher, filtrer"),
    Setting(Rubric.TASTE, "Sources bloquées", about = "médias bloqués, débloquer"),
    Setting(Rubric.READING, "Ouvrir un article", Opening.entries.map { it.label }, "site du média"),
    Setting(
        Rubric.READING, OFFLINE,
        listOf("Télécharger les articles", "Connexion utilisée", "Wi-Fi seulement", "Wi-Fi et mobile", "Articles gardés", "Télécharger maintenant", "Vider"),
        "sans réseau, données mobiles, arrière-plan, images, stockage",
    ),
    Setting(Rubric.NOTICES, "Notifications", listOf("Régler mes notifications"), "alertes, déranger"),
    Setting(Rubric.NOTICES, Channel.MORNING.label, listOf("Heure", "Contenu"), "5 titres, chaque jour", Screen.Notices),
    Setting(Rubric.NOTICES, Channel.BIG.label, about = "notification, alerte, même événement", inside = Screen.Notices),
    Setting(Rubric.NOTICES, Channel.SUBJECT.label, about = "notification, alerte, sujet que tu suis", inside = Screen.Notices),
    Setting(Rubric.NOTICES, Channel.MEDIA.label, about = "notification, alerte, chaque nouvel article", inside = Screen.Notices),
    Setting(Rubric.NOTICES, Channel.DOWNLOAD.label, about = "notification, avancement, résultat", inside = Screen.Notices),
    Setting(Rubric.NOTICES, Channel.VOICE.label, listOf("Son et vibration"), "notification, voix, lire à voix haute, sonnerie", Screen.Notices),
    Setting(Rubric.NOTICES, "Quand et combien", listOf("Heures calmes", "Au plus par jour"), "nuit, silence, limite, sans limite", Screen.Notices),
    Setting(Rubric.NOTICES, "Horaires calmes", listOf("Ajouter un horaire"), "cacher un thème à certaines heures, jours"),
    Setting(Rubric.AI, "Mon IA", listOf("Ajouter mon IA", "Envoyer mes actus à une appli"), "résumé, clé API, modèle, Claude, ChatGPT, Mistral, intelligence artificielle"),
    Setting(Rubric.AI, "Avec ton IA", about = "résumé de ton fil"),
    Setting(Rubric.AI, "Ce qui quitte ton téléphone", about = "vie privée, fournisseur, facturer, prix, clé chiffrée"),
    Setting(Rubric.LOOK, "Apparence", LookStyle.entries.map { it.label }, "style, sombre, transparent, flou, jaune, fond d’écran"),
    Setting(Rubric.LOOK, "Taille du texte", about = "police, lettres, petit, moyen, grand, mode lecture"),
    Setting(Rubric.TILE, "Tuile rapide", about = "ajouter la tuile, volet, réglages rapides, télécharger les actus"),
    Setting(Rubric.TILE, "Ce qu’elle fait", about = "appui long, sans réseau"),
    Setting(Rubric.UPDATES, "Mises à jour", UpdateMode.entries.map { it.label } + "Utiliser les données mobiles", "nouvelle version, GitHub, installer"),
    Setting(Rubric.UPDATES, "Version installée", listOf("Vérifier maintenant"), "numéro, chercher une version"),
    Setting(Rubric.UPDATES, "Nouveautés de cette version", about = "changements"),
    Setting(Rubric.BACKUP, "Sauvegarde", listOf("Exporter", "Restaurer"), "fichier, autre téléphone, réinstaller"),
    Setting(Rubric.BACKUP, "Dans le fichier", about = "ce qui est compris, clé d’IA"),
    Setting(Rubric.ABOUT, "À propos", listOf("Page sur GitHub"), "version, code"),
    Setting(Rubric.ABOUT, "Vie privée", about = "compte, publicité, données, Sindry Launcher"),
    Setting(Rubric.ABOUT, "Composants et licences", about = "AndroidX, Kotlin, jsoup, Lucide, Archivo, droits, police"),
)

/** An answer: [name] is what the search found, in the page or in [setting]. */
class Hit(val rubric: Rubric, val name: String, val setting: Setting?)

/** Pages first, then sections, settings and explanations. "wifi" finds "Wi-Fi", "gout" finds "Goûts". */
fun findSettings(query: String): List<Hit> {
    val words = simple(query).split(' ').filter { it.isNotEmpty() }.map { if (it.length > 3) it.trimEnd('s') else it }
    if (words.isEmpty()) return emptyList()
    // 0 when every word starts one of [text], 1 when one is found inside, null when one is not there.
    fun rank(text: String): Int? {
        val there = " " + simple(text)
        return if (words.any { it !in there }) null else if (words.all { " $it" in there }) 0 else 1
    }
    val hits = ArrayList<Pair<Int, Hit>>()
    Rubric.entries.forEach { rubric -> rank(rubric.label)?.let { hits += it to Hit(rubric, rubric.label, null) } }
    SETTINGS.forEach { setting ->
        val best = listOfNotNull(
            // Already found as a page.
            if (setting.section == setting.rubric.label) null else rank(setting.section)?.let { 2 + it to setting.section },
            setting.names.mapNotNull { name -> rank(name)?.let { 4 + it to name } }.minByOrNull { it.first },
            rank(setting.about)?.let { 6 + it to setting.section },
        ).minByOrNull { it.first } ?: return@forEach
        hits += best.first to Hit(setting.rubric, best.second, setting)
    }
    return hits.sortedBy { it.first }.map { it.second }.distinctBy { it.rubric to it.name }
}

private val JOINED = Regex("(?<=\\p{L})-(?=\\p{L})")

private fun simple(text: String) = Tags.plain(text.replace(JOINED, ""))

@Composable
fun FindPage(activity: MainActivity) {
    val shell = LocalShell.current
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 18.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            GlyphButton(R.drawable.g_arrow_left, "Retour") { shell.back() }
            Box(Modifier.weight(1f)) {
                Field(
                    query, { query = it }, SEARCH, Modifier.focusRequester(focus), R.drawable.g_search,
                    KeyboardOptions(imeAction = ImeAction.Search), KeyboardActions(onSearch = { keyboard?.hide() }),
                ) { if (query.isNotEmpty()) GlyphButton(R.drawable.g_x, "Effacer") { query = "" } }
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = bottomRoom())) {
            val hits = remember(query) { findSettings(query) }
            if (query.isBlank()) Rubrics(activity)
            else if (hits.isEmpty()) Hint("Aucun réglage avec ce mot. Essaie par exemple « wifi », « résumé » ou « couleurs ».", Modifier.padding(vertical = 8.dp))
            else hits.forEachIndexed { i, hit ->
                val section = hit.setting?.section
                val detail = if (section == null) "Toute la page" else listOfNotNull(hit.rubric.label, section.takeIf { it != hit.name && it != hit.rubric.label }).joinToString(", ")
                RubricLine(hit.rubric, hit.name, detail, line = i > 0) { shell.settings(hit.rubric, section, hit.setting?.inside) }
            }
        }
    }
}
