package io.github.burnout293.news.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.burnout293.news.R
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.TextSize
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Kind
import io.github.burnout293.news.feed.Page
import io.github.burnout293.news.feed.Reader
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** An article: the page of its medium, or its text alone. */
@Composable
fun ReadPage(screen: Screen.Read, runner: Runner) {
    val app = LocalApp.current
    val shell = LocalShell.current
    val look = LocalLook.current
    val article = screen.article
    val online by app.online.collectAsState()
    val saved by app.store.saved.collectAsState()
    val scope = rememberCoroutineScope()
    var clean by rememberSaveable { mutableStateOf(screen.clean) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var crashed by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<Page?>(null) }
    var failed by remember { mutableStateOf(false) }
    val isSaved = saved.any { it.link == article.link }

    /** The text of the article, from the phone, from its site, or from the page on screen, where the user may be signed in. */
    suspend fun text(): Page? {
        page?.let { return it }
        val read = try {
            app.offline.text(article)
        } catch (_: IOException) {
            null
        }
        val shown = if (read == null || read.short) web?.takeIf { progress == 100 && it.url?.substringBefore('?') == article.link.substringBefore('?') }?.html() else null
        val better = shown?.let { withContext(Dispatchers.Default) { Reader.read(it, article) } }
        page = listOfNotNull(read, better).maxByOrNull { it.length }
        return page
    }
    LaunchedEffect(clean) { if (clean && page == null) failed = text() == null }
    BackHandler(!clean && shell.sheets.isEmpty() && web != null) { if (web?.canGoBack() == true) web?.goBack() else shell.back() }

    Column(Modifier.fillMaxSize().background(look.sheet)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(R.drawable.g_x, "Fermer l’article") { shell.back() }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(article.source, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (!clean) "site du média" else if (!online) "version téléchargée" else "mode lecture", style = Type.caption, color = look.dim)
            }
            GlyphButton(R.drawable.g_book_open, if (clean) "Quitter le mode lecture" else "Mode lecture", if (clean) Modifier.background(look.card, CircleShape) else Modifier) {
                if (clean && !online) shell.say("Pas de connexion : le site du média n’est pas accessible") else clean = !clean
            }
            GlyphButton(R.drawable.g_headphones, "Écouter l’article") {
                scope.launch {
                    val text = text()
                    if (text == null) shell.say("Le texte de cet article n’est pas accessible") else runner.listen(article, text)
                }
            }
            GlyphButton(if (isSaved) R.drawable.g_bookmark_full else R.drawable.g_bookmark, if (isSaved) "Retirer des enregistrés" else "Enregistrer l’article") { runner.toggleSaved(article) }
            GlyphButton(R.drawable.g_ellipsis_vertical, "Options de l’article") { shell.show(Sheet.Menu(article)) }
        }
        Box(Modifier.fillMaxSize()) {
            // Kept underneath while the text is shown: coming back to it loses nothing.
            if (crashed) {
                if (!clean) Crashed({ progress = 0; crashed = false }) { runner.browse(article.link) }
            } else if (!screen.clean || !clean || web != null) Site(article.link, Modifier.fillMaxSize().graphicsLayer { alpha = if (clean) 0f else 1f }, { web = it }, { progress = it }, { crashed = true })
            if (!clean && !crashed && progress < 100) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().height(2.dp), look.accent, look.sheet, gapSize = 0.dp, drawStopIndicator = {})
            if (clean) Box(Modifier.fillMaxSize().background(look.sheet)) { Clean(article, page, failed, runner) }
        }
    }
}

/** Android stopped the engine that draws web pages, often for lack of memory. */
@Composable
private fun Crashed(onAgain: () -> Unit, onBrowser: () -> Unit) = Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Hint("La page du média s’est arrêtée. Ton téléphone manque peut-être de mémoire.")
    Flow {
        PillButton("Recharger", main = true, onClick = onAgain)
        PillButton("Ouvrir dans le navigateur", glyph = R.drawable.g_globe, onClick = onBrowser)
    }
}

/** The text of an article. */
fun reading(size: TextSize) = Type.body.copy(fontSize = size.sp.sp, lineHeight = (size.sp * 1.55f).sp)

@Composable
private fun Clean(article: Article, page: Page?, failed: Boolean, runner: Runner) {
    val shell = LocalShell.current
    val config = LocalConfig.current
    val style = reading(config.textSize)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottomRoom())) {
        item("size") {
            Row(Modifier.padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("Taille du texte", Modifier.weight(1f))
                TextSize.entries.forEach { choice -> Chip(choice.label, choice == config.textSize) { runner.edit { it.copy(textSize = choice) } } }
            }
        }
        item("title") {
            Text(article.title, Modifier.semantics { heading() }, style = Type.title.copy(lineHeight = 32.sp))
            Hint("${article.theme.label}, ${article.source}, ${ago(article.time, shell.now)}", Modifier.padding(top = 8.dp, bottom = 16.dp))
        }
        if (page == null) item("wait") {
            if (failed) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Hint("Le texte de cet article n’est pas accessible. Touche le livre en haut pour revenir au site du média.")
                PillButton("Ouvrir dans le navigateur", glyph = R.drawable.g_globe) { runner.browse(article.link) }
            }
            else Box(Modifier.fillMaxWidth().padding(top = 40.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), Color.White, 2.dp) }
        } else {
            itemsIndexed(page.blocks) { _, block ->
                when (block.kind) {
                    Kind.IMAGE -> Picture(block.url, 1200, Modifier.padding(bottom = 18.dp).fillMaxWidth().heightIn(min = 120.dp), whole = true)
                    Kind.HEADING -> Text(block.text, Modifier.padding(top = 8.dp, bottom = 12.dp).semantics { heading() }, style = Type.heading)
                    Kind.QUOTE -> {
                        val rule = LocalLook.current.accent
                        Text(
                            block.text,
                            Modifier.padding(bottom = 16.dp).drawBehind { drawRect(rule, size = Size(2.dp.toPx(), this.size.height)) }.padding(start = 14.dp), style = style,
                        )
                    }
                    Kind.ITEM -> Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("•", style = style)
                        Text(block.text, style = style)
                    }
                    Kind.TEXT -> Text(block.text, Modifier.padding(bottom = 16.dp), style = style)
                }
            }
            if (page.short) item("short") {
                Hint("Le média ne donne que ce passage. Le reste est peut-être réservé à ses abonnés.", Modifier.padding(top = 4.dp, bottom = 14.dp))
            }
            item("browser") { PillButton("Ouvrir dans le navigateur", glyph = R.drawable.g_globe) { runner.browse(article.link) } }
        }
    }
}

/** The page of the medium, as it is on its site. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Site(link: String, modifier: Modifier, onReady: (WebView?) -> Unit, onProgress: (Int) -> Unit, onCrash: () -> Unit) = AndroidView(
    factory = { context ->
        WebView(context).apply {
            // News sites do not work without it. Files of the phone stay out of reach.
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = when (request.url.scheme) {
                    "https" -> false
                    "http" -> {
                        if (request.isForMainFrame) view.loadUrl(request.url.buildUpon().scheme("https").build().toString())
                        true
                    }
                    "mailto", "tel" -> {
                        if (request.hasGesture()) try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                        } catch (_: ActivityNotFoundException) {
                            // Nothing on this phone for it.
                        }
                        true
                    }
                    // Pages like to push towards other apps: only the user decides that.
                    else -> true
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    // Out of memory: the app stays, the page goes.
                    onReady(null)
                    onCrash()
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, progress: Int) = onProgress(progress)
            }
            loadUrl(link)
            onReady(this)
        }
    },
    modifier = modifier,
    onRelease = {
        onReady(null)
        it.destroy()
    },
)

private suspend fun WebView.html(): String? = suspendCancellableCoroutine { wait ->
    evaluateJavascript("document.documentElement.outerHTML") { answer ->
        wait.resume(
            try {
                (AppJson.parseToJsonElement(answer) as? JsonPrimitive)?.contentOrNull
            } catch (_: IllegalArgumentException) {
                null
            },
        )
    }
}
