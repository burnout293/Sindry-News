package io.github.burnout293.news

import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Intent
import android.net.ConnectivityManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.burnout293.news.data.AiChoice
import io.github.burnout293.news.data.AiKind
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.BriefKind
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Block
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Http
import io.github.burnout293.news.feed.Kind
import io.github.burnout293.news.feed.Offline
import io.github.burnout293.news.feed.Page
import io.github.burnout293.news.system.Planner
import io.github.burnout293.news.tiles.DigestTile
import io.github.burnout293.news.tiles.ListenTile
import io.github.burnout293.news.tiles.MorningTile
import io.github.burnout293.news.tiles.SavedTile
import io.github.burnout293.news.tiles.Tiles
import io.github.burnout293.news.tiles.TripTile
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowNetwork

/** The quick tiles, without the panel around them. Robolectric only knows how they open a page up to Android 13. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsApp::class, sdk = [33])
class TilesTest {
    private val app get() = RuntimeEnvironment.getApplication() as NewsApp

    /** No source: the tests ask nothing of real media. */
    @Before
    fun quiet() = app.store.edit { config -> config.copy(switches = Catalog.all(config).associate { it.id to false }) }

    private fun <T : TileService> tile(type: Class<T>): T {
        val made = Robolectric.buildService(type).create().get()
        made.onStartListening()
        settle()
        return made
    }

    private fun settle() = ShadowLooper.idleMainLooper()
    private fun TileService.says() = qsTile.subtitle?.toString()
    private fun TileService.isOn() = qsTile.state == Tile.STATE_ACTIVE

    /** Page of the app that was just opened, or null. */
    private fun opened(): String? = shadowOf(app).nextStartedActivity?.getStringExtra(MainActivity.PAGE)

    @Test
    fun namesAreShortAndTilesDeclared() {
        assertEquals(5, Tiles.all.size)
        for (tile in Tiles.all) {
            assertTrue(app.getString(tile.name).length <= 13)
            val info = app.packageManager.getServiceInfo(ComponentName(app, tile.type), android.content.pm.PackageManager.GET_META_DATA)
            assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", info.permission)
            assertTrue(info.exported)
            assertEquals(tile.active, info.metaData?.getBoolean(TileService.META_DATA_ACTIVE_TILE) ?: false)
        }
    }

    @Test
    fun listenStartsAtOnceThenPauses() {
        val article = Article("Un", "France 24", "france24", "https://example.org/1", System.currentTimeMillis(), theme = Theme.FRANCE)
        app.filesDir.mkdirs()
        File(app.filesDir, "articles.json").writeText("""{"at":${article.time},"articles":[${AppJson.encodeToString(Article.serializer(), article)}]}""")
        app.store.edit { it.copy(switches = it.switches + ("france24" to true)) }
        val tile = tile(ListenTile::class.java)
        assertEquals("5 titres", tile.says())
        tile.onClick()
        assertNotNull("the service starts with the touch", shadowOf(app).nextStartedService)
        settle()
        assertTrue(tile.isOn())
        tile.onClick()
        settle()
        assertEquals("Pause", tile.says())
        tile.onClick()
        settle()
        assertTrue(tile.isOn())
        app.voice.stop()
        settle()
        assertFalse(tile.isOn())
    }

    @Test
    fun listenExplainsAnEmptyFeed() {
        val tile = tile(ListenTile::class.java)
        tile.onClick()
        val end = System.currentTimeMillis() + 5_000
        while (app.voice.problem.value == null && System.currentTimeMillis() < end) {
            Thread.sleep(20)
            settle()
        }
        settle()
        assertEquals("Vide", tile.says())
        assertEquals(MainActivity.LISTEN, opened())
    }

    @Test
    fun digestFollowsTheSetting() {
        val tile = tile(DigestTile::class.java)
        assertEquals("À préparer", tile.says())
        tile.onClick()
        assertEquals(MainActivity.TITLES, opened())
        assertEquals(NewsApp.Wish.DIGEST, app.wish)
        app.store.edit { it.copy(briefKind = BriefKind.AI) }
        settle()
        assertEquals("IA à ajouter", tile.says())
        tile.onClick()
        assertEquals(MainActivity.AI, opened())
        assertNull("nothing is spent without an AI", app.wish)
        app.store.edit { it.copy(ai = AiChoice(AiKind.CLAUDE, "m")) }
        settle()
        tile.onClick()
        assertEquals(MainActivity.SUMMARY, opened())
    }

    @Test
    fun tripRespectsMobileData() {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val jobs = app.getSystemService(JobScheduler::class.java)
        val tile = tile(TripTile::class.java)
        assertEquals("Vide", tile.says())
        assertTrue("the pretend phone is on mobile data", manager.isActiveNetworkMetered)
        tile.onClick()
        assertEquals(MainActivity.OFFLINE, opened())
        assertNull(jobs.getPendingJob(Planner.TRIP))
        app.store.edit { it.copy(offlineOnMobile = true) }
        tile.onClick()
        settle()
        assertNotNull(jobs.getPendingJob(Planner.TRIP))
        assertEquals("En cours", tile.says())
        assertTrue(tile.isOn())
        app.trip.value = false
        shadowOf(manager).networkCallbacks.toList().forEach { it.onLost(ShadowNetwork.newInstance(1)) }
        settle()
        assertEquals("Réseau absent", tile.says())
    }

    @Test
    fun refusedArticlesAreExplained() = runBlocking {
        val article = Article("Un", "France 24", "france24", "https://example.org/1", 1, theme = Theme.FRANCE)
        val list = listOf(article, article.copy(link = "https://example.org/2"))
        var refuse = true
        fun offline() = Offline(app, app.store, app.pictures) { if (refuse) throw Http.Refused(403) else Page(it.title, listOf(Block(Kind.TEXT, "Texte"))) }
        offline().download(list)
        assertEquals("2 articles refusés par leur site.", offline().state.value.problem)
        // The app starts again and still knows.
        val tile = tile(TripTile::class.java)
        assertEquals("Échec", tile.says())
        refuse = false
        val again = offline()
        again.download(list)
        assertNull(again.state.value.problem)
        assertEquals(2, again.state.value.ready.size)
        assertEquals("1 article refusé par son site, 3 articles sans réponse.", Offline.problem(1, 3))
    }

    @Test
    fun savedCountsAndKeepsSecretsWhenLocked() {
        val tile = tile(SavedTile::class.java)
        assertEquals("Vide", tile.says())
        app.store.toggleSaved(Article("Un", "A", "a", "https://example.org/1", 1, theme = Theme.FRANCE))
        settle()
        assertEquals("1 article", tile.says())
        tile.onClick()
        assertEquals(MainActivity.SAVED, opened())
        shadowOf(tile).setLocked(true)
        tile.onStartListening()
        settle()
        assertNull(tile.says())
        tile.onClick()
        shadowOf(tile).setLocked(false)
        ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("the list opens once unlocked", MainActivity.SAVED, opened())
    }

    @Test
    fun androidIsOnlyToldOfRealChanges() {
        val face = Tiles.digestFace(app)
        val notes = app.getSharedPreferences("tiles", 0)
        tile(DigestTile::class.java).onStopListening()
        assertEquals("kept for the next start", app.getString(R.string.tile_digest) + face, notes.getString(DigestTile::class.java.name, null))
    }

    @Test
    fun morningAsksThenSwitches() {
        val tile = tile(MorningTile::class.java)
        assertEquals("Bloqué", tile.says())
        tile.onClick()
        assertEquals(MainActivity.MORNING, opened())
        assertFalse(app.store.config.value.brief)
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        tile.onStartListening()
        tile.onClick()
        settle()
        assertEquals("07:30", tile.says())
        assertTrue(tile.isOn())
        app.store.edit { it.copy(brief = false) }
        settle()
        assertEquals("Coupé", tile.says())
    }

    @Test
    fun drawnAsSoonAsAdded() {
        for (type in listOf(ListenTile::class.java to "5 titres", DigestTile::class.java to "À préparer", SavedTile::class.java to "Vide")) {
            val tile = Robolectric.buildService(type.first).create().get()
            tile.onTileAdded()
            settle()
            assertEquals(type.second, tile.says())
            assertEquals(app.tiles.name(type.first), tile.qsTile.label.toString())
            assertEquals(Tile.STATE_INACTIVE, tile.qsTile.state)
        }
    }

    @Test
    fun rememberedWhenAddedAndRemoved() {
        val tile = tile(SavedTile::class.java)
        assertTrue(SavedTile::class.java.name in app.tiles.added.value)
        tile.onTileRemoved()
        assertFalse(SavedTile::class.java.name in Tiles(app).added.value)
    }

    @Test
    fun longPressOpensThePageOfTheTile() {
        val pages = Tiles.all.associate { tile ->
            val intent = Intent(app, MainActivity::class.java).setAction(TileService.ACTION_QS_TILE_PREFERENCES).putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(app, tile.type))
            tile.type to Robolectric.buildActivity(MainActivity::class.java, intent).create().get().wanted.value
        }
        assertEquals(Tiles.all.associate { it.type to it.page }, pages)
    }
}
