package io.github.burnout293.news.feed

import java.io.ByteArrayInputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Serializable
enum class Kind { TEXT, HEADING, QUOTE, ITEM, IMAGE }

@Serializable
data class Block(val kind: Kind, val text: String = "", val url: String = "")

/** The text of an article, without the page around it. */
@Serializable
data class Page(val title: String, val blocks: List<Block>, /** The medium only gave its beginning. */ val short: Boolean = false) {
    val length: Int get() = blocks.filter { it.kind != Kind.IMAGE }.sumOf { it.text.length }
}

/** Finds the article in a web page. */
object Reader {
    private const val ENOUGH = 500
    private val AROUND = Regex(
        "comment|share|social|promo|newsletter|related|sidebar|side-bar|cookie|consent|advert|\\bads?\\b|outbrain|taboola|breadcrumb|recommend|subscribe|" +
            "abonnement|popin|modal|banner|partag|read-more|readmore|a-lire|author-bio|toolbar|menu|playlist|skip-link|\\btags?\\b|metadata|copyright|a2a_",
        RegexOption.IGNORE_CASE,
    )
    private val ASIDE = Regex("^(lire aussi|à lire aussi|a lire aussi|lire également|à voir aussi|voir aussi|publicité|la suite après|cet article est réservé|partager|écouter l|une extension de votre navigateur semble bloquer)", RegexOption.IGNORE_CASE)

    fun read(html: ByteArray, article: Article): Page = read(Jsoup.parse(ByteArrayInputStream(html), null, article.link), article)

    fun read(html: String, article: Article): Page = read(Jsoup.parse(html, article.link), article)

    private fun read(page: Document, article: Article): Page {
        // Read before scripts are removed: many media also give their text there.
        val written = page.select("script[type=application/ld+json]").firstNotNullOfOrNull { body(it.data()) }
        clean(page)
        var blocks = main(page)?.let { blocks(it, article) }.orEmpty()
        if (written != null && written.length > 1.3 * blocks.sumOf { it.text.length }) {
            val text = if ('<' in written) Jsoup.parse(written).apply { select("br").before("\n") }.wholeText() else written
            blocks = text.split(Regex("\\n+")).map(String::trim).filter { it.isNotEmpty() }.map { Block(Kind.TEXT, it) }
        }
        val length = blocks.sumOf { it.text.length }
        if (length < article.summary.length) blocks = listOf(Block(Kind.TEXT, article.summary))
        if (article.image != null && blocks.take(2).none { it.kind == Kind.IMAGE }) blocks = listOf(Block(Kind.IMAGE, url = article.image)) + blocks
        return Page(article.title, blocks, short = length < ENOUGH)
    }

    private fun clean(page: Document) {
        page.select("script, style, noscript, nav, aside, footer, form, iframe, button, svg, template, video, audio, select, [hidden], [aria-hidden=true], [role=navigation]").remove()
        val whole = page.select("p").sumOf { it.text().length }
        page.body().select("div, section, ul, ol, p, span, header, a").filter { element ->
            AROUND.containsMatchIn(element.className() + " " + element.id()) && element.select("p").sumOf { it.text().length } * 5 < whole * 2
        }.forEach { it.remove() }
    }

    private fun size(element: Element) = element.select("p").sumOf { it.text().length }

    private fun main(page: Document): Element? {
        page.select("[itemprop=articleBody]").maxByOrNull(::size)?.takeIf { size(it) > ENOUGH }?.let { return it }
        val scores = LinkedHashMap<Element, Double>()
        page.select("p").forEach { paragraph ->
            val text = paragraph.text()
            if (text.length < 40 || links(paragraph) > .5) return@forEach
            val score = 1 + text.count { it == ',' } + minOf(text.length / 100, 3)
            paragraph.parent()?.let { parent ->
                scores.merge(parent, score.toDouble(), Double::plus)
                parent.parent()?.let { scores.merge(it, score / 2.0, Double::plus) }
            }
        }
        var best = scores.maxByOrNull { (element, score) -> score * (1 - links(element)) }?.key ?: return page.selectFirst("article")
        // An article cut in sections: take what holds them all, but never the whole page.
        while (true) {
            val parent = best.parent() ?: break
            if (parent.tagName() in setOf("body", "html", "main") || size(parent) < 1.25 * size(best)) break
            best = parent
        }
        return best
    }

    /** Part of the text that is made of links. */
    private fun links(element: Element): Double {
        val length = element.text().length
        return if (length == 0) 0.0 else element.select("a").sumOf { it.text().length }.toDouble() / length
    }

    private fun blocks(main: Element, article: Article): List<Block> {
        val blocks = ArrayList<Block>()
        fun text(kind: Kind, element: Element) {
            val text = element.text().trim()
            if (text.length < 2 || ASIDE.containsMatchIn(text) || text == article.title) return
            if (links(element) > .7 && text.length < 160) return
            if (blocks.none { it.text == text }) blocks += Block(kind, text)
        }
        fun image(element: Element) {
            val url = picture(element) ?: return
            if (blocks.none { it.url == url }) blocks += Block(Kind.IMAGE, url = url)
        }
        fun walk(element: Element) {
            when (element.tagName()) {
                "p" -> {
                    element.select("img").forEach(::image)
                    text(Kind.TEXT, element)
                }
                "h2", "h3", "h4" -> text(Kind.HEADING, element)
                "blockquote" -> text(Kind.QUOTE, element)
                "li" -> text(Kind.ITEM, element)
                "img" -> image(element)
                "figcaption", "h1", "table" -> Unit
                else -> {
                    // Text written straight in a block, without paragraphs.
                    if (element.ownText().length > 80) text(Kind.TEXT, element) else element.children().forEach(::walk)
                }
            }
        }
        main.children().forEach(::walk)
        // A heading with nothing under it announced something that was removed.
        while (blocks.lastOrNull()?.kind == Kind.HEADING) blocks.removeAt(blocks.lastIndex)
        return blocks
    }

    private fun picture(image: Element): String? {
        val width = image.attr("width").toIntOrNull()
        if (width != null && width < 120) return null
        val sets = listOf(image.attr("srcset"), image.attr("data-srcset")).firstOrNull { it.isNotBlank() }
        val large = sets?.split(Regex(",\\s+"))?.mapNotNull { part ->
            val (url, size) = part.trim().split(Regex("\\s+")).let { it[0] to (it.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: 0) }
            if (size <= 1400) url to size else null
        }?.maxByOrNull { it.second }?.first
        val url = (listOfNotNull(large) + listOf("data-src", "data-lazy-src", "data-original", "src").map { image.attr(it) }).firstOrNull { it.isNotBlank() && !it.startsWith("data:") } ?: return null
        image.attr("data-chosen", url)
        return image.absUrl("data-chosen").replaceFirst("http://", "https://").takeIf { it.startsWith("https://") && !it.substringBefore('?').endsWith(".svg") }
    }

    private fun body(data: String): String? = try {
        search(Json.parseToJsonElement(data))
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun search(element: JsonElement): String? = when (element) {
        is JsonObject -> (element["articleBody"] as? JsonPrimitive)?.content?.takeIf { it.length > ENOUGH } ?: element["@graph"]?.let(::search)
        is JsonArray -> element.firstNotNullOfOrNull(::search)
        else -> null
    }
}
