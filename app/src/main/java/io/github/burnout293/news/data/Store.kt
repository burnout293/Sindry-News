package io.github.burnout293.news.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import io.github.burnout293.news.feed.Article
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** A value kept in one JSON file, written a moment after each change. */
class Kept<T>(private val file: File, private val format: KSerializer<T>, private val fresh: T, scope: CoroutineScope) {
    private val atomic = AtomicFile(file)
    private var written = load()
    private val _value = MutableStateFlow(written)
    val value: StateFlow<T> = _value.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            // Compared rather than skipping the first value: a change can come before this starts to look.
            _value.collectLatest { latest ->
                if (latest == written) return@collectLatest
                delay(250)
                withContext(NonCancellable) {
                    save(latest)
                    written = latest
                }
            }
        }
    }

    fun edit(change: (T) -> T) = _value.update(change)

    private fun load(): T = try {
        if (file.exists()) AppJson.decodeFromString(format, atomic.readFully().decodeToString()) else fresh
    } catch (e: Exception) {
        Log.w(TAG, "${file.name} is unreadable, starting afresh", e)
        // Kept aside: the app must start, but the user's choices must not vanish.
        file.copyTo(File(file.path + ".unreadable"), overwrite = true)
        fresh
    }

    private fun save(value: T) {
        try {
            val stream = atomic.startWrite()
            try {
                stream.write(AppJson.encodeToString(format, value).encodeToByteArray())
                atomic.finishWrite(stream)
            } catch (e: IOException) {
                atomic.failWrite(stream)
                throw e
            }
        } catch (e: IOException) {
            Log.e(TAG, "${file.name} not saved", e)
        }
    }

    private companion object {
        const val TAG = "Kept"
    }
}

/** Everything the user chose or kept. */
class Store(context: Context, scope: CoroutineScope) {
    private val settings = Kept(File(context.filesDir, "news.json"), Config.serializer(), Config(), scope)
    private val savedArticles = Kept(File(context.filesDir, "saved.json"), ListSerializer(Article.serializer()), emptyList(), scope)
    private val readLinks = Kept(File(context.filesDir, "read.json"), ListSerializer(String.serializer()), emptyList(), scope)

    val config: StateFlow<Config> = settings.value
    val saved: StateFlow<List<Article>> = savedArticles.value

    /** Links of the articles already opened, the latest first. */
    val read: StateFlow<List<String>> = readLinks.value

    fun edit(change: (Config) -> Config) = settings.edit(change)

    /** True when the article is now saved, false when it was removed. */
    fun toggleSaved(article: Article): Boolean {
        val had = saved.value.any { it.link == article.link }
        savedArticles.edit { list -> if (had) list.filter { it.link != article.link } else listOf(article) + list }
        return !had
    }

    fun markRead(link: String) = readLinks.edit { (listOf(link) + (it - link)).take(3000) }

    fun export(): String = AppJson.encodeToString(Config.serializer(), config.value.portable())

    /** False when [text] is not a backup of this app; nothing changes then. */
    fun restore(text: String): Boolean {
        val backup = try {
            AppJson.decodeFromString(Config.serializer(), text)
        } catch (_: IllegalArgumentException) {
            return false
        }
        if (backup.app != Config.APP || !backup.sound()) return false
        settings.edit { backup.copy(ai = it.ai) }
        return true
    }
}
