package io.github.burnout293.news.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.ai.Ai
import io.github.burnout293.news.ai.AiProblem
import io.github.burnout293.news.data.AiChoice
import io.github.burnout293.news.data.AiKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Suggested for Claude; the user can change it. */
private const val CLAUDE = "claude-opus-5-6"

@Composable
fun AiPage(runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val old = LocalConfig.current.ai
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: AiKind.CLAUDE) }
    var address by rememberSaveable { mutableStateOf(old?.address.orEmpty()) }
    // Never saved with the state of the screen, which Android may write down.
    var key by remember { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf(old?.model ?: CLAUDE) }
    var busy by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf(false) }
    val other = kind == AiKind.OTHER
    val reachable = if (other) address.isNotBlank() else key.isNotBlank()
    val ready = reachable && model.isNotBlank()
    fun choice() = AiChoice(kind, model.trim(), if (other) address.trim() else "")

    Column(Modifier.fillMaxSize()) {
        TopBar("Mon IA") { shell.back() }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = bottomRoom())) {
            Hint("Sindry News envoie les articles à ton IA, qui écrit le résumé. Tu utilises ta propre clé : le fournisseur peut te facturer chaque résumé.", Modifier.padding(top = 4.dp, bottom = 16.dp))
            Text("Fournisseur", Modifier.padding(bottom = 8.dp), style = Type.strong)
            Choices(AiKind.entries.map { it to it.label }, kind) {
                if (it != kind) model = if (it == AiKind.CLAUDE) CLAUDE else ""
                kind = it
            }
            if (other) {
                Name("Adresse")
                Field(address, { address = it }, "https://…", options = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Hint("Celle d’un service compatible avec le format de ChatGPT. Elle se termine souvent par /v1.", Modifier.padding(top = 8.dp))
            }
            Name(if (other) "Clé API (si elle est demandée)" else "Clé API")
            Field(key, { key = it.trim() }, "Coller ta clé", options = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), secret = true)
            Hint("Elle reste chiffrée sur ton téléphone et n’est jamais mise dans la sauvegarde. Elle se crée sur le site du fournisseur, avec un compte à part de son appli.", Modifier.padding(top = 8.dp))
            Name("Modèle")
            Field(model, { model = it }, "Nom du modèle", options = KeyboardOptions(autoCorrectEnabled = false))
            if (kind == AiKind.CLAUDE && model.trim() == CLAUDE) Hint("Avec ce modèle, le fournisseur garde les échanges 30 jours. Tu peux en choisir un autre, souvent moins cher.", Modifier.padding(top = 8.dp))
            if (reachable) PillButton(if (listing) "Recherche des modèles…" else "Choisir dans la liste", Modifier.padding(top = 10.dp)) {
                if (!listing) scope.launch {
                    listing = true
                    try {
                        val models = withContext(Dispatchers.IO) { Ai().models(choice(), key) }
                        if (models.isEmpty()) shell.say("Ce fournisseur ne donne pas sa liste : écris le nom du modèle")
                        else shell.show(Sheet.Pick("Modèle", models, model) { model = it })
                    } catch (e: AiProblem) {
                        shell.say(e.message.orEmpty())
                    }
                    listing = false
                }
            }
            MainButton(
                if (busy) "Test en cours…" else if (ready) "Tester et enregistrer" else if (other) "Remplis l’adresse et le modèle" else "Remplis la clé et le modèle",
                ready, Modifier.padding(top = 24.dp), busy,
            ) {
                scope.launch {
                    busy = true
                    try {
                        val new = choice()
                        withContext(Dispatchers.IO) { Ai().ask(new, key, "Réponds seulement par le mot : prêt") }
                        if (withContext(Dispatchers.IO) { app.vault.put(key) }) {
                            runner.edit { it.copy(ai = new) }
                            shell.back()
                            shell.say("Ton IA est prête")
                        } else shell.say("Ton téléphone n’a pas pu chiffrer la clé : rien n’est enregistré")
                    } catch (e: AiProblem) {
                        shell.say(e.message.orEmpty())
                    }
                    busy = false
                }
            }
        }
    }
}

@Composable
private fun Name(text: String) = Text(text, Modifier.padding(top = 20.dp, bottom = 8.dp), style = Type.strong)
