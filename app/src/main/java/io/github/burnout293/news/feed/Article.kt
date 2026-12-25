package io.github.burnout293.news.feed

import io.github.burnout293.news.data.Theme
import kotlinx.serialization.Serializable

@Serializable
data class Article(
    val title: String,
    val source: String,
    val sourceId: String,
    /** Also identifies the article. */
    val link: String,
    /** 0 when the feed gives no date. */
    val time: Long,
    val image: String? = null,
    val theme: Theme = Theme.FRANCE,
    val summary: String = "",
    /** Categories written by the media. */
    val categories: List<String> = emptyList(),
)
