package io.github.burnout293.news.feed

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import org.jsoup.Jsoup

/** Finds the feed of a site from any of its addresses. */
object Discovery {
    data class Found(val name: String, val feed: String)

    private val USUAL = listOf("/feed", "/rss", "/rss.xml", "/feed.xml", "/atom.xml", "/index.xml")
    private const val ACCEPT = "application/rss+xml, application/atom+xml, application/xml, text/xml, text/html;q=0.8, */*;q=0.5"

    /** The address as typed, made complete; null when it cannot be one. */
    fun address(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty() || text.any(Char::isWhitespace)) return null
        val full = if ("://" in text) text else "https://$text"
        return try {
            val uri = URI(full)
            if (uri.scheme in setOf("http", "https") && uri.host?.contains('.') == true) full.replaceFirst("http://", "https://") else null
        } catch (_: URISyntaxException) {
            null
        }
    }

    /** Throws when the site does not answer; null when it answers but has no feed. */
    fun find(address: String): Found? {
        val page = Http.get(address, accept = ACCEPT)
        read(page)?.let { return it }
        val listed = feeds(page.bytes, page.address)
        val root = URI(page.address).let { "https://${it.authority}" }
        for (candidate in (listed.take(4) + USUAL.map { root + it }).distinct()) {
            try {
                read(Http.get(candidate, accept = ACCEPT))?.let { return it.copy(feed = candidate) }
            } catch (_: IOException) {
                continue
            }
        }
        return null
    }

    /** Feeds announced by a page, without those of the comments. */
    fun feeds(page: ByteArray, address: String): List<String> =
        Jsoup.parse(ByteArrayInputStream(page), null, address).select("link[rel~=(?i)alternate][type~=(?i)(rss|atom)]")
            .filter { "comment" !in (it.attr("title") + it.attr("href")).lowercase() }
            .map { it.absUrl("href") }.filter { it.startsWith("http") }

    private fun read(answer: Http.Answer): Found? {
        val start = answer.bytes.decodeToString(0, minOf(answer.bytes.size, 1500)).lowercase()
        if ("<rss" !in start && "<feed" !in start && "<rdf" !in start) return null
        val channel = Rss.parse(ByteArrayInputStream(answer.bytes))
        if (channel.items.isEmpty()) return null
        return Found(name(channel.title, answer.address), answer.address)
    }

    /** "France 24 - Infos, news & actualités" is just "France 24". */
    fun name(title: String, address: String): String {
        val short = title.split(" - ", " | ", " – ", " : ", " — ").first().trim()
        return short.takeIf { it.length in 2..30 } ?: URI(address).host.removePrefix("www.")
    }
}
