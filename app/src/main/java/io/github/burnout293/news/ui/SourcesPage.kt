package io.github.burnout293.news.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Catalog
import kotlinx.coroutines.launch

@Composable
fun SourcesPage(runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val look = LocalLook.current
    val config = LocalConfig.current
    val news by app.news.state.collectAsState()
    val scope = rememberCoroutineScope()
    var site by rememberSaveable { mutableStateOf("") }
    var seeking by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun add() {
        if (seeking || site.isBlank()) return
        keyboard?.hide()
        seeking = true
        scope.launch {
            if (runner.addSite(site)) site = ""
            seeking = false
        }
    }
    val groups = Catalog.all(config).groupBy { Catalog.category(it, config) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Mes sources") { shell.back() }
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottomRoom())) {
            item("add") {
                Field(site, { site = it }, "Coller l’adresse d’un site", glyph = R.drawable.g_plus, options = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), actions = KeyboardActions(onGo = { add() })) {
                    Box(Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(21.dp)).background(look.accent).clickable(role = Role.Button, onClick = ::add).padding(horizontal = 16.dp), Alignment.Center) {
                        if (seeking) CircularProgressIndicator(Modifier.size(18.dp), look.onAccent, 2.dp) else Text("Ajouter", style = Type.label, color = look.onAccent)
                    }
                }
                Hint(
                    "Le site doit proposer un flux d’actualités. Sindry News le cherche à ta place. Les trois points servent à changer une source de catégorie.",
                    Modifier.padding(top = 6.dp, bottom = 18.dp),
                )
            }
            (listOf(null) + Theme.entries).forEach { category ->
                val sources = groups[category] ?: return@forEach
                item(category?.name ?: "general") {
                    Section(category?.label ?: "Généralistes") {
                        sources.forEach { source ->
                            val on = Catalog.isOn(source, config)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Column(Modifier.weight(1f)) {
                                    SwitchLine(source.name, on) { runner.switch(source, it) }
                                    if (source.name in config.blocked) Hint("Bloquée : débloque-la dans Goûts et filtres")
                                    else if (on && source.id in news.silent) Hint("Ne répond pas pour le moment")
                                }
                                Box(Modifier.offset(x = 11.dp).size(44.dp).clip(CircleShape).clickable(role = Role.Button) { shell.show(Sheet.Move(source)) }, Alignment.Center) {
                                    Glyph(R.drawable.g_ellipsis_vertical, "Déplacer ${source.name}", size = 20.dp, tint = look.dim)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
