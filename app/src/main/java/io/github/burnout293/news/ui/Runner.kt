package io.github.burnout293.news.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.ai.Ai
import io.github.burnout293.news.ai.AiProblem
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Opening
import io.github.burnout293.news.data.OwnSource
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Discovery
import io.github.burnout293.news.feed.Page
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Source
import io.github.burnout293.news.feed.Tags
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the buttons do. */
class Runner(private val activity: MainActivity, private val app: NewsApp, private val shell: Shell) {
    private val store = app.store
    private val config: Config get() = store.config.value

    fun edit(change: (Config) -> Config) = store.edit(change)

    /* Articles */

    fun open(article: Article) {
        val offline = !app.online.value
        when {
            offline && !app.offline.state.value.has(article) -> shell.say("Pas de connexion, article non téléchargé")
            offline || config.opening == Opening.INSIDE -> read(article)
            config.opening == Opening.SUMMARY -> shell.show(Sheet.Short(article))
            else -> {
                store.markRead(article.link)
                browse(article.link)
            }
        }
    }

    fun read(article: Article) {
        store.markRead(article.link)
        shell.go(Screen.Read(article, clean = !app.online.value))
    }

    fun browse(link: String) = launch(Intent(Intent.ACTION_VIEW, Uri.parse(link)), "Aucun navigateur sur ce téléphone")

    fun toggleSaved(article: Article) {
        val saved = store.toggleSaved(article)
        shell.say(if (saved) "Article enregistré" else "Article retiré")
        // Saved for good: read later, perhaps without a connection.
        if (saved) app.scope.launch { app.offline.download(article) }
    }

    fun share(article: Article) = send(article.title + "\n" + article.link, "Partager l’article")

    fun shareFeed() {
        app.scope.launch {
            val articles = app.feed(Scope.All).map { it.article }
            if (articles.isEmpty()) shell.say("Aucun article à envoyer pour le moment") else send(Ai.shared(articles), "Envoyer à ton IA")
        }
    }

    private fun send(text: String, title: String) {
        val message = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        launch(Intent.createChooser(message, title), "Aucune application pour partager")
    }

    fun launch(intent: Intent, otherwise: String) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            shell.say(otherwise)
        }
    }

    fun listen(article: Article, page: Page) {
        if (page.short) shell.say("Le média ne donne que le début de l’article")
        app.voice.start(article, page, shell::say)
    }

    /* Tags */

    fun use(tags: List<String>, use: TagUse) {
        val was = config
        val n = tags.size
        val keys = tags.map(Tags::key).toSet()
        fun List<String>.plus() = (this + tags).distinctBy(Tags::key)
        fun List<String>.minus() = filter { Tags.key(it) !in keys }
        leaveArticle()
        when (use) {
            TagUse.FOLLOW -> {
                edit { it.copy(followed = it.followed.plus()) }
                shell.say(if (n > 1) "$n sujets suivis" else "1 sujet suivi") { edit { it.copy(followed = was.followed) } }
            }
            TagUse.LESS -> {
                edit { it.copy(muted = it.muted.plus(), boosted = it.boosted.minus()) }
                shell.say(if (n > 1) "$n tags masqués" else "1 tag masqué") { edit { it.copy(muted = was.muted, boosted = was.boosted) } }
            }
            TagUse.MORE -> {
                edit { it.copy(boosted = it.boosted.plus(), muted = it.muted.minus()) }
                shell.say(if (n > 1) "$n tags mis en avant" else "1 tag mis en avant") { edit { it.copy(muted = was.muted, boosted = was.boosted) } }
            }
        }
    }

    fun unfollow(tag: String) {
        edit { it.copy(followed = it.followed - tag) }
        if (shell.part == Scope.Subject(tag)) shell.part = Scope.All
    }

    fun block(article: Article) {
        val was = config
        leaveArticle()
        edit { it.copy(blocked = (it.blocked + article.source).distinct()) }
        shell.say("${article.source} est bloqué") { edit { it.copy(blocked = was.blocked) } }
    }

    private fun leaveArticle() {
        shell.sheets.clear()
        if (shell.screen is Screen.Read) shell.back()
    }

    /* Sources */

    fun switch(source: Source, on: Boolean) {
        edit { it.copy(switches = it.switches + (source.id to on)) }
        if (on) app.scope.launch { app.news.add(source.id) }
    }

    fun move(source: Source, theme: Theme?) {
        val was = config
        shell.closeSheet()
        if (Catalog.category(source, was) == theme && source.id !in was.own.map { it.id }) return
        edit { it.copy(moved = it.moved + (source.id to theme)) }
        shell.say("${source.name} est dans ${theme?.label ?: "Généralistes"}") { edit { it.copy(moved = was.moved) } }
    }

    fun remove(source: Source) {
        val was = config
        shell.closeSheet()
        edit { it.copy(own = it.own.filter { own -> own.id != source.id }) }
        shell.say("${source.name} est retiré") { edit { it.copy(own = was.own) } }
    }

    fun region(region: String?) {
        edit { it.copy(region = region) }
        if (region != null) app.scope.launch { app.news.add(Catalog.LOCAL) }
    }

    /** Finds the feed of a site and adds it. True when it worked. */
    suspend fun addSite(typed: String): Boolean {
        val address = Discovery.address(typed)
        if (address == null) {
            shell.say("Cette adresse n’est pas complète")
            return false
        }
        val found = try {
            withContext(Dispatchers.IO) { Discovery.find(address) }
        } catch (_: IOException) {
            shell.say("Ce site ne répond pas. Vérifie l’adresse et ta connexion.")
            return false
        }
        if (found == null) {
            shell.say("Ce site ne propose pas de flux d’actualités")
            return false
        }
        if (Catalog.all(config).any { source -> source.feeds.any { it.url == found.feed } }) {
            shell.say("${found.name} est déjà dans tes sources")
            return false
        }
        val own = OwnSource("own:" + found.feed, found.name, found.feed)
        edit { it.copy(own = listOf(own) + it.own) }
        app.scope.launch { app.news.add(own.id) }
        Catalog.all(config).find { it.id == own.id }?.let { shell.show(Sheet.Move(it)) }
        return true
    }

    /* Pages asked for by a notification or a tile */

    fun visit(page: String) {
        val wish = app.wish
        app.wish = null
        when (page) {
            MainActivity.SUMMARY -> {
                shell.go(Screen.Digest())
                if (wish == NewsApp.Wish.DIGEST) summarize()
            }
            MainActivity.TITLES -> {
                shell.go(Screen.Digest(titles = true))
                if (wish == NewsApp.Wish.DIGEST) gather()
            }
            MainActivity.SAVED -> shell.go(Screen.Saved)
            MainActivity.LISTEN -> {
                shell.go(Screen.Listen)
                if (wish == NewsApp.Wish.LISTEN) listenToNews()
            }
            MainActivity.AI -> shell.go(Screen.MyAi)
            MainActivity.TILES -> shell.go(Screen.QuickTiles)
            MainActivity.OFFLINE, MainActivity.MORNING -> {
                shell.go(Screen.Settings)
                shell.spot = page
                if (wish == NewsApp.Wish.MORNING) {
                    edit { it.copy(brief = true) }
                    shell.askToNotify = true
                }
            }
        }
    }

    fun listenToNews() {
        if (!app.voice.startNews(app, shell::say)) shell.say("Android a refusé la lecture. Réessaie.")
    }

    fun gather() {
        if (shell.summarizing) return
        shell.summarizing = true
        app.scope.launch {
            try {
                if (!app.gather()) shell.say("Aucun article pour le moment")
            } finally {
                shell.summarizing = false
            }
        }
    }

    /* Offline, AI, backup */

    fun downloadNow() {
        if (!app.online.value) return shell.say("Pas de connexion")
        app.scope.launch {
            app.news.refresh()
            app.download()
            shell.say("Articles téléchargés")
        }
    }

    fun clearDownloads() {
        app.scope.launch {
            app.offline.clear()
            shell.say("Téléchargements vidés")
        }
    }

    fun summarize() {
        if (shell.summarizing) return
        shell.summarizing = true
        app.scope.launch {
            try {
                app.summarize()
            } catch (e: AiProblem) {
                shell.say(e.message.orEmpty())
            } finally {
                shell.summarizing = false
            }
        }
    }

    fun export(target: Uri) {
        app.scope.launch {
            val done = withContext(Dispatchers.IO) {
                try {
                    activity.contentResolver.openOutputStream(target, "wt")?.use { it.write(store.export().encodeToByteArray()) } != null
                } catch (_: IOException) {
                    false
                }
            }
            shell.say(if (done) "Réglages exportés" else "Le fichier n’a pas pu être écrit")
        }
    }

    fun restore(file: Uri) {
        app.scope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    activity.contentResolver.openInputStream(file)?.use { it.readBytes().decodeToString() }
                } catch (_: IOException) {
                    null
                }
            }
            if (text == null || !store.restore(text)) return@launch shell.say("Ce fichier n’est pas une sauvegarde de Sindry News")
            shell.part = Scope.All
            shell.say("Réglages restaurés")
            app.news.refresh(force = true)
        }
    }
}
