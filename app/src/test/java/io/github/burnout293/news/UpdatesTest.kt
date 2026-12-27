package io.github.burnout293.news

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import com.sun.net.httpserver.HttpServer
import io.github.burnout293.news.update.Release
import io.github.burnout293.news.update.UpdateMode
import io.github.burnout293.news.update.UpdateSetup
import io.github.burnout293.news.update.UpdateStep
import io.github.burnout293.news.update.Updates
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper

/** Updates, with a small server on this computer in the place of GitHub. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsApp::class, sdk = [33])
class UpdatesTest {
    private val app get() = RuntimeEnvironment.getApplication() as NewsApp
    private val jobs get() = app.getSystemService(JobScheduler::class.java)
    private val notices get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private val sessions get() = app.packageManager.packageInstaller.allSessions
    private val file get() = File(app.noBackupFilesDir, "update/new.apk")
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val asked = mutableListOf<String>()
    private val agents = mutableSetOf<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // What the pretend GitHub answers.
    private var code = 200
    private var tag = "v0.5.0"
    private var bytes = ByteArray(40_000) { (it % 251).toByte() }
    private var address = HOME + "v0.5.0/sindry-news-0.5.0.apk"
    private var size: Long? = null
    private var digest: String? = "right"
    private var cut = false

    // What the app is doing.
    private var visible = false
    private var relay = false
    private var busy = false

    /** The permissions of the app itself, read before a pretend one takes its place. */
    private var declared = emptyList<String>()

    @Before
    fun prepare() {
        declared = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        server.createContext("/") { exchange ->
            asked += exchange.requestURI.path
            agents += exchange.requestHeaders.getFirst("User-Agent")
            val api = exchange.requestURI.path.startsWith("/api.github.com/")
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val body = if (!api) bytes else JSONObject().put("tag_name", tag).put("body", "Des nouveautés").put(
                "assets",
                JSONArray().put(
                    JSONObject().put("name", "sindry-news-${tag.removePrefix("v")}.apk").put("browser_download_url", address).put("size", size ?: bytes.size.toLong())
                        .put("digest", if (digest == "right") "sha256:$sha" else digest ?: JSONObject.NULL),
                ),
            ).toString().encodeToByteArray()
            if (!api && !exchange.requestURI.path.endsWith("/moved")) {
                // As GitHub does, the file is kept elsewhere.
                exchange.responseHeaders.add("Location", "https://objects.example.org/moved")
                exchange.sendResponseHeaders(302, -1)
            } else {
                exchange.sendResponseHeaders(code, body.size.toLong())
                exchange.responseBody.write(body, 0, if (!api && cut) body.size / 2 else body.size)
            }
            exchange.close()
        }
        server.start()
        shadowOf(app.packageManager).installPackage(info(4, "aa"))
        archive()
        jobs.cancelAll()
        // Made here once: two threads asking for it at the same time would each get their own.
        assertTrue(sessions.isEmpty())
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
    }

    @After
    fun close() = server.stop(0)

    private fun info(code: Long, signature: String, name: String = app.packageName, version: String = "0.5.0") = PackageInfo().apply {
        packageName = name
        versionName = version
        longVersionCode = code
        signingInfo = Shadow.newInstanceOf(SigningInfo::class.java).also { shadowOf(it).setSignatures(arrayOf(Signature(signature))) }
        applicationInfo = app.applicationInfo
    }

    /** What Android reads in the downloaded file. */
    private fun archive(code: Long = 5, signature: String = "aa", name: String = app.packageName, version: String = "0.5.0") =
        shadowOf(app.packageManager).setPackageArchiveInfo(file.path, info(code, signature, name, version))

    private fun updates(version: String = "0.4.0") = Updates(
        app, scope,
        UpdateSetup(
            "Sindry News", version, "burnout293/Sindry-News", { "sindry-news-$it.apk" }, { it }, R.drawable.ic_notice, { visible }, { busy },
            { PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE) }, { relay }, { relay },
        ),
    ) { URL("http://127.0.0.1:${server.address.port}/" + it.removePrefix("https://")).openConnection() as HttpURLConnection }

    /** The work goes from thread to thread: turns the main one until it is over. */
    private fun wait(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            ShadowLooper.idleMainLooper()
            if (done()) return
            assertTrue("too long", System.currentTimeMillis() < end)
            Thread.sleep(5)
        }
    }

    private fun Updates.day(): Updates {
        val job = scope.launch { work(Updates.CHECK) }
        wait { job.isCompleted }
        return this
    }

    private fun Updates.look() = apply {
        checkNow()
        wait { state.value.step == UpdateStep.NONE }
    }

    private fun Updates.install() = apply {
        installNow()
        wait { state.value.step == UpdateStep.NONE || (state.value.step == UpdateStep.INSTALLING && sessions.any { it.appPackageName == app.packageName }) }
    }

    @Test
    fun versionsAreComparedByNumbers() {
        assertTrue(Release.newer("0.10.0", "0.9.0"))
        assertTrue(Release.newer("1.0", "0.9.9"))
        assertTrue(Release.newer("0.4.0.1", "0.4.0"))
        assertFalse(Release.newer("0.4.0", "0.4.0"))
        assertFalse(Release.newer("0.4", "0.4.0"))
        assertFalse(Release.newer("0.3.9", "0.4.0"))
        assertFalse(Release.newer("0.5.0-beta", "0.4.0"))
        assertFalse(Release.newer("", "0.4.0"))
    }

    @Test
    fun aNewVersionIsFoundAndRemembered() {
        val updates = updates().look()
        assertEquals("0.5.0", updates.state.value.found?.version)
        assertEquals("Des nouveautés", updates.state.value.found?.notes)
        assertEquals("only one request", listOf("/api.github.com/repos/burnout293/Sindry-News/releases/latest"), asked)
        assertEquals("nothing about the phone", setOf("SindryNews"), agents)
        // The app starts again, then becomes that version.
        assertEquals("0.5.0", updates().state.value.found?.version)
        file.parentFile!!.mkdirs()
        file.writeText("x")
        updates("0.5.0").run {
            start()
            assertNull(state.value.found)
        }
        assertFalse(file.exists())
    }

    @Test
    fun nothingNewer() {
        for (old in listOf("v0.4.0", "v0.3.0", "v0.0.9")) {
            tag = old
            assertNull(old, updates().look().state.value.found)
            assertEquals("Tu as la dernière version.", updates().look().state.value.message)
        }
        tag = "v0.5.0"
        code = 404 // Nothing was ever published.
        assertEquals("Tu as la dernière version.", updates().look().state.value.message)
        for (limit in listOf(403, 429)) {
            code = limit
            assertEquals("GitHub limite les demandes. Réessaie demain.", updates().look().state.value.message)
        }
        server.stop(0)
        assertEquals("GitHub ne répond pas. Vérifie ta connexion.", updates().look().state.value.message)
        assertTrue(sessions.isEmpty())
    }

    private fun refused(why: String, loads: Boolean = true) {
        asked.clear()
        val updates = updates().look().install()
        assertEquals("Mise à jour refusée : $why. Rien n’a été installé.", updates.state.value.message)
        assertEquals("downloaded", loads, asked.size > 1)
        assertFalse("the file is gone", file.exists())
        assertTrue("nothing given to Android", sessions.isEmpty())
    }

    @Test
    fun refusesAnotherAddress() {
        for (bad in listOf("https://example.org/a.apk", "https://github.com/autre/Sindry-News/releases/download/v0.5.0/a.apk", HOME + "../../../../autre/a.apk", HOME.replace("https", "http") + "a.apk")) {
            address = bad
            refused("elle ne vient pas du bon dépôt", loads = false)
        }
    }

    @Test
    fun refusesAnotherSize() {
        size = 39_999
        refused("le fichier n’a pas la bonne taille")
        size = 40_001
        refused("le fichier n’a pas la bonne taille")
        size = 151L * 1024 * 1024
        refused("le fichier n’a pas la bonne taille", loads = false)
    }

    @Test
    fun refusesAnotherContent() {
        digest = "sha256:" + "0".repeat(64)
        refused("le fichier est abîmé ou a été modifié")
    }

    @Test
    fun refusesAnotherAppAndOlderCodes() {
        archive(name = "org.example.other")
        refused("le fichier contient une autre appli")
        for (version in listOf("0.4.9", "0.5.0-autre")) {
            archive(version = version)
            refused("le fichier contient une autre version ou une autre édition de l’appli")
        }
        for (code in listOf(4L, 3L)) {
            archive(code = code)
            refused("elle n’est pas plus récente que la tienne")
        }
    }

    @Test
    fun refusesAnotherSignature() {
        archive(signature = "bb")
        refused("elle n’est pas signée par le même auteur")
    }

    @Test
    fun aGoodFileIsHandedToAndroid() {
        digest = null // GitHub does not always give it.
        val updates = updates().look()
        assertTrue("nothing before the touch", sessions.isEmpty() && !file.exists())
        updates.install()
        assertEquals(UpdateStep.INSTALLING, updates.state.value.step)
        assertEquals(app.packageName, sessions.single().appPackageName)
        updates.answered(PackageInstaller.STATUS_FAILURE_ABORTED, null)
        assertEquals("Installation annulée.", updates.state.value.message)
        // Again: the file is already there, and the old session is not left behind.
        asked.clear()
        updates.install()
        assertTrue(asked.isEmpty())
        assertEquals(1, sessions.size)
    }

    @Test
    fun aCutDownloadLeavesNothing() {
        cut = true
        val updates = updates().look().install()
        assertEquals("Le téléchargement a échoué. Réessaie plus tard.", updates.state.value.message)
        assertFalse(file.exists())
        cut = false
        assertEquals(UpdateStep.INSTALLING, updates.install().state.value.step)
    }

    @Test
    fun tellingDownloadsNothing() {
        val updates = updates()
        assertEquals("the first choice", UpdateMode.TELL, updates.state.value.mode)
        updates.day()
        assertEquals("Sindry News 0.5.0 est disponible", notices.single().extras.getString("android.title"))
        assertEquals(1, asked.size)
        app.getSystemService(NotificationManager::class.java).cancelAll()
        updates.day()
        assertTrue("told once", notices.isEmpty())
        assertTrue(sessions.isEmpty())
        tag = "v0.6.0"
        updates.day()
        assertEquals("Sindry News 0.6.0 est disponible", notices.single().extras.getString("android.title"))
    }

    @Test
    fun doingNothingAsksNothing() {
        val updates = updates()
        updates.start()
        assertNotNull(jobs.getPendingJob(Updates.CHECK))
        updates.choose(UpdateMode.OFF)
        assertNull(jobs.getPendingJob(Updates.CHECK))
        updates.day()
        assertTrue(asked.isEmpty())
        updates.look() // Except by hand.
        assertEquals("0.5.0", updates.state.value.found?.version)
        updates().start()
        assertNull("remembered", jobs.getPendingJob(Updates.CHECK))
    }

    @Test
    fun aloneItWaitsForTheAppToBeClosed() {
        val updates = updates()
        updates.choose(UpdateMode.AUTO)
        visible = true
        updates.day()
        assertTrue(sessions.isEmpty())
        assertTrue("already there", file.exists())
        assertNotNull(jobs.getPendingJob(Updates.INSTALL))
        visible = false
        busy = true
        updates.day()
        assertTrue(sessions.isEmpty())
        busy = false
        updates.day()
        assertEquals(1, sessions.size)
        assertTrue(notices.isEmpty())
        // Android wants a confirmation: asked once, not every day.
        updates.answered(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("question"))
        assertEquals("Sindry News 0.5.0 est prête", notices.single().extras.getString("android.title"))
        app.packageManager.packageInstaller.run { mySessions.forEach { abandonSession(it.sessionId) } }
        updates.day()
        assertTrue(sessions.isEmpty())
        updates.choose(UpdateMode.TELL)
        assertNull(jobs.getPendingJob(Updates.INSTALL))
    }

    @Test
    fun aloneButNotAllowedItOnlyTells() {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val updates = updates()
        updates.choose(UpdateMode.AUTO)
        updates.day()
        assertEquals("Sindry News 0.5.0 est disponible", notices.single().extras.getString("android.title"))
        assertEquals("nothing downloaded", 1, asked.size)
        assertTrue(sessions.isEmpty() && !file.exists())
        // The user agreed: the next day, it goes on alone.
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        updates.day()
        assertEquals(1, sessions.size)
    }

    @Test
    fun aRefusedFileIsNotDownloadedEveryDay() {
        archive(signature = "bb")
        val updates = updates()
        updates.choose(UpdateMode.AUTO)
        updates.day()
        asked.clear()
        updates.day()
        assertEquals(listOf("/api.github.com/repos/burnout293/Sindry-News/releases/latest"), asked)
    }

    @Test
    @Suppress("DEPRECATION")
    fun mobileDataOnlyWhenAllowed() {
        fun network() = jobs.getPendingJob(Updates.CHECK)!!.networkType
        val updates = updates()
        updates.choose(UpdateMode.AUTO)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, network())
        updates.useMobile(true)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, network())
        assertTrue(updates().state.value.mobile)
        updates.useMobile(false)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, network())
        updates.choose(UpdateMode.TELL)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, network())
        assertEquals("once a day", 24 * 3_600_000L, jobs.getPendingJob(Updates.CHECK)!!.intervalMillis)
    }

    @Test
    fun underAnotherAppNothingIsDone() {
        relay = true
        val updates = updates()
        updates.choose(UpdateMode.AUTO)
        updates.start()
        updates.day().look().install()
        assertTrue("nothing is asked", asked.isEmpty())
        assertTrue(notices.isEmpty() && sessions.isEmpty())
        assertTrue(updates.state.value.relayed)
        assertEquals("the choice is kept", UpdateMode.AUTO, updates.state.value.mode)
        assertNotNull("it will ask again tomorrow", jobs.getPendingJob(Updates.CHECK))
        // The other app is gone: the next day goes on alone.
        relay = false
        updates.day()
        assertFalse(updates.state.value.relayed)
        assertEquals("0.5.0", updates.state.value.found?.version)
        assertEquals(1, sessions.size)
    }

    @Test
    fun anotherAppTakesOverWhatWasTold() {
        val updates = updates().day()
        assertEquals(1, notices.size)
        relay = true
        updates.askRelay()
        wait { updates.state.value.relayed }
        assertTrue("no longer announced here", notices.isEmpty())
        val before = asked.size
        updates.installNow()
        repeat(20) { ShadowLooper.idleMainLooper(); Thread.sleep(5) }
        assertEquals(before, asked.size)
        assertTrue(sessions.isEmpty())
    }

    @Test
    fun onlyTheNeededPermissions() {
        val known = setOf(
            "INTERNET", "ACCESS_NETWORK_STATE", "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "REQUEST_INSTALL_PACKAGES", "UPDATE_PACKAGES_WITHOUT_USER_ACTION",
        )
        assertEquals(known, declared.filter { it.startsWith("android.permission.") }.map { it.removePrefix("android.permission.") }.toSet())
    }

    private companion object {
        const val HOME = "https://github.com/burnout293/Sindry-News/releases/download/"
    }
}
