package io.github.burnout293.news.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.BuildConfig
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.data.BriefKind
import io.github.burnout293.news.data.LookStyle
import io.github.burnout293.news.data.Opening
import io.github.burnout293.news.data.Order
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.data.clock
import io.github.burnout293.news.data.showing
import io.github.burnout293.news.feed.Tags
import io.github.burnout293.news.system.Notices
import kotlinx.coroutines.launch

@Composable
fun SettingsPage(activity: MainActivity, runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val config = LocalConfig.current
    val offline by app.offline.state.collectAsState()
    val returns by activity.returns.collectAsState()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(runner::export) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(runner::restore) }
    var asked by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    val canNotify = remember(returns, asked) { Notices.allowed(activity) }

    val scroll = rememberScrollState()
    LaunchedEffect(shell.askToNotify) {
        if (!shell.askToNotify) return@LaunchedEffect
        shell.askToNotify = false
        if (!canNotify && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Réglages") { shell.back() }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(scroll).padding(start = 18.dp, end = 18.dp, bottom = bottomRoom())) {
            Section("Thèmes", "Ceux que tu vois en haut du fil et dans le launcher.") {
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
            Section("Sujets suivis", "Chacun a sa puce en haut du fil.") {
                Removables(config.followed, "Aucun. Touche les trois points d’un article, puis « Suivre un sujet ».", { it }, runner::unfollow)
            }
            Section("Ouvrir un article") { Choices(Opening.entries.map { it to it.label }, config.opening) { opening -> runner.edit { it.copy(opening = opening) } } }
            Section("Lecture hors connexion", "Les articles se téléchargent en arrière-plan, texte et images. Tes articles enregistrés sont toujours gardés.", Modifier.spot(MainActivity.OFFLINE, scroll)) {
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
            Section("Horaires calmes", "À ces moments, le thème disparaît de « Tout » et du launcher. Sa puce reste accessible.") {
                Removables(config.calm, "Aucun horaire.", { it.label }) { calm -> runner.edit { it.copy(calm = it.calm - calm) } }
                PillButton("Ajouter un horaire", Modifier.padding(top = 10.dp), R.drawable.g_plus) { shell.show(Sheet.NewCalm()) }
            }
            Section("Résumé du matin", "Une notification par jour avec les 5 titres principaux. Ton téléphone peut la retarder un peu.", Modifier.spot(MainActivity.MORNING, scroll)) {
                SwitchLine("Recevoir le résumé", config.brief) { on ->
                    runner.edit { it.copy(brief = on) }
                    if (on && !canNotify && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (config.brief) {
                    if (!canNotify) {
                        Text("Android bloque les notifications de Sindry News : tu ne recevras rien.", Modifier.padding(vertical = 6.dp), style = Type.small)
                        PillButton("Autoriser les notifications", Modifier.padding(bottom = 8.dp)) {
                            runner.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName), "Réglage introuvable sur ce téléphone")
                        }
                    }
                    ValueLine("Heure", clock(config.briefAt)) { shell.show(Sheet.Hour("Heure du résumé", config.briefAt) { at -> runner.edit { it.copy(briefAt = at) } }) }
                    Hint("Contenu", Modifier.padding(vertical = 8.dp))
                    Choices(BriefKind.entries.map { it to it.label }, config.briefKind) { kind ->
                        runner.edit { it.copy(briefKind = kind) }
                        if (kind == BriefKind.AI && config.ai == null) shell.say("Ajoute ton IA plus bas pour recevoir son résumé")
                    }
                    Hint("Si l’IA ne répond pas, tu reçois les 5 titres.", Modifier.padding(top = 8.dp))
                }
            }
            Section("Mon IA", "Facultatif. Ton IA résume ton fil, avec ta propre clé.") {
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
            Section("Sources bloquées") {
                Removables(config.blocked, "Aucune source bloquée.", { it }) { name -> runner.edit { it.copy(blocked = it.blocked - name) } }
            }
            Section("Apparence") { Choices(LookStyle.entries.map { it to it.label }, config.style) { style -> runner.edit { it.copy(style = style) } } }
            Section("Tuiles rapides", "Des boutons dans le volet d’Android, à côté du Wi-Fi et du mode avion.") {
                PillButton("Choisir mes tuiles", glyph = R.drawable.g_plus) { shell.go(Screen.QuickTiles) }
            }
            Section("Sauvegarde", "Sources, catégories, tags, mots et horaires dans un fichier. Ta clé d’IA n’y est pas.") {
                Flow {
                    PillButton("Exporter", glyph = R.drawable.g_download) { export.launch("sindry-news.json") }
                    PillButton("Restaurer", glyph = R.drawable.g_upload) { restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
                }
            }
            Section("À propos") {
                Hint("Tes choix restent sur ton téléphone. Seul Sindry Launcher peut lire ton fil. Si tu ajoutes ton IA, les articles à résumer sont envoyés à son fournisseur.")
                Hint("Sindry News ${BuildConfig.VERSION_NAME}. Les articles appartiennent à leurs médias.", Modifier.padding(top = 8.dp))
            }
        }
    }
}
