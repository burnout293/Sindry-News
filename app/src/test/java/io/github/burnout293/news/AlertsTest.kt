package io.github.burnout293.news

import io.github.burnout293.news.data.Alert
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Alerts
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Selection
import io.github.burnout293.news.feed.Told
import io.github.burnout293.news.feed.Watch
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which articles deserve a notification. */
class AlertsTest {
    private val noon = LocalDateTime.of(2026, 3, 2, 12, 0)
    private fun ms(time: LocalDateTime) = time.toInstant(ZoneOffset.UTC).toEpochMilli()
    private var n = 0
    private fun article(title: String, source: String, at: LocalDateTime = noon.minusMinutes(20)) = Article(title, source, source.lowercase(), "https://example.org/${n++}", ms(at), theme = Theme.WORLD)

    private val everything = Config(alerts = Alert.entries.toSet(), followed = listOf("Climat"), alertSources = setOf("c"), alertMost = 0)
    private var watch = Watch(known = emptySet())
    private fun check(list: List<Article>, config: Config = everything, at: LocalDateTime = noon, read: Set<String> = emptySet()): List<Told> {
        val (next, told) = Alerts.check(watch, Selection.feed(list, config, read, Scope.All, ms(at), ZoneOffset.UTC), list.map { it.link }.toSet(), read, config, ms(at), zone = ZoneOffset.UTC)
        watch = next
        return told
    }

    private fun storm() = listOf("A", "B", "D").map { article("Une tempête historique traverse la Bretagne", it) }

    @Test
    fun theFirstLookTellsNothing() {
        watch = Watch()
        val list = storm() + article("Le climat change", "A")
        assertTrue(check(list).isEmpty())
        assertTrue("nor the next one, without news", check(list).isEmpty())
        assertEquals(listOf(Alert.SUBJECT), check(list + article("Un accord sur le climat", "A")).map { it.alert })
    }

    @Test
    fun eachKindFollowsItsSwitch() {
        val list = storm() + article("Un accord sur le climat", "A") + article("Un musée rouvre", "C") + article("Rien de spécial", "A")
        assertEquals(listOf(Alert.BIG, Alert.SUBJECT, Alert.MEDIA), check(list).map { it.alert })
        for (kind in Alert.entries) {
            watch = Watch(known = emptySet())
            assertEquals(listOf(kind), check(list, everything.copy(alerts = setOf(kind))).map { it.alert })
        }
    }

    @Test
    fun anEventIsToldOnceEvenWhenItGrows() {
        val storm = storm()
        assertTrue(check(storm.take(2)).isEmpty())
        assertEquals("3 médias en parlent", check(storm).single().why)
        assertTrue(check(storm + article("Une tempête historique traverse la Bretagne", "E")).isEmpty())
        // Switched on later, yesterday's event does not come back.
        watch = Watch(known = emptySet())
        check(storm, everything.copy(alerts = setOf(Alert.MEDIA)))
        assertTrue(check(storm + article("Une tempête historique traverse la Bretagne", "E")).isEmpty())
    }

    @Test
    fun quietHoursAreNotCaughtUp() {
        val config = everything.copy(quiet = true, quietFrom = 22 * 60, quietTo = 7 * 60)
        val night = noon.withHour(23)
        val list = listOf(article("Un musée rouvre", "C", night.minusMinutes(5)))
        assertTrue(check(list, config, night).isEmpty())
        assertTrue(check(list, config, night.plusHours(9)).isEmpty())
        assertTrue(Alerts.asleep(config, noon.withHour(6)))
        assertFalse(Alerts.asleep(config, noon.withHour(7)))
        assertTrue(Alerts.asleep(config.copy(quietFrom = 13 * 60, quietTo = 14 * 60), noon.withHour(13)))
        assertFalse(Alerts.asleep(config.copy(quietTo = 22 * 60), night))
    }

    @Test
    fun theLimitKeepsWhatMattersMostAndStartsAgainEachDay() {
        val config = everything.copy(alertMost = 2)
        val list = listOf(article("Un musée rouvre", "C"), article("Un accord sur le climat", "A")) + storm()
        assertEquals(listOf(Alert.BIG, Alert.SUBJECT), check(list, config).map { it.alert })
        val more = list + article("Un pont ferme", "C", noon.plusMinutes(5))
        assertTrue(check(more, config, noon.plusHours(1)).isEmpty())
        val tomorrow = noon.plusDays(1)
        assertEquals(1, check(more + article("Une école ouvre", "C", tomorrow.minusMinutes(5)), config, tomorrow).size)
    }

    @Test
    fun oldReadOrHiddenArticlesStayQuiet() {
        val old = article("Un musée rouvre", "C", noon.minusHours(8))
        val read = article("Un pont ferme", "C")
        val muted = article("Une finale de football", "C")
        assertTrue(check(listOf(old, read, muted), everything.copy(muted = listOf("Football")), read = setOf(read.link)).isEmpty())
    }
}
