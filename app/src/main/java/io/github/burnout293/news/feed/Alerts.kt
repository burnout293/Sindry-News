package io.github.burnout293.news.feed

import io.github.burnout293.news.data.Alert
import io.github.burnout293.news.data.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** What the articles notifications remember from one check to the next. */
@Serializable
data class Watch(
    /** Links already there at the last check; null before the first one. */
    val known: Set<String>? = null,
    /** Links of the stories already told, or big already when the watch began. */
    val told: Set<String> = emptySet(),
    val day: String = "",
    /** Notifications sent that [day]. */
    val sent: Int = 0,
)

/** An article worth a notification. [why] names the subject or counts the media. */
data class Told(val article: Article, val alert: Alert, val why: String)

/** Chooses the articles to tell the user about. Nothing here depends on Android. */
object Alerts {
    private const val HOUR = 3_600_000L

    /** Older articles are no news: a source may publish its archives. */
    private const val FRESH_MS = 6 * HOUR
    private const val TOGETHER_MS = 12 * HOUR
    private const val BIG = 3

    /**
     * [entries]: the feed the user agreed to see, grouped. [all]: every link on the phone.
     * With [quiet] nothing is told, but all of it counts as seen.
     */
    fun check(watch: Watch, entries: List<Entry>, all: Set<String>, read: Set<String>, config: Config, now: Long, quiet: Boolean = false, zone: ZoneId = ZoneId.systemDefault()): Pair<Watch, List<Told>> {
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
        val today = time.toLocalDate().toString()
        val sent = if (watch.day == today) watch.sent else 0
        val silent = quiet || watch.known == null || asleep(config, time)
        val told = HashSet(watch.told)
        val found = ArrayList<Told>()
        val subjects = config.followed.map { it to Tags.key(it) }
        for (entry in entries) {
            val story = listOf(entry.article) + entry.also
            if (story.any { it.link in told }) continue
            val media = story.filter { now - it.time < TOGETHER_MS }.map { it.source }.distinct().size
            val big = media >= BIG
            // Remembered even when nobody asked: switching this on must not bring back yesterday's events.
            if (big) told += entry.article.link
            if (silent || story.any { it.link in read }) continue
            val fresh = story.filter { it.link !in watch.known.orEmpty() && now - it.time < FRESH_MS }
            if (fresh.isEmpty()) continue
            fun subject(article: Article) = Tags.haystack(article).let { text -> subjects.firstOrNull { (_, key) -> Tags.matches(text, key) }?.first }
            val followed = if (Alert.SUBJECT in config.alerts) fresh.firstOrNull { subject(it) != null } else null
            val chosen = if (Alert.MEDIA in config.alerts) fresh.firstOrNull { it.sourceId in config.alertSources } else null
            found += when {
                big && Alert.BIG in config.alerts -> Told(entry.article, Alert.BIG, "$media médias en parlent")
                followed != null -> Told(followed, Alert.SUBJECT, subject(followed).orEmpty())
                chosen != null -> Told(chosen, Alert.MEDIA, chosen.source)
                else -> continue
            }
        }
        // The events first, then the subjects, then the rest: what the limit cuts matters least.
        val room = if (config.alertMost == 0) found.size else (config.alertMost - sent).coerceAtLeast(0)
        val kept = found.sortedWith(compareBy({ it.alert }, { -it.article.time })).take(room)
        told += found.map { it.article.link }
        return Watch(all, told intersect all, today, sent + kept.size) to kept
    }

    fun asleep(config: Config, time: LocalDateTime): Boolean {
        if (!config.quiet || config.quietFrom == config.quietTo) return false
        val minute = time.hour * 60 + time.minute
        return if (config.quietFrom < config.quietTo) minute in config.quietFrom until config.quietTo else minute >= config.quietFrom || minute < config.quietTo
    }
}
