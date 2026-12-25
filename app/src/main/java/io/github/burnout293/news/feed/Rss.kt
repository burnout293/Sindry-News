package io.github.burnout293.news.feed

import java.io.InputStream
import java.io.StringReader
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.SAXParserFactory
import org.jsoup.Jsoup
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Reads RSS and Atom, which news sites write in many ways. */
object Rss {
    data class Item(
        val title: String, val link: String, val time: Long, val image: String?, val summary: String, val categories: List<String>,
    )

    data class Channel(val title: String, val items: List<Item>)

    fun parse(stream: InputStream): Channel {
        val handler = Handler()
        try {
            SAXParserFactory.newInstance().newSAXParser().parse(stream, handler)
        } catch (_: SAXException) {
            // Cut or slightly broken feeds are common: keep what was read before the fault.
        }
        return Channel(handler.name, handler.items)
    }

    private class Handler : DefaultHandler() {
        val items = ArrayList<Item>()
        var name = ""
        private val text = StringBuilder()
        private var inside = false
        private var title = ""
        private var link = ""
        private var date = ""
        private var summary = ""
        private var image: String? = null
        private var imageWidth = -1
        private var categories = LinkedHashSet<String>()

        /** A feed never needs another file: do not let it ask for one. */
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes) {
            text.setLength(0)
            when (qName) {
                "item", "entry" -> {
                    inside = true
                    title = ""; link = ""; date = ""; summary = ""; image = null; imageWidth = -1
                    categories = LinkedHashSet()
                }
                "link" -> if (inside && link.isEmpty() && (attributes.getValue("rel") ?: "alternate") == "alternate") link = attributes.getValue("href").orEmpty()
                "category" -> if (inside) attributes.getValue("term")?.let { categories += clean(it) }
                "enclosure", "media:content", "media:thumbnail" -> if (inside) picture(attributes)
            }
        }

        private fun picture(attributes: Attributes) {
            val url = attributes.getValue("url")?.takeIf { it.startsWith("http") } ?: return
            val type = attributes.getValue("type") ?: attributes.getValue("medium") ?: "image"
            if (!type.startsWith("image")) return
            // Several sizes are often listed: take the largest, within reason for a phone.
            val width = attributes.getValue("width")?.toIntOrNull() ?: 0
            if (image == null || width in (imageWidth + 1)..1400) {
                image = url
                imageWidth = width
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            val value = text.toString().trim()
            text.setLength(0)
            if (!inside) {
                if (qName == "title" && name.isEmpty()) name = clean(value)
                return
            }
            when (qName) {
                "title" -> if (title.isEmpty()) title = clean(value)
                "link" -> if (link.isEmpty()) link = value
                "pubDate", "published", "dc:date" -> date = value
                "updated" -> if (date.isEmpty()) date = value
                "category" -> if (value.isNotEmpty()) categories += clean(value)
                "description", "summary", "content:encoded", "content" -> {
                    if (image == null) image = IMG.find(value)?.groupValues?.get(1)?.replace("&amp;", "&")
                    if (summary.isEmpty()) summary = clean(value).let { if (it.length > 400) it.take(400).substringBeforeLast(' ') + "…" else it }
                }
                "item", "entry" -> {
                    inside = false
                    if (title.isNotEmpty() && link.startsWith("http")) {
                        items += Item(title, secure(link), time(date) ?: 0, image?.let(::secure), summary, categories.filter { it.isNotEmpty() })
                    }
                }
            }
        }
    }

    private fun secure(url: String) = url.trim().replaceFirst("http://", "https://")

    private val IMG = Regex("""<img[^>]+src=["'](https?://[^"']+)["']""")
    private val FORMATS = listOf(
        "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss z", "EEE, d MMM yyyy HH:mm Z", "d MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mmXXX",
    )

    fun time(text: String): Long? {
        for (format in FORMATS) {
            try {
                val reader = SimpleDateFormat(format, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                return (reader.parse(text) ?: continue).time
            } catch (_: ParseException) {
                continue
            }
        }
        return null
    }

    /** Text without markup nor entities. */
    private fun clean(text: String): String {
        if ('<' !in text && '&' !in text) return text.replace(SPACES, " ").trim()
        // Titles are often escaped twice.
        val once = Jsoup.parse(text).text()
        return (if (once.contains('&') && once.contains(';')) Jsoup.parse(once).text() else once).replace(SPACES, " ").trim()
    }

    private val SPACES = Regex("[\\s\\u00A0]+")
}
