package io.github.burnout293.news.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.R
import io.github.burnout293.news.tiles.QuickTile
import io.github.burnout293.news.tiles.Tiles
import kotlinx.coroutines.launch

/** The tiles of the app, to put in Android's quick panel. */
@Composable
fun TilesPage(activity: MainActivity) {
    val tiles = LocalApp.current.tiles
    val shell = LocalShell.current
    val added by tiles.added.collectAsState()
    var manual by remember { mutableStateOf(Build.VERSION.SDK_INT < 33) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Tuiles rapides") { shell.back() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = bottomRoom())) {
            Hint("Des boutons dans le volet d’Android, celui du Wi-Fi et du mode avion. Un appui long sur une tuile ouvre son réglage.", Modifier.padding(top = 4.dp, bottom = 14.dp))
            Tiles.all.forEach { tile ->
                HorizontalDivider(color = LocalLook.current.rule)
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Glyph(tile.icon, null)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(tile.name), style = Type.strong)
                        Hint(tile.why)
                    }
                    if (tile.type.name in added) Hint("Ajoutée")
                    else if (Build.VERSION.SDK_INT >= 33) PillButton("Ajouter") {
                        ask(activity, tile) { there -> if (there) tiles.mark(tile.type, true) else manual = true }
                    }
                }
            }
            if (manual) Section("Les ajouter à la main") {
                Text("Ouvre le volet d’Android en entier et touche le crayon. Fais ensuite glisser la tuile Sindry News voulue parmi les autres.", style = Type.body)
            }
        }
    }
}

@RequiresApi(33)
private fun ask(activity: MainActivity, tile: QuickTile, onAnswer: (Boolean) -> Unit) {
    val icon = Icon.createWithResource(activity, tile.icon)
    try {
        activity.getSystemService(StatusBarManager::class.java)
            .requestAddTileService(ComponentName(activity, tile.type), activity.getString(tile.name), icon, activity.mainExecutor) { answer ->
                onAnswer(answer == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || answer == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
            }
    } catch (_: RuntimeException) {
        onAnswer(false) // Some phones changed their panel and do not answer.
    }
}

/** Listening to the main titles, and what to do when the phone has no voice for it. */
@Composable
fun ListenPage(runner: Runner) {
    val voice = LocalApp.current.voice
    val shell = LocalShell.current
    val problem by voice.problem.collectAsState()
    val state by voice.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopBar("Écouter les infos") { shell.back() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = bottomRoom())) {
            Hint("Sindry News lit les 5 titres principaux avec la voix de ton téléphone, même écran éteint.")
            problem?.let {
                Text(it.text, Modifier.padding(top = 18.dp), style = Type.strong)
                if (it.voice) {
                    Hint("Installe le français dans la synthèse vocale d’Android, puis reviens ici et réessaie.", Modifier.padding(top = 4.dp, bottom = 12.dp))
                    PillButton("Régler la voix", glyph = R.drawable.g_settings) { runner.launch(Intent("com.android.settings.TTS_SETTINGS"), "Cherche « synthèse vocale » dans les réglages d’Android") }
                }
            }
            if (state == null) MainButton(if (problem == null) "Écouter les 5 titres" else "Réessayer", true, Modifier.padding(top = 20.dp)) { runner.listenToNews() }
        }
    }
}
