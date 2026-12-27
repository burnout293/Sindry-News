package io.github.burnout293.news

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import io.github.burnout293.news.ai.Ai
import io.github.burnout293.news.ai.AiProblem
import io.github.burnout293.news.ai.Summary
import io.github.burnout293.news.ai.Vault
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Kept
import io.github.burnout293.news.data.Order
import io.github.burnout293.news.data.Store
import io.github.burnout293.news.feed.Alerts
import io.github.burnout293.news.feed.Entry
import io.github.burnout293.news.feed.NewsRepository
import io.github.burnout293.news.feed.Offline
import io.github.burnout293.news.feed.Pictures
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Selection
import io.github.burnout293.news.feed.Watch
import io.github.burnout293.news.system.Notices
import io.github.burnout293.news.system.Planner
import io.github.burnout293.news.system.Voice
import io.github.burnout293.news.system.WallpaperColor
import io.github.burnout293.news.tiles.Tiles
import io.github.burnout293.news.update.UpdateHost
import io.github.burnout293.news.update.UpdateSetup
import io.github.burnout293.news.update.Updates
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.nullable

class NewsApp : Application(), UpdateHost {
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

    /** What was already seen or told. */
    internal val watched by lazy { Kept(File(filesDir, "alerts.json"), Watch.serializer(), Watch(), scope) }
    private val watching = Mutex()

    /** What the launcher asks for. */
    val remote by lazy { Remote(this) }

    val tiles by lazy { Tiles(this) }

    override val updates by lazy {
        Updates(
            this, scope,
            UpdateSetup(
                "Sindry News", BuildConfig.VERSION_NAME, "burnout293/Sindry-News", { "sindry-news-$it.apk" }, { it }, R.drawable.ic_notice,
                visible = { visible }, busy = { voice.state.value != null || trip.value || offline.state.value.running },
                page = { Notices.open(this, MainActivity.UPDATES) },
            ),
        )
    }

    /** True from the touch on the tile until the articles are on the phone. */
    val trip = MutableStateFlow(false)

    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        watchConnection()
        Planner.plan(this, store.config.value)
        updates.start()
        scope.launch { store.config.drop(1).collect { Planner.plan(this@NewsApp, it) } }
        scope.launch { store.config.drop(1).map { it.alerts.isEmpty() }.distinctUntilChanged().collect { none -> if (none) watched.edit { Watch() } else lookAt() } }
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

    /** The same, asked for by the user, who can follow it in a notification. */
    suspend fun downloadAsked() {
        if (!store.config.value.downloadNotice) return download()
        val follow = scope.launch { offline.state.filter { it.running && it.total > 0 }.conflate().collect { Notices.downloading(this@NewsApp, it.done, it.total); delay(500) } }
        var finished = false
        try {
            download()
            finished = true
        } finally {
            follow.cancel()
            if (finished) Notices.downloaded(this, offline.state.value) else Notices.forgetDownload(this)
        }
    }

    /** The app is on screen. */
    var visible = false

    /** Tells the user about the new articles they want to hear of, unless they are looking at them. */
    suspend fun alert() = check(quiet = visible)

    /** The user has seen the feed: nothing in it is news any more. */
    fun lookAt() {
        scope.launch { check(quiet = true) }
    }

    private suspend fun check(quiet: Boolean) = watching.withLock {
        val config = store.config.value
        if (config.alerts.isEmpty()) return@withLock
        news.awaitLoaded()
        // Compared by stories, whatever the way the feed is shown.
        val entries = feed(Scope.All, config.copy(group = true, order = Order.RECENT))
        val all = news.state.value.articles
        val (next, told) = withContext(Dispatchers.Default) {
            Alerts.check(watched.value.value, entries, all.map { it.link }.toSet(), store.read.value.toSet(), config, System.currentTimeMillis(), quiet)
        }
        watched.edit { next }
        told.forEach { Notices.article(this@NewsApp, it) }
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

    fun forgetAi() {
        vault.forget()
        store.edit { it.copy(ai = null) }
        summaries.edit { null }
        Log.i("NewsApp", "AI removed")
    }
}
