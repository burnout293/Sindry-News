package io.github.burnout293.news

import android.os.Bundle
import androidx.core.os.bundleOf
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Tags
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** What the launcher asks, as it asks it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsApp::class, sdk = [36])
class RemoteTest {
    private val app get() = RuntimeEnvironment.getApplication() as NewsApp
    private val article = Article("Un train de nuit pour Lisbonne", "France 24", "france24", "https://example.org/1", System.currentTimeMillis(), theme = Theme.WORLD)

    /** No source is on, so nothing is asked of real media. */
    @Before
    fun prepare() {
        app.store.edit { config -> config.copy(switches = Catalog.all(config).associate { it.id to false }) }
        app.filesDir.mkdirs()
        File(app.filesDir, "articles.json").writeText("""{"at":${article.time},"articles":[${AppJson.encodeToString(Article.serializer(), article)}]}""")
        shadowOf(app).grantPermissions(app.packageName + ".READ")
    }

    private fun call(method: String, arg: String? = null, extras: Bundle? = null): Bundle =
        app.contentResolver.call(FeedProvider.uri, method, arg, extras)!!

    private fun Bundle.ok() = getBoolean("ok").also { if (!it) assertTrue(getString("message")!!.isNotEmpty()) }

    @Test
    fun strangersAreRefusedBeforeAnything() {
        shadowOf(app).denyPermissions(app.packageName + ".READ")
        val was = app.store.config.value
        for (method in listOf("options", "set_theme", "refresh", "unknown")) {
            assertThrows(SecurityException::class.java) { call(method, "SPORT", bundleOf("on" to false)) }
        }
        assertEquals(was, app.store.config.value)
    }

    @Test
    fun optionsTellTheThemes() {
        assertTrue(call("set_theme", "SPORT", bundleOf("on" to false)).ok())
        val options = call("options")
        assertTrue(options.ok())
        assertEquals(1, options.getInt("version"))
        assertArrayEquals(Theme.entries.map { it.name }.toTypedArray(), options.getStringArray("theme_ids"))
        assertArrayEquals(Theme.entries.map { it.label }.toTypedArray(), options.getStringArray("theme_names"))
        assertEquals(Theme.entries.map { it != Theme.SPORT }, options.getBooleanArray("theme_on")!!.toList())
        for (method in options.getStringArray("methods")!!) assertFalse(call(method).getString("message").orEmpty().contains("Mets-le à jour"))
        assertTrue(call("set_theme", "SPORT", bundleOf("on" to true)).ok())
        assertTrue(app.store.config.value.hiddenThemes.isEmpty())
    }

    @Test
    fun tagsThenLessThenMoreThenUndo() {
        val tags = call("tags", article.link).getStringArray("tags")!!
        assertEquals(Tags.of(article), tags.toList())
        val chosen = bundleOf("tags" to arrayOf(tags[0]))
        assertTrue(call("less", article.link, chosen).ok())
        assertEquals(listOf(tags[0]), app.store.config.value.muted)
        assertTrue(call("more", article.link, chosen).ok())
        assertEquals(listOf(tags[0]), app.store.config.value.boosted)
        assertTrue(app.store.config.value.muted.isEmpty())
        assertTrue(call("undo").ok())
        assertEquals("only the last change is undone", listOf(tags[0]), app.store.config.value.muted)
        assertFalse(call("undo").ok())
    }

    @Test
    fun undoStopsWhenSomethingElseChanged() {
        assertTrue(call("hide_source", "France 24").ok())
        assertEquals(listOf("France 24"), app.store.config.value.blocked)
        app.store.edit { it.copy(group = false) }
        assertFalse(call("undo").ok())
        assertEquals(listOf("France 24"), app.store.config.value.blocked)
    }

    @Test
    fun wrongRequestsNeverThrow() {
        val was = app.store.config.value
        val tags = bundleOf("tags" to arrayOf("Lisbonne"))
        assertFalse(call("tags", "https://example.org/none").ok())
        assertFalse(call("less", "https://example.org/none", tags).ok())
        assertFalse(call("less", article.link).ok())
        assertFalse(call("more", article.link, bundleOf("tags" to arrayOf(" ", "?"))).ok())
        assertFalse(call("more", article.link, bundleOf("tags" to 3)).ok())
        assertFalse(call("hide_source").ok())
        assertFalse(call("set_theme", "NONE", bundleOf("on" to true)).ok())
        assertFalse(call("set_theme", "SPORT").ok())
        assertFalse(call("undo").ok())
        assertFalse("no source is on", call("refresh").ok())
        assertFalse(call("nothing").ok())
        assertEquals(was, app.store.config.value)
    }

    @Test
    fun theLauncherIsToldOfAChange() {
        ShadowLooper.idleMainLooper()
        val before = shadowOf(app.contentResolver).notifiedUris.size
        call("set_theme", "SPORT", bundleOf("on" to false))
        ShadowLooper.idleMainLooper()
        assertTrue(shadowOf(app.contentResolver).notifiedUris.drop(before).any { it.uri == FeedProvider.uri })
    }
}
