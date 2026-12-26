package io.github.burnout293.news.data

import io.github.burnout293.news.feed.Tags

/* What "more", "less" and "hide" change: the same from the app and from the launcher. */

private fun List<String>.with(tags: List<String>) = (this + tags).distinctBy(Tags::key)

private fun List<String>.without(tags: List<String>): List<String> {
    val keys = tags.map(Tags::key).toSet()
    return filter { Tags.key(it) !in keys }
}

fun Config.following(tags: List<String>) = copy(followed = followed.with(tags))
fun Config.more(tags: List<String>) = copy(boosted = boosted.with(tags), muted = muted.without(tags))
fun Config.less(tags: List<String>) = copy(muted = muted.with(tags), boosted = boosted.without(tags))
fun Config.blocking(source: String) = copy(blocked = (blocked + source).distinct())
fun Config.showing(theme: Theme, on: Boolean) = copy(hiddenThemes = if (on) hiddenThemes - theme else hiddenThemes + theme)
