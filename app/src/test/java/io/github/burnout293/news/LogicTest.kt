package io.github.burnout293.news

import io.github.burnout293.news.ai.Ai
import io.github.burnout293.news.ai.AiProblem
import io.github.burnout293.news.data.AiChoice
import io.github.burnout293.news.data.AiKind
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.Calm
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Order
import io.github.burnout293.news.data.OwnSource
import io.github.burnout293.news.data.ReadStyle
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Discovery
import io.github.burnout293.news.feed.Http
import io.github.burnout293.news.feed.Kind
import io.github.burnout293.news.feed.NewsRepository
import io.github.burnout293.news.feed.Reader
import io.github.burnout293.news.feed.Rss
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Selection
import io.github.burnout293.news.feed.Tags
import io.github.burnout293.news.feed.Themes
import io.github.burnout293.news.system.Planner
import io.github.burnout293.news.system.Voice
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import io.github.burnout293.news.ui.findSettings
import org.junit.Test

class LogicTest {
    private val hour = 3_600_000L
    private val utc = ZoneId.of("UTC")

    /** A Monday, at noon. */
    private val now = LocalDateTime.of(2026, 3, 2, 12, 0).atZone(utc).toInstant().toEpochMilli()

    private fun article(title: String, source: String = "Média A", hours: Double = 1.0, theme: Theme = Theme.FRANCE, categories: List<String> = emptyList()) =
        Article(title, source, source, "https://example.org/" + Tags.key(title + source).replace(' ', '-'), now - (hours * hour).toLong(), theme = theme, categories = categories)

    private fun feed(articles: List<Article>, config: Config, scope: Scope = Scope.All, read: Set<String> = emptySet()) =
        Selection.feed(articles, config, read, scope, now, utc).map { it.article.title }

    /* Tags */

    @Test
    fun tagsIgnoreAccentsAndPlurals() {
        assertEquals(Tags.key("Élections"), Tags.key("election"))
        val hay = Tags.haystack(article("Les élections approchent"))
        assertTrue(Tags.matches(hay, Tags.key("Élection")))
        assertFalse("a tag is a whole word", Tags.matches(Tags.haystack(article("Le chatelain")), Tags.key("chat")))
    }

    @Test
    fun tagsOfAnArticle() {
        val tags = Tags.of(article("La sonde Rosa Luna rejoint Mars pour une mission inédite", categories = listOf("Espace", "France")))
        assertEquals("Espace", tags[0])
        assertTrue(tags.toString(), "Rosa Luna" in tags && "Mars" in tags)
        assertFalse("the theme is no tag", tags.any { it == "France" })
        assertTrue(tags.size <= 8)
    }

    /* What is kept */

    @Test
    fun mutedTagsWordsAndSources() {
        val list = listOf(article("Un match de football"), article("Un concert ce soir", "Média B"), article("Le vote du budget", "Média C"))
        assertEquals(listOf("Le vote du budget"), feed(list, Config(muted = listOf("Football"), blocked = listOf("Média B"))))
        assertEquals(2, feed(list, Config(words = listOf("budg"))).size)
        assertEquals(3, feed(list, Config(words = listOf("  "))).size)
    }

    @Test
    fun hiddenThemesDisappear() {
        val list = listOf(article("Un but", theme = Theme.SPORT), article("Une loi"))
        assertEquals(listOf("Une loi"), feed(list, Config(hiddenThemes = setOf(Theme.SPORT))))
    }

    @Test
    fun readArticlesHiddenOnlyWhenAsked() {
        val list = listOf(article("Alpha"), article("Beta", hours = 2.0))
        val read = setOf(list[0].link)
        assertEquals(2, feed(list, Config(), read = read).size)
        assertEquals(listOf("Beta"), feed(list, Config(reads = ReadStyle.HIDE), read = read))
    }

    @Test
    fun calmHoursEmptyAllButNotTheTheme() {
        val list = listOf(article("Un but", theme = Theme.SPORT), article("Une loi"))
        val config = Config(calm = listOf(Calm(Theme.SPORT, setOf(1), 9 * 60, 18 * 60)))
        assertEquals(listOf("Une loi"), feed(list, config))
        assertEquals(listOf("Un but"), feed(list, config, Scope.Of(Theme.SPORT)))
    }

    @Test
    fun calmHoursPastMidnight() {
        val calm = Calm(Theme.SPORT, setOf(1), 22 * 60, 7 * 60)
        assertTrue(calm.covers(LocalDateTime.of(2026, 3, 2, 23, 0)))
        assertTrue("the night of Monday ends on Tuesday", calm.covers(LocalDateTime.of(2026, 3, 3, 6, 59)))
        assertFalse(calm.covers(LocalDateTime.of(2026, 3, 3, 7, 0)))
        assertFalse(calm.covers(LocalDateTime.of(2026, 3, 2, 6, 0)))
        assertFalse(calm.covers(LocalDateTime.of(2026, 3, 3, 23, 0)))
    }

    /* Order */

    @Test
    fun orders() {
        val list = listOf(article("Vieux tennis", "Zeta", 6.0), article("Neuf", "Alpha", 1.0), article("Moyen", "Alpha", 3.0))
        assertEquals(listOf("Neuf", "Moyen", "Vieux tennis"), feed(list, Config()))
        assertEquals("a favourite goes up a little", listOf("Neuf", "Vieux tennis", "Moyen"), feed(list, Config(boosted = listOf("Tennis"))))
        assertEquals("Vieux tennis", feed(list, Config(boosted = listOf("Tennis"), order = Order.TASTE))[0])
        assertEquals("Vieux tennis", feed(list, Config(order = Order.SOURCE)).last())
    }

    @Test
    fun sameStoryIsGrouped() {
        val list = listOf(
            article("Séisme au Japon : la ville de Sendai évacuée", "A", 1.0),
            article("Japon : Sendai évacuée après un séisme", "B", 2.0),
            article("Un séisme frappe le Japon, Sendai évacuée", "B", 3.0),
            article("Le Japon gagne la finale de rugby", "C", 4.0),
        )
        val entries = Selection.feed(list, Config(), emptySet(), Scope.All, now, utc)
        assertEquals(listOf("B"), entries[0].also.map { it.source })
        assertEquals("one medium is not grouped with itself", 3, entries.size)
        assertEquals(4, Selection.feed(list, Config(group = false), emptySet(), Scope.All, now, utc).size)
        assertEquals("most told first", list[0], Selection.top(entries.reversed(), now)[0])
    }

    @Test
    fun followedSubjectAndSearch() {
        val list = listOf(article("Le climat se réchauffe"), article("Un but en finale", theme = Theme.SPORT))
        assertEquals(listOf("Le climat se réchauffe"), feed(list, Config(), Scope.Subject("Climat")))
        assertEquals(1, Selection.search(list, Config(), "rechauff clim").size)
        assertEquals("the source counts", 2, Selection.search(list, Config(), "média").size)
        assertEquals(0, Selection.search(list, Config(), "  ").size)
    }

    /* Articles kept from one time to the next */

    @Test
    fun mergeKeepsDatesAndForgetsOldArticles() {
        val undated = article("Sans date").copy(time = 0)
        val first = NewsRepository.merge(emptyList(), listOf(undated), now - 2 * hour)
        assertEquals(now - 2 * hour, NewsRepository.merge(first, listOf(undated), now)[0].time)
        assertEquals("never in the future", now, NewsRepository.merge(emptyList(), listOf(article("Futur", hours = -5.0)), now)[0].time)
        assertTrue(NewsRepository.merge(listOf(article("Vieux", hours = 200.0)), emptyList(), now).isEmpty())
    }

    @Test
    fun movedSourceChangesTheme() {
        val source = Catalog.all(Config()).first { Catalog.isOn(it, Config()) }
        val own = article("Un titre", source.name).copy(sourceId = source.id)
        assertEquals(Theme.FRANCE, NewsRepository.shown(listOf(own), Config())[0].theme)
        assertEquals(Theme.TECH, NewsRepository.shown(listOf(own), Config(moved = mapOf(source.id to Theme.TECH)))[0].theme)
        assertTrue(NewsRepository.shown(listOf(own), Config(switches = mapOf(source.id to false))).isEmpty())
    }

    @Test
    fun catalogueIsSound() {
        val config = Config(region = "Bretagne", own = listOf(OwnSource("own:x", "Mon site", "https://example.org/feed")))
        val all = Catalog.all(config)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(all.flatMap { it.feeds }.all { it.url.startsWith("https://") })
        assertEquals(18, Catalog.regions.size)
        assertTrue(Catalog.chosen(config).any { it.id == Catalog.LOCAL } && Catalog.chosen(config).any { it.id == "own:x" })
        assertFalse(Catalog.chosen(Config()).any { it.id == Catalog.LOCAL })
    }

    /* Backup */

    @Test
    fun backupLeavesTheAiOut() {
        val config = Config(ai = AiChoice(AiKind.MISTRAL, "un-modele"), muted = listOf("Football"), moved = mapOf("france24" to null), calm = listOf(Calm(Theme.SPORT, setOf(1, 2), 0, 60)))
        val text = AppJson.encodeToString(Config.serializer(), config.portable())
        assertFalse(text, text.contains("un-modele"))
        val back = AppJson.decodeFromString(Config.serializer(), text)
        assertEquals(Config.APP, back.app)
        assertEquals(config.copy(ai = null, app = Config.APP), back)
    }

    /* Feeds */

    @Test
    fun readsRss() {
        val feed = """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel><title>Un média - Toute l'info</title>
            <item><title><![CDATA[L&#039;été &amp; la mer]]></title><link>http://example.org/a</link><pubDate>Mon, 02 Mar 2026 10:00:00 GMT</pubDate>
            <description>&lt;p&gt;Un &lt;b&gt;résumé&lt;/b&gt;.&lt;/p&gt;</description><category>Climat</category>
            <media:content url="https://example.org/s.jpg" width="300"/><media:content url="https://example.org/l.jpg" width="1200"/><media:content url="https://example.org/xl.jpg" width="4000"/></item>
            <item><title>Sans lien</title></item><item><title>Coupé"""
        val channel = Rss.parse(feed.byteInputStream())
        val item = channel.items.single()
        assertEquals("L'été & la mer", item.title)
        assertEquals("https://example.org/a", item.link)
        assertEquals("Un résumé.", item.summary)
        assertEquals("https://example.org/l.jpg", item.image)
        assertEquals(listOf("Climat"), item.categories)
        assertEquals(now - 2 * hour, item.time)
        assertEquals("Un média", Discovery.name(channel.title, "https://example.org/feed"))
    }

    @Test
    fun readsAtom() {
        val feed = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Blog</title><entry><title>Un billet</title><link rel="self" href="https://example.org/self"/><link href="https://example.org/billet"/>
            <updated>2026-03-02T12:00:00+01:00</updated><summary>Texte</summary><category term="Tech"/></entry></feed>"""
        val item = Rss.parse(feed.byteInputStream()).items.single()
        assertEquals("https://example.org/billet", item.link)
        assertEquals(now - hour, item.time)
        assertEquals(listOf("Tech"), item.categories)
    }

    @Test
    fun feedCannotReadAFile() {
        val feed = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY f SYSTEM "file:///etc/hostname">]><rss><channel><item><title>A&f;B</title><link>https://example.org/a</link></item></channel></rss>"""
        assertTrue(Rss.parse(feed.byteInputStream()).items.all { it.title == "AB" })
    }

    @Test
    fun guessesThemes() {
        assertEquals(Theme.SPORT, Themes.guess(listOf("Football"), "https://example.org/x", Theme.FRANCE))
        assertEquals(Theme.ECONOMY, Themes.guess(emptyList(), "https://example.org/fr/economie/un-titre", Theme.FRANCE))
        assertEquals(Theme.WORLD, Themes.guess(emptyList(), "https://example.org/un-titre-sur-le-sport", Theme.WORLD))
    }

    @Test
    fun completesAddresses() {
        assertEquals("https://example.org", Discovery.address(" example.org "))
        assertEquals("https://example.org/a", Discovery.address("http://example.org/a"))
        assertNull(Discovery.address("un site"))
        assertNull(Discovery.address("bonjour"))
        val page = """<html><head><link rel="alternate" type="application/rss+xml" title="Comments" href="/c"><link rel="alternate" type="application/rss+xml" href="/feed"></head></html>"""
        assertEquals(listOf("https://example.org/feed"), Discovery.feeds(page.toByteArray(), "https://example.org/"))
    }

    /* Text of an article */

    private val long = "Une phrase assez longue pour compter, avec des virgules, et de quoi remplir un paragraphe entier sans difficulté aucune. "

    @Test
    fun readsTheTextOnly() {
        val html = """<html><body><nav><p>${long}Menu</p></nav><article><h1>Titre</h1><div class="content"><p>${long.repeat(3)}Un.</p><h2>Suite</h2><p>${long.repeat(3)}Deux.</p>
            <div class="newsletter"><p>Abonne-toi à notre lettre, elle est vraiment très bien, chaque matin.</p></div><p>Lire aussi : autre chose</p><p>Une extension de votre navigateur semble bloquer le chargement du lecteur vidéo. Pour pouvoir regarder ce contenu, vous devez la désactiver.</p><blockquote>Une citation</blockquote>
            <img src="/i.jpg" width="800"></div></article><footer><p>$long</p></footer><script>alert(1)</script></body></html>"""
        val page = Reader.read(html, article("Titre"))
        assertEquals(listOf(Kind.TEXT, Kind.HEADING, Kind.TEXT, Kind.QUOTE, Kind.IMAGE), page.blocks.map { it.kind })
        assertEquals("https://example.org/i.jpg", page.blocks.last().url)
        assertFalse(page.short)
        assertTrue(Voice.parts(page).size > 6)
    }

    @Test
    fun saysWhenTheTextIsShort() {
        val page = Reader.read("<html><body><p>Réservé aux abonnés.</p></body></html>", article("Titre").copy(summary = "Le résumé donné par le flux, plus long que la page."))
        assertTrue(page.short)
        assertEquals("Le résumé donné par le flux, plus long que la page.", page.blocks.single().text)
    }

    /* The morning */

    @Test
    fun nextMorning() {
        val at = LocalDateTime.of(2026, 3, 2, 7, 0)
        assertEquals(LocalDateTime.of(2026, 3, 2, 7, 30).atZone(utc).toInstant().toEpochMilli(), Planner.next(450, at, utc))
        assertEquals(LocalDateTime.of(2026, 3, 3, 7, 30).atZone(utc).toInstant().toEpochMilli(), Planner.next(450, at.plusMinutes(30), utc))
    }

    /* AI */

    private val claude = AiChoice(AiKind.CLAUDE, "modele")
    private val two = listOf(article("Un"), article("Deux"))

    @Test
    fun speaksToClaude() {
        var seen: Triple<String, Map<String, String>, String>? = null
        val ai = Ai { url, headers, body ->
            seen = Triple(url, headers, body)
            """{"stop_reason":"end_turn","content":[{"type":"thinking","thinking":""},{"type":"text","text":"prêt"}]}"""
        }
        assertEquals("prêt", ai.ask(claude, "cle", "Bonjour"))
        assertEquals("https://api.anthropic.com/v1/messages", seen!!.first)
        assertEquals("cle", seen.second["x-api-key"])
        assertNotNull(seen.second["anthropic-version"])
        assertTrue(seen.third, seen.third.contains("max_tokens"))
        assertFalse("the key is only in the headers", seen.third.contains("cle\""))
        assertThrows(AiProblem::class.java) { Ai { _, _, _ -> """{"stop_reason":"refusal","content":[]}""" }.ask(claude, "cle", "?") }
    }

    @Test
    fun speaksToTheOthers() {
        val urls = ArrayList<String>()
        val ai = Ai { url, headers, _ ->
            urls += url + " " + headers["Authorization"]
            """{"choices":[{"message":{"content":"prêt"}}]}"""
        }
        ai.ask(AiChoice(AiKind.MISTRAL, "m"), "cle", "?")
        ai.ask(AiChoice(AiKind.OTHER, "m", "https://example.org/v1/"), "", "?")
        ai.ask(AiChoice(AiKind.OTHER, "m", "https://example.org/v1/chat/completions"), "", "?")
        assertEquals(listOf("https://api.mistral.ai/v1/chat/completions Bearer cle", "https://example.org/v1/chat/completions null", "https://example.org/v1/chat/completions null"), urls)
    }

    @Test
    fun explainsWhatWentWrong() {
        fun said(code: Int, body: String = "") = assertThrows(AiProblem::class.java) { Ai { _, _, _ -> throw Http.Refused(code, body) }.ask(claude, "cle", "?") }.message!!
        assertTrue(said(401).contains("clé"))
        assertTrue(said(429).contains("crédit"))
        assertTrue(said(400, """{"error":{"message":"credit balance"}}""").contains("credit balance"))
        assertTrue(assertThrows(AiProblem::class.java) { Ai { _, _, _ -> "<html>" }.ask(claude, "cle", "?") }.message!!.contains("adresse"))
    }

    @Test
    fun readsSummaries() {
        val answer = "Voici :\n```json\n{\"intro\":\"Le tout\",\"points\":[{\"name\":\"Sujet\",\"text\":\"Une phrase.\",\"articles\":[2,\"1\",9]},{\"name\":\"Vide\"}]}\n```"
        val summary = Ai.parse(answer, two, "Claude", now)
        assertEquals("Le tout", summary.intro)
        assertEquals(listOf(two[1], two[0]), summary.points.single().articles)
        assertEquals("plain text is shown as it is", "Juste une phrase.", Ai.parse("Juste une phrase.", two, "Claude", now).intro)
        assertThrows(AiProblem::class.java) { Ai.parse("{\"points\":[]}", two, "Claude", now) }
        assertTrue(Ai.question(two).contains("2. [France, Média A] Deux"))
    }

    @Test
    fun settingsAreFoundByAnyWord() {
        fun first(query: String) = findSettings(query).first().name
        assertEquals("Goûts et filtres", first("gout"))
        assertEquals("Mises à jour", first("MISE A JOUR"))
        assertEquals("Wi-Fi seulement", first("wifi"))
        assertEquals("Wi-Fi seulement", first("Wi-Fi"))
        assertEquals("Mots bloqués", first("mot bloque"))
        assertEquals("Heures calmes", first("heures calmes"))
        assertEquals("Taille du texte", first("police"))
        // Pages, sections, settings, then explanations.
        assertEquals(listOf("Notifications et calme", "Notifications"), findSettings("notif").map { it.name }.take(2))
        assertTrue(findSettings("  ").isEmpty() && findSettings("zzz").isEmpty())
    }
}
