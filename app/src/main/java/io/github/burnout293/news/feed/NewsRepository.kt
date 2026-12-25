package io.github.burnout293.news.feed

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Store
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
private data class Shelf(
    val articles: List<Article> = emptyList(),
    val at: Long = 0,
    /** Feeds found again on the site of a medium whose address had changed. */
    val found: Map<String, String> = emptyMap(),
    val soughtAt: Map<String, Long> = emptyMap(),
)

data class NewsState(
    val articles: List<Article> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    /** True when no source answered the last time. */
    val failed: Boolean = false,
    /** Sources that did not answer the last time. */
    val silent: Set<String> = emptySet(),
    val at: Long = 0,
)

/** Reads the chosen sources and remembers their articles for a few days. */
class NewsRepository(context: Context, private val scope: CoroutineScope, private val store: Store, private val onChange: () -> Unit) {
    private val file = AtomicFile(File(context.filesDir, "articles.json"))
    private var shelf = Shelf()
    private val _state = MutableStateFlow(NewsState())
    val state: StateFlow<NewsState> = _state.asStateFlow()
    private val gate = Semaphore(8)
    private val lock = Mutex()
    private var running: Deferred<Boolean>? = null

    private val load = scope.async(Dispatchers.IO) {
        shelf = try {
            if (file.baseFile.exists()) AppJson.decodeFromString(Shelf.serializer(), file.readFully().decodeToString()) else Shelf()
        } catch (e: Exception) {
            Log.w(TAG, "Articles unreadable, they will be read again", e)
            Shelf()
        }
        _state.update { it.copy(articles = shelf.articles, loaded = true, at = shelf.at) }
    }

    suspend fun awaitLoaded() = load.await()

    /** True when the articles are recent enough not to be read again at once. */
    fun isFresh(now: Long = System.currentTimeMillis()) = _state.value.articles.isNotEmpty() && now - _state.value.at in 0 until FRESH_MS

    /** Reads every source. Several callers at once share the same reading. True when something answered. */
    suspend fun refresh(force: Boolean = false): Boolean {
        load.await()
        if (!force && isFresh()) return true
        val job = lock.withLock { running?.takeIf { it.isActive } ?: scope.async { read() }.also { running = it } }
        return job.await()
    }

    /** Reads one source that was just switched on. */
    suspend fun add(id: String) {
        load.await()
        val source = Catalog.chosen(store.config.value).find { it.id == id } ?: return
        val (articles, ok) = withContext(Dispatchers.IO) { read(source) }
        _state.update { it.copy(silent = if (ok) it.silent - id else it.silent + id) }
        if (ok) put(articles, shelf.at)
    }

    private suspend fun read(): Boolean {
        _state.update { it.copy(loading = true, failed = false) }
        try {
            val results = coroutineScope {
                Catalog.chosen(store.config.value).map { source -> async(Dispatchers.IO) { source.id to read(source) } }.awaitAll()
            }
            val silent = results.filter { !it.second.second }.map { it.first }.toSet()
            val answered = results.any { it.second.second }
            if (answered) put(results.flatMap { it.second.first }, System.currentTimeMillis())
            _state.update { it.copy(silent = silent, failed = !answered && results.isNotEmpty()) }
            return answered
        } finally {
            _state.update { it.copy(loading = false) }
        }
    }

    private suspend fun put(fresh: List<Article>, at: Long) = withContext(Dispatchers.IO) {
        lock.withLock {
            shelf = shelf.copy(articles = merge(shelf.articles, fresh, System.currentTimeMillis()), at = at)
            _state.update { it.copy(articles = shelf.articles, at = at) }
            save()
        }
        onChange()
    }

    private fun save() {
        try {
            val stream = file.startWrite()
            try {
                stream.write(AppJson.encodeToString(Shelf.serializer(), shelf).encodeToByteArray())
                file.finishWrite(stream)
            } catch (e: IOException) {
                file.failWrite(stream)
                throw e
            }
        } catch (e: IOException) {
            Log.w(TAG, "Articles not saved", e)
        }
    }

    private suspend fun read(source: Source): Pair<List<Article>, Boolean> = coroutineScope {
        val known = shelf.found[source.id]
        val feeds = if (known != null) listOf(Feed(known, source.feeds.singleOrNull()?.theme)) else source.feeds
        val lists = feeds.map { feed -> async(Dispatchers.IO) { gate.withPermit { read(source, feed) } } }.awaitAll()
        if (lists.any { it != null }) return@coroutineScope lists.filterNotNull().flatten().distinctBy { it.link } to true
        val feed = seek(source) ?: return@coroutineScope emptyList<Article>() to false
        val articles = read(source, Feed(feed, source.feeds.singleOrNull()?.theme))
        articles.orEmpty() to (articles != null)
    }

    /** Looks for the new address of a feed on the site itself, at most twice a day. */
    private suspend fun seek(source: Source): String? {
        val now = System.currentTimeMillis()
        if (now - (shelf.soughtAt[source.id] ?: 0) < SEEK_MS) return null
        val found = try {
            Discovery.find(source.site)?.feed
        } catch (e: IOException) {
            Log.w(TAG, "${source.name}: ${e.message}")
            // Without a connection nothing was sought: try again next time.
            if (e !is Http.Refused) return null
            null
        }
        lock.withLock {
            shelf = shelf.copy(soughtAt = shelf.soughtAt + (source.id to now), found = if (found != null) shelf.found + (source.id to found) else shelf.found - source.id)
        }
        return found
    }

    /** Null when the feed did not answer. */
    private fun read(source: Source, feed: Feed): List<Article>? = try {
        val answer = Http.get(feed.url, accept = "application/rss+xml, application/atom+xml, application/xml, text/xml")
        val items = Rss.parse(ByteArrayInputStream(answer.bytes)).items
        if (items.isEmpty()) null else items.take(40).map { item ->
            Article(
                title = item.title, source = source.name, sourceId = source.id, link = item.link, time = item.time, image = item.image,
                theme = feed.theme ?: source.category ?: Themes.guess(item.categories, item.link, source.usual),
                summary = item.summary, categories = item.categories,
            )
        }
    } catch (e: IOException) {
        Log.w(TAG, "${source.name}: ${e.message}")
        null
    }

    companion object {
        private const val TAG = "News"
        private const val FRESH_MS = 15 * 60_000L
        private const val SEEK_MS = 12 * 3_600_000L
        private const val KEPT_MS = 5 * 24 * 3_600_000L
        private const val MOST = 1500

        fun merge(old: List<Article>, fresh: List<Article>, now: Long): List<Article> {
            val before = old.associateBy { it.link }
            val dated = fresh.map { article ->
                // Without a date, an article is as old as the first time it was seen.
                val time = if (article.time > 0) article.time else before[article.link]?.time ?: now
                article.copy(time = time.coerceAtMost(now))
            }
            return (dated + old).distinctBy { it.link }.filter { now - it.time < KEPT_MS }.sortedByDescending { it.time }.take(MOST)
        }

        /** The articles of the sources in use, with the category the user gave to each source. */
        fun shown(articles: List<Article>, config: Config): List<Article> {
            val sources = Catalog.chosen(config).associateBy { it.id }
            return articles.mapNotNull { article ->
                val source = sources[article.sourceId] ?: return@mapNotNull null
                val theme = if (source.id in config.moved) config.moved[source.id] else null
                when {
                    source.id !in config.moved -> article
                    theme != null -> article.copy(theme = theme)
                    // Moved to the general media: each article gets its own theme.
                    else -> article.copy(theme = Themes.guess(article.categories, article.link, source.category ?: source.usual))
                }
                // Two media, or two feeds, can carry the very same article.
            }.distinctBy { Tags.plain(it.title) + it.sourceId }
        }
    }
}
