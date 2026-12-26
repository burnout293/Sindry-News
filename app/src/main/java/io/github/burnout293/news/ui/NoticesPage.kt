package io.github.burnout293.news.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.data.Alert
import io.github.burnout293.news.data.BriefKind
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.clock
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.system.Channel
import io.github.burnout293.news.system.Notices

/** The kinds the user switched on. */
fun noticesOn(config: Config): List<Channel> = listOfNotNull(
    Channel.MORNING.takeIf { config.brief }, *Alert.entries.filter { it in config.alerts }.map(Channel::of).toTypedArray(), Channel.DOWNLOAD.takeIf { config.downloadNotice },
)

/** Which notifications may come, and when. */
@Composable
fun NoticesPage(activity: MainActivity, runner: Runner) {
    val shell = LocalShell.current
    val config = LocalConfig.current
    val returns by activity.returns.collectAsState()
    var asked by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    val canNotify = remember(returns, asked) { Notices.allowed(activity) }
    val blocked = remember(returns, asked) { Channel.entries.filterNot { Notices.allowed(activity, it) } }
    val here = activity.packageName

    fun switch(on: Boolean, change: (Config) -> Config) {
        runner.edit(change)
        if (on && !canNotify && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Composable
    fun Sound(channel: Channel) {
        if (channel in blocked) Text("Bloquée dans Android : elle n’arrivera pas.", Modifier.padding(top = 8.dp), style = Type.body)
        PillButton(if (channel in blocked) "Débloquer" else "Son et vibration", Modifier.padding(top = 10.dp), R.drawable.g_settings) {
            runner.launch(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, here).putExtra(Settings.EXTRA_CHANNEL_ID, channel.id), "Réglage introuvable sur ce téléphone")
        }
    }

    @Composable
    fun Kind(channel: Channel, why: String, on: Boolean, change: (Boolean) -> (Config) -> Config, content: @Composable ColumnScope.() -> Unit = {}) = Section(channel.label, why) {
        SwitchLine("Me prévenir", on) { switch(it, change(it)) }
        if (on) {
            content()
            Sound(channel)
        }
    }

    fun alert(kind: Alert): (Boolean) -> (Config) -> Config = { on -> { it.copy(alerts = if (on) it.alerts + kind else it.alerts - kind) } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Notifications") { shell.back() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = bottomRoom())) {
            if (!canNotify && noticesOn(config).isNotEmpty()) Section("Android les bloque toutes", "Tant que Sindry News n’a pas l’autorisation, tu ne recevras rien.") {
                PillButton("Autoriser les notifications", main = true) {
                    runner.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, here), "Réglage introuvable sur ce téléphone")
                }
            }
            Kind(Channel.MORNING, "Une fois par jour, les 5 titres principaux. Ton téléphone peut la retarder un peu.", config.brief, { on -> { it.copy(brief = on) } }) {
                ValueLine("Heure", clock(config.briefAt)) { shell.show(Sheet.Hour("Heure du résumé", config.briefAt) { at -> runner.edit { it.copy(briefAt = at) } }) }
                Hint("Contenu", Modifier.padding(vertical = 8.dp))
                Choices(BriefKind.entries.map { it to it.label }, config.briefKind) { kind ->
                    runner.edit { it.copy(briefKind = kind) }
                    if (kind == BriefKind.AI && config.ai == null) shell.say("Ajoute ton IA dans les réglages pour recevoir son résumé")
                }
                Hint("Si l’IA ne répond pas, tu reçois les 5 titres.", Modifier.padding(top = 8.dp))
            }
            Kind(Channel.BIG, "Au moins 3 de tes médias parlent du même événement.", Alert.BIG in config.alerts, alert(Alert.BIG))
            Kind(Channel.SUBJECT, "Un nouvel article parle d’un sujet que tu suis.", Alert.SUBJECT in config.alerts, alert(Alert.SUBJECT)) {
                Removables(config.followed, "Tu ne suis aucun sujet. Touche les trois points d’un article, puis « Suivre un sujet ».", { it }, runner::unfollow)
            }
            Kind(Channel.MEDIA, "Chaque nouvel article des médias que tu coches.", Alert.MEDIA in config.alerts, alert(Alert.MEDIA)) {
                Flow {
                    Catalog.chosen(config).forEach { source ->
                        val on = source.id in config.alertSources
                        Chip(source.name, on, Role.Checkbox) { runner.edit { it.copy(alertSources = if (on) it.alertSources - source.id else it.alertSources + source.id) } }
                    }
                }
                if (Catalog.chosen(config).none { it.id in config.alertSources }) Hint("Coche au moins un média.", Modifier.padding(top = 8.dp))
            }
            Kind(Channel.DOWNLOAD, "L’avancement et le résultat, quand tu lances toi-même un téléchargement.", config.downloadNotice, { on -> { it.copy(downloadNotice = on) } })
            Section(Channel.VOICE.label, "Toujours affichée pendant l’écoute : Android l’exige pour lire écran éteint.") { Sound(Channel.VOICE) }
            if (config.alerts.isNotEmpty()) Section("Quand et combien", "Pour les infos importantes, les sujets suivis et les médias choisis. Sindry News regarde environ une fois par heure, même en données mobiles.") {
                SwitchLine("Heures calmes", config.quiet) { on -> runner.edit { it.copy(quiet = on) } }
                if (config.quiet) {
                    ValueLine("De", clock(config.quietFrom)) { shell.show(Sheet.Hour("Début des heures calmes", config.quietFrom) { at -> runner.edit { it.copy(quietFrom = at) } }) }
                    ValueLine("À", clock(config.quietTo)) { shell.show(Sheet.Hour("Fin des heures calmes", config.quietTo) { at -> runner.edit { it.copy(quietTo = at) } }) }
                    Hint("Ce qui paraît à ces heures n’est pas signalé après. Le résumé du matin arrive quand même.", Modifier.padding(top = 4.dp))
                }
                Box(Modifier.height(8.dp))
                Hint("Au plus par jour", Modifier.padding(vertical = 8.dp))
                Choices(listOf(3 to "3", 5 to "5", 10 to "10", 0 to "Sans limite"), config.alertMost) { most -> runner.edit { it.copy(alertMost = most) } }
            }
        }
    }
}
