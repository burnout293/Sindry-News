package io.github.burnout293.news

import android.app.job.JobScheduler
import android.content.Intent
import android.net.ConnectivityManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.burnout293.news.data.Kept
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Block
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Http
import io.github.burnout293.news.feed.Kind
import io.github.burnout293.news.feed.Offline
import io.github.burnout293.news.feed.Page
import io.github.burnout293.news.system.Planner
import io.github.burnout293.news.tiles.Tiles
import io.github.burnout293.news.tiles.TripTile
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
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

/** The quick tile, without the panel around them. Robolectric only knows how they open a page up to Android 13. */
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
    fun onlyOneTile() {
        val services = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_SERVICES).services!!.filter { it.permission == "android.permission.BIND_QUICK_SETTINGS_TILE" }
        assertEquals(listOf(TripTile::class.java.name), services.map { it.name })
        assertTrue(services.single().exported)
        assertEquals("Télécharger les actus", app.getString(services.single().labelRes))
    }

    @Test
    fun drawnAsSoonAsAdded() {
        val tile = Robolectric.buildService(TripTile::class.java).create().get()
        tile.onTileAdded()
        settle()
        assertEquals("Vide", tile.says())
        assertEquals("Télécharger les actus", tile.qsTile.label.toString())
        assertEquals(Tile.STATE_INACTIVE, tile.qsTile.state)
        assertTrue(Tiles(app).added.value)
        tile.onTileRemoved()
        assertFalse(Tiles(app).added.value)
    }

    @Test
    fun theTileOfTheLastVersionIsRemembered() {
        app.getSharedPreferences("tiles", 0).edit().putStringSet("added", setOf(TripTile::class.java.name)).commit()
        assertTrue(Tiles(app).added.value)
    }

    @Test
    fun aChangeMadeAtOnceIsKept() {
        repeat(20) { i ->
            val file = File(app.filesDir.apply { mkdirs() }, "kept-$i.json")
            Kept(file, String.serializer(), "", app.scope).edit { "new" }
            val end = System.currentTimeMillis() + 3_000
            while (!file.exists() && System.currentTimeMillis() < end) Thread.sleep(20)
            assertTrue("written, try $i", file.exists())
        }
    }

    @Test
    fun longPressShowsTheDownloads() {
        val intent = Intent(app, MainActivity::class.java).setAction(TileService.ACTION_QS_TILE_PREFERENCES)
        assertEquals(MainActivity.OFFLINE, Robolectric.buildActivity(MainActivity::class.java, intent).create().get().wanted.value)
    }
}
