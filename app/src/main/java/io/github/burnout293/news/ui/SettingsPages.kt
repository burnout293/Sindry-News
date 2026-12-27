package io.github.burnout293.news.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.BuildConfig
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.data.LookStyle
import io.github.burnout293.news.data.Opening
import io.github.burnout293.news.data.Order
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.data.TextSize
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.data.showing
import io.github.burnout293.news.feed.Tags
import io.github.burnout293.news.link.Hub
import io.github.burnout293.news.system.Channel
import io.github.burnout293.news.system.Notices

/** Where the tile and its notifications lead. */
const val OFFLINE = "Lecture hors connexion"
private const val HOME = "https://github.com/burnout293/Sindry-News"

/** One page of the settings. What it holds is also listed in [SETTINGS], for the search. */
@Composable
fun RubricPage(rubric: Rubric, activity: MainActivity, runner: Runner) = SettingsFrame(rubric.label) {
    when (rubric) {
        Rubric.FEED -> FeedSettings(runner)
        Rubric.TASTE -> TasteSettings(runner)
        Rubric.READING -> ReadingSettings(runner)
        Rubric.NOTICES -> NoticeSettings(activity, runner)
        Rubric.AI -> AiSettings(runner)
        Rubric.LOOK -> LookSettings(activity, runner)
        Rubric.TILE -> TileSettings(activity)
        Rubric.UPDATES -> UpdateSettings(activity, runner)
        Rubric.BACKUP -> BackupSettings(runner)
        Rubric.ABOUT -> AboutSettings(runner)
    }
}

@Composable
private fun FeedSettings(runner: Runner) {
    val shell = LocalShell.current
    val config = LocalConfig.current
    Section("Thèmes", "Ceux que tu vois en haut du fil et dans le launcher.", first = true) {
        Flow {
            Theme.entries.forEach { theme ->
                val on = theme !in config.hiddenThemes
                Chip(theme.label, on, Role.Checkbox) { runner.edit { it.showing(theme, !on) } }
            }
        }
    }
    Section("Sources") {
        PillButton("Choisir mes sources", glyph = R.drawable.g_globe) { shell.go(Screen.Sources) }
        Box(Modifier.height(8.dp))
        ValueLine("Actualité locale", config.region ?: "Choisir ma région") { shell.show(Sheet.Region) }
    }
    Section("Ordre du fil", "Un tag mis en avant remonte un peu, même dans l’ordre des plus récents.") {
        Choices(Order.entries.map { it to it.label }, config.order) { order -> runner.edit { it.copy(order = order) } }
        Box(Modifier.height(8.dp))
        SwitchLine("Regrouper la même information", config.group) { on -> runner.edit { it.copy(group = on) } }
    }
    Section("Articles lus") { Choices(ReadStyle.entries.map { it to it.label }, config.reads) { reads -> runner.edit { it.copy(reads = reads) } } }
}

@Composable
private fun TasteSettings(runner: Runner) {
    val config = LocalConfig.current
    Section("Sujets suivis", "Chacun a sa puce en haut du fil.", first = true) {
        Removables(config.followed, "Aucun. Touche les trois points d’un article, puis « Suivre un sujet ».", { it }, runner::unfollow)
    }
    Section("Tags mis en avant") {
        Removables(config.boosted, "Aucun. Touche les trois points d’un article, puis « Plus d’articles comme celui-ci ».", { it }) { tag -> runner.edit { it.copy(boosted = it.boosted - tag) } }
    }
    Section("Tags masqués") {
        Removables(config.muted, "Aucun. Touche les trois points d’un article, puis « Moins d’articles comme celui-ci ».", { it }) { tag -> runner.edit { it.copy(muted = it.muted - tag) } }
    }
    Section("Mots bloqués", "Un article dont le titre contient un de ces mots n’apparaît plus.") {
        var word by rememberSaveable { mutableStateOf("") }
        fun add() {
            val new = word.trim()
            if (Tags.plain(new).isNotEmpty()) runner.edit { it.copy(words = (it.words + new).distinctBy(Tags::plain)) }
            word = ""
        }
        Field(word, { word = it }, "Ajouter un mot", options = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions(onDone = { add() })) {
            GlyphButton(R.drawable.g_plus, "Bloquer ce mot", onClick = ::add)
        }
        Box(Modifier.height(10.dp))
        Removables(config.words, "Aucun mot bloqué.", { it }) { blocked -> runner.edit { it.copy(words = it.words - blocked) } }
    }
    Section("Sources bloquées") {
        Removables(config.blocked, "Aucune source bloquée.", { it }) { name -> runner.edit { it.copy(blocked = it.blocked - name) } }
    }
}

@Composable
private fun ReadingSettings(runner: Runner) {
    val shell = LocalShell.current
    val config = LocalConfig.current
    val offline by LocalApp.current.offline.state.collectAsState()
    Section("Ouvrir un article", first = true) { Choices(Opening.entries.map { it to it.label }, config.opening) { opening -> runner.edit { it.copy(opening = opening) } } }
    Section(OFFLINE, "Les articles se téléchargent en arrière-plan, texte et images. Tes articles enregistrés sont toujours gardés.") {
        SwitchLine("Télécharger les articles", config.offline) { on -> runner.edit { it.copy(offline = on) } }
        if (config.offline) {
            Hint("Connexion utilisée", Modifier.padding(vertical = 8.dp))
            Choices(listOf(false to "Wi-Fi seulement", true to "Wi-Fi et mobile"), config.offlineOnMobile) { mobile -> runner.edit { it.copy(offlineOnMobile = mobile) } }
            Hint("Articles gardés", Modifier.padding(top = 14.dp, bottom = 8.dp))
            Choices(listOf(50, 100, 200).map { it to "$it derniers" }, config.offlineCount) { count -> runner.edit { it.copy(offlineCount = count) } }
            Hint(
                when {
                    offline.running -> "Téléchargement en cours…"
                    offline.ready.isEmpty() -> "Aucun article téléchargé"
                    else -> "${offline.ready.size} ${if (offline.ready.size > 1) "articles prêts" else "article prêt"}" + if (offline.at > 0) ", dernier téléchargement ${ago(offline.at, shell.now)}" else ""
                },
                Modifier.padding(top = 14.dp, bottom = 10.dp),
            )
            if (!offline.running) offline.problem?.let { Text("Au dernier téléchargement : $it", Modifier.padding(bottom = 10.dp), style = Type.body) }
            Flow {
                PillButton("Télécharger maintenant", glyph = R.drawable.g_download) { if (!offline.running) runner.downloadNow() }
                PillButton("Vider", glyph = R.drawable.g_trash_2, onClick = runner::clearDownloads)
            }
        }
    }
}

@Composable
private fun NoticeSettings(activity: MainActivity, runner: Runner) {
    val shell = LocalShell.current
    val config = LocalConfig.current
    val returns by activity.returns.collectAsState()
    val canNotify = remember(returns) { Notices.allowed(activity) }
    Section("Notifications", "Choisis ce qui a le droit de te déranger, et quand.", first = true) {
        val on = Channel.on(config)
        Text(if (on.isEmpty()) "Aucune n’est active." else "Actives : " + on.joinToString(", ") { it.label.replaceFirstChar(Char::lowercase) } + ".", Modifier.padding(bottom = 10.dp), style = Type.body)
        if (on.isNotEmpty() && !canNotify) Text("Android les bloque : tu ne recevras rien.", Modifier.padding(bottom = 10.dp), style = Type.body)
        PillButton("Régler mes notifications", glyph = R.drawable.g_settings) { shell.go(Screen.Notices) }
    }
    Section("Horaires calmes", "À ces moments, le thème disparaît de « Tout » et du launcher. Sa puce reste accessible.") {
        Removables(config.calm, "Aucun horaire.", { it.label }) { calm -> runner.edit { it.copy(calm = it.calm - calm) } }
        PillButton("Ajouter un horaire", Modifier.padding(top = 10.dp), R.drawable.g_plus) { shell.show(Sheet.NewCalm()) }
    }
}

@Composable
private fun AiSettings(runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val config = LocalConfig.current
    Section("Mon IA", "Facultatif. Ton IA résume ton fil, avec ta propre clé.", first = true) {
        Removables(listOfNotNull(config.ai), "Aucune IA pour le moment.", { "${it.label}, ${it.model}" }) {
            app.forgetAi()
            shell.say("IA et clé supprimées du téléphone")
        }
        Box(Modifier.height(10.dp))
        Flow {
            PillButton(if (config.ai == null) "Ajouter mon IA" else "Changer d’IA", glyph = R.drawable.g_sparkles) { shell.go(Screen.MyAi) }
            PillButton("Envoyer mes actus à une appli", glyph = R.drawable.g_share_2, onClick = runner::shareFeed)
        }
        Hint("Sans clé, tu peux envoyer tes titres et leurs liens à l’appli de ton IA. Le résumé s’affiche alors chez elle.", Modifier.padding(top = 10.dp))
    }
    Section("Avec ton IA") {
        Points(
            listOf(
                "Un résumé de ton fil en haut de l’accueil, quand tu le demandes",
                "Le même résumé dans la notification du matin, si tu choisis « Résumé de l’IA »",
                "Les articles utilisés, sous chaque point du résumé",
            ),
        )
    }
    Section("Ce qui quitte ton téléphone") {
        Text(
            "Le titre, le résumé, le média et le thème de 40 articles au plus, envoyés au fournisseur de ton IA avec ta clé. Il peut te facturer chaque demande. Sans IA ajoutée, rien ne lui est envoyé.",
            style = Type.body,
        )
        Hint("Ta clé reste chiffrée sur le téléphone, hors de la sauvegarde.", Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun LookSettings(activity: MainActivity, runner: Runner) {
    val config = LocalConfig.current
    val look = LocalLook.current
    val accent by LocalApp.current.wallpaper.accent.collectAsState()
    val canBlur by activity.canBlur.collectAsState()
    val shared by LocalApp.current.shared.collectAsState()
    if (shared != null) Section(Rubric.LOOK.label, first = true) {
        Text("Sindry Core choisit l’apparence de tes applis : ${shared?.style?.label}.", Modifier.padding(bottom = 10.dp), style = Type.body)
        PillButton("Ouvrir Sindry Core", onClick = runner::openCore)
        Hint("Ton choix pour Sindry News, ${config.style.label}, est gardé. Il reviendra si tu arrêtes l’apparence commune.", Modifier.padding(top = 10.dp))
    } else Section(Rubric.LOOK.label, first = true) {
        Row(Modifier.padding(top = 4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LookStyle.entries.forEach { style ->
                val on = style == config.style
                Column(Modifier.weight(1f).selectable(on, role = Role.RadioButton) { runner.edit { it.copy(style = style) } }, horizontalAlignment = Alignment.CenterHorizontally) {
                    FeedPreview(style, accent, canBlur, on)
                    Text(style.label, Modifier.padding(vertical = 8.dp), style = if (on) Type.small.copy(fontWeight = FontWeight(600)) else Type.small, textAlign = TextAlign.Center)
                }
            }
        }
        Hint(
            when (config.style) {
                LookStyle.GLASS -> if (canBlur) "Ton fond d’écran, flouté et assombri, derrière le fil. Les textes longs et les réglages restent sur un fond uni." else "Ton fond d’écran, assombri, derrière le fil. Ton téléphone ne le floute pas en ce moment."
                LookStyle.INK -> "Un bleu nuit uni. Tes choix ressortent en jaune."
                LookStyle.WALLPAPER -> if (accent != null) "Des teintes tirées de ton fond d’écran. Elles changent avec lui." else "Des teintes tirées de ton fond d’écran. Ton téléphone n’en donne pas la couleur : l’appli reste dans les bleus."
            },
            Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    Section("Taille du texte", "En mode lecture, dans les articles. Le même réglage se trouve en haut de chaque article.") {
        Choices(TextSize.entries.map { it to it.label }, config.textSize) { size -> runner.edit { it.copy(textSize = size) } }
        Text(
            "Voici la taille du texte quand tu lis un article en mode lecture.",
            Modifier.padding(top = 14.dp).fillMaxWidth().background(look.card, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 14.dp), style = reading(config.textSize),
        )
    }
}

@Composable
private fun TileSettings(activity: MainActivity) {
    val tiles = LocalApp.current.tiles
    val added by tiles.added.collectAsState()
    var manual by remember { mutableStateOf(Build.VERSION.SDK_INT < 33) }
    Section(Rubric.TILE.label, "« Télécharger les actus » se place dans le volet d’Android, à côté du Wi-Fi.", first = true) {
        ShadePreview(added)
        if (added) Text("Elle est dans ton volet.", Modifier.padding(top = 14.dp), style = Type.body)
        else {
            Hint("En pointillé : pas encore dans ton volet.", Modifier.padding(top = 14.dp, bottom = 10.dp))
            if (manual) Text("Ouvre le volet d’Android en entier et touche le crayon. Fais ensuite glisser la tuile « Télécharger les actus » parmi les autres.", style = Type.body)
            else if (Build.VERSION.SDK_INT >= 33) PillButton("Ajouter la tuile", glyph = R.drawable.g_plus) { tiles.ask(activity) { there -> if (there) tiles.mark(true) else manual = true } }
        }
    }
    Section("Ce qu’elle fait") {
        Points(
            listOf(
                "Un appui télécharge les derniers articles, pour les lire sans réseau",
                "Sans réseau, un appui ouvre les réglages de connexion d’Android",
                "Elle ouvre « Lecture hors connexion » si tu y as coupé les téléchargements, ou pas autorisé les données mobiles",
                "Un appui long ouvre toujours « Lecture hors connexion »",
            ),
        )
    }
}

@Composable
private fun BackupSettings(runner: Runner) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(runner::export) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(runner::restore) }
    Section(Rubric.BACKUP.label, "Un seul fichier, à garder où tu veux ou à remettre sur un autre téléphone. Restaurer remplace tes réglages actuels.", first = true) {
        Flow {
            PillButton("Exporter", glyph = R.drawable.g_download) { export.launch("sindry-news.json") }
            PillButton("Restaurer", glyph = R.drawable.g_upload) { restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
    }
    Section("Dans le fichier") {
        Points(
            listOf("Tes sources, ta région et tes thèmes", "Tes sujets suivis, tes tags, tes mots et tes médias bloqués", "Tes horaires calmes, tes notifications, ta lecture et ton apparence"),
            listOf("Ton IA et sa clé", "Tes articles enregistrés, lus ou téléchargés", "Ton choix pour les mises à jour"),
        )
    }
}

@Composable
private fun AboutSettings(runner: Runner) {
    val packages = LocalContext.current.packageManager
    val core = remember { packages.getLaunchIntentForPackage(Hub.CORE) != null }
    fun open(page: String) = runner.browse(HOME + page)
    Section(Rubric.ABOUT.label, first = true) {
        Row(Modifier.padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AppIcon()
            Column(Modifier.weight(1f)) {
                Text("Sindry News", style = Type.heading)
                Hint("Version ${BuildConfig.VERSION_NAME}")
            }
        }
        ActionLine(R.drawable.g_globe, "Page sur GitHub", "Code, versions et nouveautés") { open("") }
    }
    Section("Vie privée") {
        Points(
            listOf(
                "Aucun compte, aucune publicité",
                "Tes choix restent sur ton téléphone",
                "Seul Sindry Launcher peut lire ton fil",
                "Si tu ajoutes ton IA, les articles à résumer sont envoyés à son fournisseur",
            ) + if (core) listOf("Sindry Core peut lire et remettre tes réglages, sans ta clé d’IA") else emptyList(),
        )
    }
    Section("Composants et licences", "Ce qui fait marcher l’appli. Les articles appartiennent à leurs médias.") {
        ActionLine(R.drawable.g_info, "AndroidX et Kotlin", "Licence Apache 2.0") { runner.browse("https://www.apache.org/licenses/LICENSE-2.0") }
        ActionLine(R.drawable.g_info, "jsoup, lecture des pages", "Licence MIT") { open("/blob/main/licences/jsoup-MIT.txt") }
        ActionLine(R.drawable.g_info, "Lucide, icônes", "Licence ISC") { open("/blob/main/licences/Lucide-ISC.txt") }
        ActionLine(R.drawable.g_info, "Archivo, police", "Licence OFL 1.1") { open("/blob/main/licences/Archivo-OFL.txt") }
    }
}
