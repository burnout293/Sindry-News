package io.github.burnout293.news.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.Calm
import io.github.burnout293.news.data.DAYS
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.data.clock
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Entry
import io.github.burnout293.news.feed.Source
import io.github.burnout293.news.feed.Tags

@Composable
fun SheetContent(sheet: Sheet, runner: Runner) = Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 18.dp)) {
    when (sheet) {
        is Sheet.Menu -> MenuSheet(sheet.article, runner)
        is Sheet.Tags -> TagsSheet(sheet, runner)
        is Sheet.Also -> AlsoSheet(sheet.entry, runner)
        is Sheet.Short -> ShortSheet(sheet.article, runner)
        is Sheet.Move -> MoveSheet(sheet.source, runner)
        Sheet.Region -> RegionSheet(runner)
        is Sheet.Pick -> PickSheet(sheet.title, sheet.options, sheet.chosen, sheet.pick)
        is Sheet.Hour -> HourSheet(sheet)
        is Sheet.NewCalm -> CalmSheet(sheet, runner)
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.semantics { heading() }, style = Type.heading)

@Composable
private fun info(article: Article) = "${article.theme.label}, ${article.source}, ${ago(article.time, LocalShell.current.now)}"

@Composable
private fun MenuSheet(article: Article, runner: Runner) {
    val shell = LocalShell.current
    val saved by LocalApp.current.store.saved.collectAsState()
    val isSaved = saved.any { it.link == article.link }
    Heading(article.title)
    Hint(info(article), Modifier.padding(top = 4.dp, bottom = 10.dp))
    ActionLine(if (isSaved) R.drawable.g_bookmark_full else R.drawable.g_bookmark, if (isSaved) "Retirer des enregistrés" else "Enregistrer") {
        shell.closeSheet()
        runner.toggleSaved(article)
    }
    ActionLine(R.drawable.g_share_2, "Partager") {
        shell.closeSheet()
        runner.share(article)
    }
    ActionLine(R.drawable.g_globe, "Ouvrir dans le navigateur") {
        shell.closeSheet()
        runner.browse(article.link)
    }
    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = LocalLook.current.rule)
    ActionLine(R.drawable.g_thumbs_up, "Plus d’articles comme celui-ci", "Choisir les tags à mettre en avant") { shell.show(Sheet.Tags(article, TagUse.MORE)) }
    ActionLine(R.drawable.g_thumbs_down, "Moins d’articles comme celui-ci", "Choisir les tags à masquer") { shell.show(Sheet.Tags(article, TagUse.LESS)) }
    ActionLine(R.drawable.g_hash, "Suivre un sujet", "Lui donner sa puce en haut du fil") { shell.show(Sheet.Tags(article, TagUse.FOLLOW)) }
    ActionLine(R.drawable.g_ban, "Bloquer ${article.source}", "Plus aucun article de ce média") { runner.block(article) }
}

@Composable
private fun TagsSheet(sheet: Sheet.Tags, runner: Runner) {
    val shell = LocalShell.current
    val tags = remember { Tags.of(sheet.article) }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    val n = picked.size
    Heading(when (sheet.use) { TagUse.MORE -> "Plus d’articles comme celui-ci"; TagUse.LESS -> "Moins d’articles comme celui-ci"; TagUse.FOLLOW -> "Suivre un sujet" })
    Hint(
        when (sheet.use) {
            TagUse.MORE -> "Touche les tags que tu veux voir plus souvent."
            TagUse.LESS -> "Touche les tags que tu ne veux plus voir."
            TagUse.FOLLOW -> "Chaque tag choisi aura sa puce en haut du fil."
        },
        Modifier.padding(top = 4.dp, bottom = 14.dp),
    )
    if (tags.isEmpty()) Hint("Cet article n’a pas de tag. Tu peux bloquer un mot dans les réglages.")
    Flow { tags.forEach { tag -> Chip(tag, tag in picked, Role.Checkbox) { picked = if (tag in picked) picked - tag else picked + tag } } }
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton("Retour") { shell.closeSheet() }
        val what = if (n > 1) "tags" else "tag"
        MainButton(
            when {
                n == 0 -> "Choisis au moins un tag"
                sheet.use == TagUse.FOLLOW -> "Suivre $n ${if (n > 1) "sujets" else "sujet"}"
                sheet.use == TagUse.LESS -> "Masquer $n $what"
                else -> "Mettre en avant $n $what"
            },
            n > 0, Modifier.weight(1f),
        ) { runner.use(picked, sheet.use) }
    }
}

@Composable
private fun AlsoSheet(entry: Entry, runner: Runner) {
    val shell = LocalShell.current
    Heading("La même information ailleurs")
    Hint(entry.article.title, Modifier.padding(top = 4.dp, bottom = 8.dp))
    entry.also.forEach { article ->
        HorizontalDivider(color = LocalLook.current.rule)
        Column(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button) {
                shell.closeSheet()
                runner.open(article)
            }.padding(vertical = 10.dp),
        ) {
            Text(article.title, style = Type.strong)
            Hint("${article.source}, ${ago(article.time, shell.now)}")
        }
    }
}

@Composable
private fun ShortSheet(article: Article, runner: Runner) {
    article.image?.let { Picture(it, 1200, Modifier.padding(bottom = 14.dp).fillMaxWidth().aspectRatio(16f / 9f)) }
    Heading(article.title)
    Hint(info(article), Modifier.padding(top = 4.dp, bottom = 10.dp))
    Text(article.summary.ifEmpty { "Ce média ne donne pas de résumé." }, Modifier.padding(bottom = 18.dp), style = Type.body)
    MainButton("Lire l’article complet", true) { runner.read(article) }
}

@Composable
private fun MoveSheet(source: Source, runner: Runner) {
    val config = LocalConfig.current
    Heading("Déplacer ${source.name}")
    Hint("Ses articles iront dans le thème choisi. Dans Généralistes, chaque article garde son propre thème.", Modifier.padding(top = 4.dp, bottom = 14.dp))
    Choices(listOf<Pair<Theme?, String>>(null to "Généralistes") + Theme.entries.map { it to it.label }, Catalog.category(source, config)) { runner.move(source, it) }
    if (config.own.any { it.id == source.id }) PillButton("Retirer ce site", Modifier.padding(top = 18.dp), R.drawable.g_trash_2) { runner.remove(source) }
}

@Composable
private fun RegionSheet(runner: Runner) {
    val none = "Aucune"
    PickSheet("Ma région", listOf(none) + Catalog.regions, LocalConfig.current.region ?: none) { runner.region(it.takeIf { it != none }) }
}

@Composable
private fun PickSheet(title: String, options: List<String>, chosen: String, pick: (String) -> Unit) {
    val shell = LocalShell.current
    Heading(title)
    Box(Modifier.height(8.dp))
    options.forEach { option ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(option == chosen, role = Role.RadioButton) {
                shell.closeSheet()
                pick(option)
            }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(option, Modifier.weight(1f), style = if (option == chosen) Type.strong else Type.body)
            if (option == chosen) Glyph(R.drawable.g_check, null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HourSheet(sheet: Sheet.Hour) {
    val shell = LocalShell.current
    val state = rememberTimePickerState(sheet.minutes / 60, sheet.minutes % 60, is24Hour = true)
    Heading(sheet.title)
    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), Alignment.Center) {
        TimeInput(state)
    }
    MainButton("Choisir cette heure", true) {
        shell.closeSheet()
        sheet.pick(state.hour * 60 + state.minute)
    }
}

@Composable
private fun CalmSheet(sheet: Sheet.NewCalm, runner: Runner) {
    val shell = LocalShell.current
    val look = LocalLook.current
    Heading("Nouvel horaire calme")
    Hint("Thème à masquer", Modifier.padding(top = 12.dp, bottom = 8.dp))
    Choices(Theme.entries.map { it to it.label }, sheet.theme) { sheet.theme = it }
    Hint("Jours", Modifier.padding(top = 16.dp, bottom = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DAYS.forEachIndexed { i, name ->
            val on = i + 1 in sheet.days
            val shape = RoundedCornerShape(22.dp)
            Box(
                Modifier.weight(1f).height(44.dp).clip(shape).then(if (on) Modifier.background(look.accent) else Modifier.border(1.dp, look.rule, shape))
                    .toggleable(on, role = Role.Checkbox) { if (on) sheet.days.remove(i + 1) else sheet.days.add(i + 1) }.semantics { contentDescription = name },
                Alignment.Center,
            ) { Text("LMMJVSD"[i].toString(), Modifier.clearAndSetSemantics {}, style = Type.small, color = if (on) look.onAccent else Color.White) }
        }
    }
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("De", style = Type.body)
        PillButton(clock(sheet.from)) { shell.show(Sheet.Hour("Début", sheet.from) { sheet.from = it }) }
        Text("à", style = Type.body)
        PillButton(clock(sheet.to)) { shell.show(Sheet.Hour("Fin", sheet.to) { sheet.to = it }) }
    }
    if (sheet.to < sheet.from) Hint("Jusqu’au lendemain matin.", Modifier.padding(top = 8.dp))
    val theme = sheet.theme
    val ready = theme != null && sheet.days.isNotEmpty()
    MainButton(if (ready) "Ajouter cet horaire" else "Choisis un thème et des jours", ready, Modifier.padding(top = 20.dp)) {
        if (theme != null) runner.edit { it.copy(calm = (it.calm + Calm(theme, sheet.days.toSet(), sheet.from, sheet.to)).distinct()) }
        shell.closeSheet()
        shell.say("Horaire ajouté")
    }
}
