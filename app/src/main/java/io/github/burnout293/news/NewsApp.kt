package io.github.burnout293.news

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import io.github.burnout293.news.ai.Ai
import io.github.burnout293.news.ai.AiProblem
import io.github.burnout293.news.ai.Point
import io.github.burnout293.news.ai.Summary
import io.github.burnout293.news.ai.Vault
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Kept
import io.github.burnout293.news.data.Store
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Entry
import io.github.burnout293.news.feed.NewsRepository
import io.github.burnout293.news.feed.Offline
import io.github.burnout293.news.feed.Pictures
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Selection
import io.github.burnout293.news.system.Planner
import io.github.burnout293.news.system.Voice
import io.github.burnout293.news.system.WallpaperColor
import io.github.burnout293.news.tiles.Tiles
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.nullable

class NewsApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val store by lazy { Store(this, scope) }
    val news by lazy { NewsRepository(this, scope, store, ::tellLauncher) }
    val pictures by lazy { Pictures(this) }
    val offline by lazy { Offline(this, store, pictures) }
    val voice by lazy { Voice(this, scope) }
    val vault by lazy { Vault(this) }
    val wallpaper by lazy { WallpaperColor(this) }
    private val summaries by lazy { Kept(File(filesDir, "summary.json"), Summary.serializer().nullable, null, scope) }
    val summary: StateFlow<Summary?> get() = summaries.value

    private val gathered by lazy { Kept(File(filesDir, "titles.json"), Summary.serializer().nullable, null, scope) }

    /** The main titles, the last time they were asked for. */
    val titles: StateFlow<Summary?> get() = gathered.value

    /** What the launcher asks for. */
    val remote by lazy { Remote(this) }

    val tiles by lazy { Tiles(this) }

    /** True from the touch on the tile until the articles are on the phone. */
    val trip = MutableStateFlow(false)

    /**
     * What a tile wants done once the app is open. Kept here and not in the Intent: another app
     * can open a page of this one, but not make it speak or spend the user's money.
     */
    var wish: Wish? = null

    enum class Wish { LISTEN, DIGEST, MORNING }

    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        watchConnection()
        Planner.plan(this, store.config.value)
        scope.launch { store.config.drop(1).collect { Planner.plan(this@NewsApp, it) } }
        scope.launch { store.config.drop(1).map { it.copy(ai = null) }.distinctUntilChanged().collect { tellLauncher() } }
    }

    private fun watchConnection() {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        _online.value = manager.activeNetwork != null
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _online.value = true
            }

            override fun onLost(network: Network) {
                _online.value = false
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                _online.value = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        })
    }

    private fun tellLauncher() = contentResolver.notifyChange(FeedProvider.uri, null)

    /** The feed as the user wants it, now. */
    suspend fun feed(scope: Scope, config: Config = store.config.value): List<Entry> = withContext(Dispatchers.Default) {
        val articles = NewsRepository.shown(news.state.value.articles, config)
        Selection.feed(articles, config, store.read.value.toSet(), scope, System.currentTimeMillis())
    }

    /** Downloads what is missing for reading without a connection. */
    suspend fun download() {
        // Read articles stay available: only the order of the feed matters here.
        offline.download(feed(Scope.All).map { it.article })
    }

    /** Asks the user's AI for a new summary. Throws [AiProblem] with a sentence for the user. */
    suspend fun summarize(): Summary {
        val choice = store.config.value.ai ?: throw AiProblem("Ajoute d’abord ton IA dans les réglages.")
        val articles = feed(Scope.All).map { it.article }
        if (articles.isEmpty()) throw AiProblem("Aucun article à résumer pour le moment.")
        val made = withContext(Dispatchers.IO) { Ai().summarize(choice, vault.get(), articles, System.currentTimeMillis()) }
        summaries.edit { made }
        return made
    }

    /** The main titles of the moment, from fresh articles when they come quickly. */
    suspend fun top(): List<Article> {
        news.awaitLoaded()
        if (!news.isFresh()) withTimeoutOrNull(8_000) { news.refresh() }
        return Selection.top(feed(Scope.All), System.currentTimeMillis())
    }

    /** False when there is nothing to gather. */
    suspend fun gather(): Boolean {
        val top = top()
        if (top.isEmpty()) return false
        gathered.edit { Summary("", System.currentTimeMillis(), "", top.map { Point(it.theme.label, it.summary, listOf(it)) }) }
        return true
    }

    fun forgetAi() {
        vault.forget()
        store.edit { it.copy(ai = null) }
        summaries.edit { null }
        Log.i("NewsApp", "AI removed")
    }
}
