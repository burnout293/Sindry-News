package io.github.burnout293.news

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import io.github.burnout293.news.data.AiChoice
import io.github.burnout293.news.data.AiKind
import io.github.burnout293.news.data.Alert
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.LookStyle
import io.github.burnout293.news.data.OwnSource
import io.github.burnout293.news.data.SharedLook
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.link.Crashes
import io.github.burnout293.news.link.Hub
import java.io.File
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowApplicationPackageManager
import org.robolectric.shadows.ShadowBinder
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.Config as Setup

/** Robolectric says yes to everyone: here, only an app is of its own family. */
@Implements(className = "android.app.ApplicationPackageManager")
class Signed : ShadowApplicationPackageManager() {
    @Implementation
    override fun checkSignatures(one: Int, other: Int) = if (one == other) PackageManager.SIGNATURE_MATCH else PackageManager.SIGNATURE_NO_MATCH

    @Implementation
    override fun checkSignatures(one: String, other: String) = if (foreign) PackageManager.SIGNATURE_NO_MATCH else PackageManager.SIGNATURE_MATCH

    companion object {
        /** The app that bears the name of Core is signed by someone else. */
        var foreign = false
    }
}

/** Sindry Core, as the contract describes it. */
class PretendCore : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?) = Bundle().apply {
        putBoolean("ok", !broken)
        if (method == "relay") putBoolean("on", relays) else {
            putBoolean("on", style != null)
            putString("style", style)
            color?.let { putInt("color", it) }
        }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        var broken = false
        var relays = false
        var style: String? = null
        var color: Int? = null

        fun install(app: NewsApp, relays: Boolean = false, style: String? = null, color: Int? = null) {
            this.broken = false
            this.relays = relays
            this.style = style
            this.color = color
            shadowOf(app.packageManager).installPackage(PackageInfo().apply {
                packageName = Hub.CORE
                applicationInfo = ApplicationInfo().apply {
                    packageName = Hub.CORE
                    enabled = true
                }
            })
            Robolectric.buildContentProvider(PretendCore::class.java).create(Hub.AUTHORITY)
        }
    }
}

/** What Sindry Core and this app say to each other. */
@RunWith(RobolectricTestRunner::class)
@Setup(application = NewsApp::class, sdk = [36], shadows = [Signed::class])
class CoreTest {
    private val app get() = RuntimeEnvironment.getApplication() as NewsApp

    @Before
    fun prepare() {
        app.store.edit { config -> config.copy(switches = Catalog.all(config).associate { it.id to false }) }
    }

    @After
    fun close() {
        ShadowBinder.reset()
        Signed.foreign = false
    }

    /** As Core asks it. */
    private fun ask(method: String, file: File? = null, mode: Int = ParcelFileDescriptor.MODE_READ_ONLY): Bundle {
        val extras = file?.let { Bundle().apply { putParcelable("file", ParcelFileDescriptor.open(it, mode)) } }
        return app.contentResolver.call(Uri.parse("content://${app.packageName}.core"), method, null, extras)!!
    }

    private fun Bundle.ok() = getBoolean("ok").also { if (!it) assertTrue(getString("message")!!.isNotEmpty()) }

    private fun export() = File(app.cacheDir, "out").let {
        assertTrue(ask("export", it, ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).ok())
        it.readText()
    }

    private fun restore(text: String) = ask("restore", File(app.cacheDir, "in").apply { writeText(text) }).ok()

    private fun wait(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            ShadowLooper.idleMainLooper()
            assertTrue("too long", System.currentTimeMillis() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun strangersGetNothing() {
        ShadowBinder.setCallingUid(12345)
        val was = app.store.config.value
        listOf("hello", "may_install", "status", "clear_crashes", "export", "restore").forEach { assertThrows(it, SecurityException::class.java) { ask(it) } }
        assertEquals(was, app.store.config.value)
    }

    @Test
    fun answersToEverythingItAnnounces() {
        val hello = ask("hello")
        assertTrue(hello.ok())
        assertEquals(1, hello.getInt("contract"))
        assertEquals(listOf("hello", "may_install", "status", "clear_crashes", "export", "restore"), hello.getStringArray("methods")!!.toList())
        assertFalse(ask("dance").ok())
        assertFalse("without its file", ask("export").ok())
    }

    @Test
    fun waitsForWhatIsGoingOn() {
        app.visible = false
        assertTrue(ask("may_install").ok())
        app.trip.value = true
        assertEquals("des actus sont en cours de téléchargement", ask("may_install").getString("message"))
        assertFalse(ask("may_install").ok())
        app.trip.value = false
        app.visible = true
        assertEquals("l’appli est ouverte", ask("may_install").getString("message"))
        app.visible = false
        assertTrue(ask("may_install").ok())
    }

    @Test
    fun theReportHoldsNothingPersonal() {
        app.store.edit {
            it.copy(own = listOf(OwnSource("own1", "Journal secret", "https://secret.example.org/feed")), switches = it.switches + ("own1" to true), followed = listOf("Sujet secret"), region = "Bretagne", alerts = setOf(Alert.SUBJECT))
        }
        Crashes.write(app, "0.5.0", IllegalStateException("https://secret.example.org"))
        val status = ask("status")
        val lines = status.getStringArray("lines")!!.toList()
        assertTrue("$lines", lines.size in 2..4 && lines.all { " : " in it })
        assertEquals("Sources actives : 2", lines[0])
        val all = (lines + status.getString("crashes")!!).joinToString().lowercase()
        listOf("secret", "example", "bretagne").forEach { assertFalse("$it in $all", it in all) }
        assertEquals(1, JSONArray(status.getString("crashes")).length())
        assertTrue(ask("clear_crashes").ok())
        assertEquals("[]", ask("status").getString("crashes"))
    }

    @Test
    fun settingsGoAndComeBack() {
        val ai = AiChoice(AiKind.CLAUDE, "modele-secret")
        app.store.edit { it.copy(followed = listOf("Climat"), style = LookStyle.INK, ai = ai) }
        val saved = export()
        assertEquals("the same text as the backup of the app", app.store.export(), saved)
        assertFalse(saved.contains("modele-secret"))
        app.store.edit { it.copy(followed = emptyList(), style = LookStyle.GLASS) }
        val changed = app.store.config.value
        val wrong = listOf(
            "", "{}", "[]", "texte", "{\"theme\":1}", "{\"app\":\"autre\"}", saved.dropLast(5),
            // Hours that do not exist would stop the app at each start.
            "{\"app\":\"${Config.APP}\",\"briefAt\":99999}", "{\"app\":\"${Config.APP}\",\"calm\":[{\"theme\":\"SPORT\",\"days\":[9],\"from\":0,\"to\":1}]}",
        )
        wrong.forEach {
            assertFalse(it, restore(it))
            assertEquals("nothing changed", changed, app.store.config.value)
        }
        assertEquals(0, app.restored.value)
        assertTrue(restore(saved))
        assertEquals(listOf("Climat"), app.store.config.value.followed)
        assertEquals(LookStyle.INK, app.store.config.value.style)
        assertEquals("the AI of this phone stays", ai, app.store.config.value.ai)
        assertEquals(1, app.restored.value)
    }

    @Test
    fun withoutCoreNothingChanges() {
        app.updates.askRelay()
        app.askLook()
        repeat(20) { ShadowLooper.idleMainLooper(); Thread.sleep(5) }
        assertFalse(app.updates.state.value.relayed)
        assertNull(app.shared.value)
    }

    @Test
    fun anotherAppUnderTheNameOfCoreIsIgnored() {
        PretendCore.install(app, relays = true, style = "WALLPAPER", color = 5)
        app.updates.askRelay()
        app.askLook()
        wait { app.updates.state.value.relayed && app.shared.value != null }
        // The true one is replaced by one signed otherwise, which answers the same.
        Signed.foreign = true
        assertFalse("the last answer no longer counts", Hub.relayed(app))
        assertNull(Hub.looked(app))
        app.updates.askRelay()
        app.askLook()
        wait { !app.updates.state.value.relayed && app.shared.value == null }
        assertFalse(Hub.relays(app))
        assertNull(Hub.look(app))
        assertTrue("forgotten", app.getSharedPreferences("sindry_core", 0).all.isEmpty())
    }

    @Test
    fun followsTheRelayAndTheLook() {
        PretendCore.install(app, relays = true, style = "WALLPAPER", color = 5)
        app.store.edit { it.copy(style = LookStyle.INK) }
        app.updates.askRelay()
        app.askLook()
        wait { app.updates.state.value.relayed && app.shared.value == SharedLook(LookStyle.WALLPAPER, 5) }
        assertEquals("its own choice is kept", LookStyle.INK, app.store.config.value.style)
        // Core does not answer: what it said last stands.
        PretendCore.broken = true
        assertTrue(Hub.relays(app))
        // The shared look is turned off, and Core tells it.
        PretendCore.broken = false
        PretendCore.style = null
        app.contentResolver.notifyChange(Hub.style, null)
        app.askLook()
        wait { app.shared.value == null }
        // A style made after this version.
        PretendCore.style = "NEON"
        app.askLook()
        repeat(20) { ShadowLooper.idleMainLooper(); Thread.sleep(5) }
        assertNull(app.shared.value)
        shadowOf(app.packageManager).deletePackage(Hub.CORE)
        app.updates.askRelay()
        wait { !app.updates.state.value.relayed }
    }
}
