package io.github.burnout293.news.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.burnout293.news.BuildConfig
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.system.Notices
import io.github.burnout293.news.update.UpdateMode
import io.github.burnout293.news.update.UpdateStep

/** What to do of a new version, the one that waits, and what this one brought. */
@Composable
fun UpdateSettings(activity: MainActivity, runner: Runner) {
    val updates = LocalApp.current.updates
    val now by updates.state.collectAsState()
    val returns by activity.returns.collectAsState()
    var asked by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    val canNotify = remember(returns, asked) { Notices.allowed(activity) }
    val canInstall = remember(returns) { updates.allowed }
    // Touched "Install" before Android allowed it: goes on by itself afterwards.
    var wanted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(canInstall, wanted) {
        if (canInstall && wanted) {
            wanted = false
            updates.installNow()
        }
    }

    if (now.relayed) Section(Rubric.UPDATES.label, first = true) {
        Text("Sindry Core s’occupe des mises à jour.", Modifier.padding(bottom = 10.dp), style = Type.body)
        PillButton("Ouvrir Sindry Core", onClick = runner::openCore)
        Hint("Ton choix pour Sindry News, « ${now.mode.label} », est gardé. Il reprendra si Sindry Core n’est plus là.", Modifier.padding(top = 10.dp))
    } else Section(Rubric.UPDATES.label, "Les nouvelles versions viennent de la page de Sindry News sur GitHub.", first = true) {
        Column(Modifier.selectableGroup()) {
            UpdateMode.entries.forEach { mode ->
                val why = when (mode) {
                    UpdateMode.AUTO -> if (Build.VERSION.SDK_INT >= 31) "Cherche une fois par jour, puis installe quand l’appli est fermée." else "Cherche une fois par jour et télécharge. Ton Android te demandera ensuite de confirmer l’installation."
                    UpdateMode.TELL -> "Cherche une fois par jour et te prévient. Rien n’est téléchargé sans toi."
                    UpdateMode.OFF -> "Ne cherche que si tu touches « Vérifier maintenant »."
                }
                ChoiceLine(mode.label, why, mode == now.mode) {
                    updates.choose(mode)
                    if (mode != UpdateMode.OFF && !canNotify && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        if (now.mode == UpdateMode.AUTO) SwitchLine("Utiliser les données mobiles", now.mobile, updates::useMobile)
        if (now.mode == UpdateMode.TELL && !canNotify) {
            Text("Android bloque les notifications : la nouvelle version sera seulement annoncée ici.", Modifier.padding(vertical = 6.dp), style = Type.body)
            PillButton("Autoriser les notifications", Modifier.padding(bottom = 8.dp)) {
                runner.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName), "Réglage introuvable sur ce téléphone")
            }
        }
        if (!canInstall && (wanted || now.mode == UpdateMode.AUTO)) {
            Text("Android veut d’abord ton accord pour que Sindry News installe ses mises à jour. Active « Autoriser cette source », puis reviens ici.", Modifier.padding(vertical = 8.dp), style = Type.body)
            PillButton("Donner mon accord", Modifier.padding(bottom = 8.dp), R.drawable.g_settings) {
                runner.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri()), "Réglage introuvable sur ce téléphone")
            }
        }
    }
    Section("Version installée") {
        Text("Sindry News ${BuildConfig.VERSION_NAME}", Modifier.padding(bottom = 10.dp), style = Type.body)
        if (now.relayed) return@Section
        val found = now.found
        if (found != null) {
            Text("La version ${found.version} est disponible.", Modifier.padding(bottom = 6.dp), style = Type.body)
            if (found.notes.isNotEmpty()) Hint(found.notes, Modifier.padding(bottom = 10.dp))
        }
        val doing = when (now.step) {
            UpdateStep.NONE -> now.message
            UpdateStep.CHECKING -> "Recherche en cours…"
            UpdateStep.LOADING -> "Téléchargement, ${now.percent} %"
            UpdateStep.INSTALLING -> "Installation en cours. L’appli va se fermer."
        }
        if (doing != null) Text(doing, Modifier.padding(bottom = 10.dp), style = Type.body)
        if (now.step == UpdateStep.NONE) Flow {
            if (found != null) PillButton("Installer (${maxOf(1, (found.size + 500_000) / 1_000_000)} Mo)", glyph = R.drawable.g_download, main = true) { if (canInstall) updates.installNow() else wanted = true }
            PillButton("Vérifier maintenant", onClick = updates::checkNow)
        }
    }
    val news = BuildConfig.NEWS.lines().map { it.removePrefix("-").trim() }.filter { it.isNotEmpty() }
    if (news.isNotEmpty()) Section("Nouveautés de cette version") { Points(news) }
}
