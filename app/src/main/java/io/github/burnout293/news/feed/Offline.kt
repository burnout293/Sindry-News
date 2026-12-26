package io.github.burnout293.news.feed

import android.content.Context
import android.util.Log
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.Store
import java.io.File
import java.io.IOException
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

data class OfflineState(
    /** File names of the articles that can be read without a connection. */
    val ready: Set<String> = emptySet(),
    val at: Long = 0,
    val running: Boolean = false,
    /** How many articles of [total] were gone through. */
    val done: Int = 0,
    val total: Int = 0,
    /** What the last download could not get, in a sentence for the user. */
    val problem: String? = null,
) {
    fun has(article: Article) = fileName(article.link) in ready
}

private const val TAG = "Offline"

/** Articles kept on the phone, text and pictures. */
class Offline(
    context: Context, private val store: Store, private val pictures: Pictures,
    private val fetch: (Article) -> Page = { Reader.read(Http.get(it.link, accept = "text/html").bytes, it) },
) {
    private val folder = File(context.filesDir, "offline/pages").apply { mkdirs() }

    /** Its date is the one of the last download, its text what went wrong then. */
    private val stamp = File(context.filesDir, "offline/last")
    private val lock = Mutex()
    private val _state = MutableStateFlow(now())
    val state: StateFlow<OfflineState> = _state.asStateFlow()

    private fun now() = OfflineState(folder.list().orEmpty().toSet(), stamp.lastModified(), problem = if (stamp.exists()) stamp.readText().ifEmpty { null } else null)

    /** The kept text of an article, or null. */
    suspend fun page(article: Article): Page? = withContext(Dispatchers.IO) { open(File(folder, fileName(article.link))) }

    private fun open(file: File): Page? = try {
        if (file.exists()) AppJson.decodeFromString(Page.serializer(), file.readText()) else null
    } catch (_: Exception) {
        file.delete() // Cut while it was written: it will be downloaded again.
        null
    }

    /** The text of an article: the kept one, or read from its site. */
    suspend fun text(article: Article): Page = page(article) ?: withContext(Dispatchers.IO) { fetch(article) }

    /** Keeps the first articles of the feed and all the saved ones, forgets the others. */
    suspend fun download(feed: List<Article>) = lock.withLock {
        _state.update { it.copy(running = true, done = 0, total = 0) }
        try {
            withContext(Dispatchers.IO) {
                val config = store.config.value
                val saved = store.saved.value
                val wanted = ((if (config.offline) feed.take(config.offlineCount) else emptyList()) + saved).distinctBy { it.link }
                _state.update { it.copy(total = wanted.size) }
                val gate = Semaphore(3)
                val results = coroutineScope {
                    wanted.map { article ->
                        async {
                            gate.withPermit { keep(article) }.also { _state.update { it.copy(done = it.done + 1) } }
                        }
                    }.awaitAll()
                }
                tidy(wanted)
                stamp.writeText(problem(results.count { it is Http.Refused }, results.count { it != null && it !is Http.Refused }).orEmpty())
                stamp.setLastModified(System.currentTimeMillis())
            }
        } finally {
            _state.update { now() }
        }
    }

    /** Keeps one article, just saved. */
    suspend fun download(article: Article) = withContext(Dispatchers.IO) {
        keep(article)
        _state.update { it.copy(ready = folder.list().orEmpty().toSet()) }
    }

    /** Null when the article is on the phone, else what went wrong. */
    private fun keep(article: Article): IOException? {
        val file = File(folder, fileName(article.link))
        if (file.exists()) return null
        val page = try {
            fetch(article)
        } catch (e: IOException) {
            Log.w(TAG, "Not downloaded: ${e.message}")
            return e
        }
        (listOfNotNull(article.image) + page.blocks.map { it.url }).filter { it.isNotEmpty() }.distinct().take(8).forEach(pictures::keep)
        val part = File(folder.parentFile, file.name + ".part")
        part.writeText(AppJson.encodeToString(Page.serializer(), page))
        part.renameTo(file)
        return null
    }

    private fun tidy(wanted: List<Article>) {
        val names = wanted.associateBy { fileName(it.link) }
        folder.listFiles().orEmpty().filter { it.name !in names }.forEach { it.delete() }
        pictures.forgetAllBut(names.flatMap { (name, article) -> open(File(folder, name))?.blocks.orEmpty().map { it.url } + listOfNotNull(article.image) }.toSet())
    }

    /** Forgets everything but the saved articles. */
    suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) {
            tidy(store.saved.value)
            val at = stamp.lastModified()
            if (at > 0) {
                stamp.writeText("")
                stamp.setLastModified(at)
            }
        }
        _state.update { it.copy(ready = folder.list().orEmpty().toSet(), problem = null) }
    }

    companion object {
        /** [refused]: the site said no. [lost]: it did not answer. */
        fun problem(refused: Int, lost: Int): String? {
            fun count(n: Int, one: String, many: String) = if (n == 0) null else if (n == 1) "1 article $one" else "$n articles $many"
            val parts = listOfNotNull(count(refused, "refusé par son site", "refusés par leur site"), count(lost, "sans réponse", "sans réponse"))
            return if (parts.isEmpty()) null else parts.joinToString(", ") + "."
        }
    }
}
