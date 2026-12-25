package io.github.burnout293.news.feed

import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Order
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.data.Theme
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.min

/** An article of the feed, with the other media that tell the same story. */
data class Entry(val article: Article, val also: List<Article> = emptyList())

/** What part of the feed is on screen. */
sealed interface Scope {
    data object All : Scope
    data class Of(val theme: Theme) : Scope
    data class Subject(val tag: String) : Scope
}

/** Chooses, sorts and groups the articles. Nothing here depends on Android. */
object Selection {
    /** Articles the user agreed to see, whatever the scope. */
    fun kept(articles: List<Article>, config: Config): List<Article> {
        val muted = config.muted.map(Tags::key)
        val words = config.words.map(Tags::plain).filter { it.isNotEmpty() }
        val blocked = config.blocked.map(Tags::plain).toSet()
        return articles.filter { article ->
            if (article.theme in config.hiddenThemes || Tags.plain(article.source) in blocked) return@filter false
            if (words.isNotEmpty()) {
                val title = " " + Tags.plain(article.title) + " "
                if (words.any { title.contains(" $it") }) return@filter false
            }
            if (muted.isEmpty()) return@filter true
            val haystack = Tags.haystack(article)
            muted.none { Tags.matches(haystack, it) }
        }
    }

    fun feed(articles: List<Article>, config: Config, read: Set<String>, scope: Scope, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Entry> {
        val kept = kept(articles, config).filter { config.reads != ReadStyle.HIDE || it.link !in read }
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
        val asleep = config.calm.filter { it.covers(time) }.map { it.theme }.toSet()
        val chosen = when (scope) {
            Scope.All -> kept.filter { it.theme !in asleep }
            is Scope.Of -> kept.filter { it.theme == scope.theme }
            is Scope.Subject -> Tags.key(scope.tag).let { key -> kept.filter { Tags.matches(Tags.haystack(it), key) } }
        }
        val sorted = sort(chosen, config, now)
        return if (config.group) group(sorted) else sorted.map { Entry(it) }
    }

    fun sort(articles: List<Article>, config: Config, now: Long): List<Article> {
        val boosted = config.boosted.map(Tags::key)
        val liked = if (boosted.isEmpty()) emptySet() else articles.filter { article ->
            val haystack = Tags.haystack(article)
            boosted.any { Tags.matches(haystack, it) }
        }.map { it.link }.toSet()
        // A favourite tag makes an article three times younger: it goes up a little, without staying on top.
        fun age(article: Article) = (now - article.time).coerceAtLeast(0) / if (article.link in liked) 3 else 1
        return when (config.order) {
            Order.RECENT -> articles.sortedBy(::age)
            Order.TASTE -> articles.sortedWith(compareBy({ it.link !in liked }, { -it.time }))
            Order.SOURCE -> articles.sortedWith(compareBy({ Tags.plain(it.source) }, { -it.time }))
        }
    }

    private const val SAME_STORY_MS = 36 * 3_600_000L

    /** Puts the same story told by several media under the first one. Compares titles only, so it can miss some. */
    fun group(sorted: List<Article>): List<Entry> {
        val words = sorted.map { Tags.strong(it.title) }
        val byWord = HashMap<String, MutableList<Int>>()
        val leader = IntArray(sorted.size) { it }
        val others = HashMap<Int, MutableList<Article>>()
        sorted.forEachIndexed { i, article ->
            val shared = HashMap<Int, Int>()
            words[i].forEach { word -> byWord[word]?.forEach { shared.merge(it, 1, Int::plus) } }
            val twin = shared.entries.filter { (j, count) ->
                count >= 3 && count >= .5 * min(words[i].size, words[j].size) && kotlin.math.abs(sorted[j].time - article.time) < SAME_STORY_MS
            }.maxByOrNull { it.value }?.key
            if (twin != null) {
                val head = leader[twin]
                // Two articles of one medium are two articles, not the same one twice.
                val sources = others[head].orEmpty().map { it.source } + sorted[head].source
                if (article.source !in sources) {
                    leader[i] = head
                    others.getOrPut(head) { ArrayList() } += article
                }
            }
            words[i].forEach { byWord.getOrPut(it) { ArrayList() } += i }
        }
        return sorted.indices.filter { leader[it] == it }.map { Entry(sorted[it], others[it].orEmpty()) }
    }

    fun search(articles: List<Article>, config: Config, query: String): List<Article> {
        val parts = Tags.plain(query).split(' ').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        return kept(articles, config).filter { article ->
            val text = Tags.plain(article.title + " " + article.source + " " + article.theme.label + " " + article.categories.joinToString(" ") + " " + article.summary)
            parts.all(text::contains)
        }.sortedByDescending { it.time }
    }

    /** The morning titles: what most media talk about first, then the latest. */
    fun top(entries: List<Entry>, now: Long, count: Int = 5): List<Article> {
        val day = entries.filter { now - it.article.time < 24 * 3_600_000L }.ifEmpty { entries }
        return day.sortedWith(compareBy({ -it.also.size }, { -it.article.time })).take(count).map { it.article }
    }
}
