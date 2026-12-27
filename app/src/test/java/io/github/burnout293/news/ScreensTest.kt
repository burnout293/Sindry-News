package io.github.burnout293.news

import io.github.burnout293.news.link.Hub
import android.content.IntentFilter
import android.content.ComponentName
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.ConnectivityManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import io.github.burnout293.news.ai.Point
import io.github.burnout293.news.ai.Summary
import io.github.burnout293.news.data.AiChoice
import io.github.burnout293.news.data.AiKind
import io.github.burnout293.news.data.Alert
import io.github.burnout293.news.data.AppJson
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.data.LookStyle
import io.github.burnout293.news.data.TextSize
import io.github.burnout293.news.data.Theme
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Block
import io.github.burnout293.news.feed.Catalog
import io.github.burnout293.news.feed.Kind
import io.github.burnout293.news.feed.OfflineState
import io.github.burnout293.news.feed.Page
import io.github.burnout293.news.feed.fileName
import io.github.burnout293.news.system.MorningReceiver
import io.github.burnout293.news.system.Notices
import io.github.burnout293.news.system.Planner
import io.github.burnout293.news.system.VoiceService
import io.github.burnout293.news.ui.Rubric
import io.github.burnout293.news.ui.SETTINGS
import io.github.burnout293.news.ui.Screen
import io.github.burnout293.news.update.Release
import io.github.burnout293.news.update.UpdateMode
import io.github.burnout293.news.update.UpdateState
import io.github.burnout293.news.update.UpdateStep
import io.github.burnout293.news.update.Updates
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config as Setup
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowTextToSpeech

/** Goes through the real screens, with invented articles and no connection. */
@RunWith(RobolectricTestRunner::class)
@Setup(qualifiers = "fr-w411dp-h914dp-xxhdpi", application = NewsApp::class)
class ScreensTest {
    @get:Rule
    val screen = createEmptyComposeRule()

    private val files: File get() = RuntimeEnvironment.getApplication().filesDir
    private val app: NewsApp get() = RuntimeEnvironment.getApplication() as NewsApp
    private var scenario: ActivityScenario<MainActivity>? = null

    private val now = System.currentTimeMillis()
    private fun article(n: Int, title: String, theme: Theme, source: Pair<String, String> = "france24" to "France 24", minutes: Int = n * 25, image: Boolean = true, categories: List<String> = emptyList()) = Article(
        title, source.second, source.first, "https://example.org/$n", now - minutes * 60_000L, if (image) "https://example.org/$n.jpg" else null, theme,
        "Un résumé inventé pour les essais, en une ou deux phrases, comme en donnent les médias.", categories,
    )

    private val articles = listOf(
        article(1, "Une nouvelle ligne de train relie quatre capitales en une seule nuit", Theme.WORLD, categories = listOf("Transports", "Europe")),
        article(2, "Train de nuit : quatre capitales reliées par une nouvelle ligne", Theme.WORLD, "franceinfo" to "Franceinfo"),
        article(3, "Le musée de la ville rouvre après trois ans de travaux", Theme.CULTURE, "lemonde" to "Le Monde", categories = listOf("Musée")),
        article(4, "Une équipe amateur élimine le favori de la coupe", Theme.SPORT, image = false),
        article(5, "Des chercheurs observent une baleine jamais vue dans cette région", Theme.SCIENCE, "lemonde" to "Le Monde"),
        article(6, "Le prix du lait remonte pour les éleveurs", Theme.ECONOMY),
    )

    @Suppress("DEPRECATION")
    private fun start(config: Config = Config(offline = false), list: List<Article> = articles, summary: Summary? = null) {
        files.mkdirs()
        File(files, "articles.json").writeText("""{"at":$now,"articles":${AppJson.encodeToString(ListSerializer(Article.serializer()), list)}}""")
        app.store.edit { config } // After the articles: some settings read them at once.
        if (summary != null) File(files, "summary.json").writeText(AppJson.encodeToString(Summary.serializer(), summary))
        val pictures = File(files, "offline/pictures").apply { mkdirs() }
        list.forEachIndexed { i, article ->
            val bitmap = Bitmap.createBitmap(800, 450, Bitmap.Config.ARGB_8888)
            val colors = intArrayOf(android.graphics.Color.HSVToColor(floatArrayOf(i * 57f % 360, .45f, .75f)), android.graphics.Color.HSVToColor(floatArrayOf((i * 57f + 50) % 360, .6f, .3f)))
            Canvas(bitmap).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 800f, 450f, colors, null, Shader.TileMode.CLAMP) })
            article.image?.let { File(pictures, fileName(it)).outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 90, out) } }
        }
        val page = Page(articles[0].title, listOf(Block(Kind.IMAGE, url = articles[0].image!!), Block(Kind.TEXT, "Un premier paragraphe inventé. Il a deux phrases, pour voir la mise en page du texte."), Block(Kind.HEADING, "Un intertitre"), Block(Kind.TEXT, "Un second paragraphe, un peu plus long que le premier, pour remplir la largeur de l’écran."), Block(Kind.QUOTE, "« Une citation inventée elle aussi. »"), Block(Kind.ITEM, "Un point de liste")), short = true)
        File(files, "offline/pages").mkdirs()
        File(files, "offline/pages/" + fileName(articles[0].link)).writeText(AppJson.encodeToString(Page.serializer(), page))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        wait("Actualités")
    }

    /** The drawing engine of the tests can stop when two threads wake it at once: wake it first, alone. */
    @Before
    fun wakeDrawing() {
        val dot = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        dot.copyPixelsToBuffer(java.nio.IntBuffer.allocate(1))
        dot.copyPixelsToBuffer(java.nio.ByteBuffer.allocateDirect(4))
    }

    @After
    fun close() {
        scenario?.close()
    }

    private fun wait(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(text: String) = screen.waitUntil(10_000) { screen.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty() }
    private fun tap(text: String) = screen.onNodeWithText(text).performClick()
    private fun options() = screen.onAllNodesWithContentDescription("Options de l’article").onFirst().performClick()

    /** Keeps a picture of the screen over a make-believe wallpaper, when asked with -Pshots. */
    private fun shot(name: String) {
        val folder = System.getProperty("shots") ?: return
        screen.waitForIdle()
        Thread.sleep(400) // Pictures load on their own.
        screen.waitForIdle()
        scenario!!.onActivity { activity ->
            val view = activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, view.height.toFloat(), intArrayOf(0xFF6C8FB0.toInt(), 0xFFB98E6B.toInt(), 0xFF2C4636.toInt()), null, Shader.TileMode.CLAMP) })
            view.draw(canvas)
            File(folder).mkdirs()
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test
    fun feed() {
        start()
        wait(articles[0].title)
        screen.onNodeWithText("1 autre média").assertIsDisplayed()
        shot("01-fil")
        tap("1 autre média")
        wait("La même information ailleurs")
        shot("02-autres-medias")
    }

    @Test
    fun muteTagAndUndo() {
        start()
        wait(articles[2].title)
        screen.onNodeWithText(articles[2].title).performTouchInput { longClick() }
        wait("Bloquer Le Monde")
        shot("03-menu")
        tap("Moins d’articles comme celui-ci")
        wait("Choisis au moins un tag")
        tap("Musée")
        shot("04-tags")
        tap("Masquer 1 tag")
        gone(articles[2].title)
        assertEquals(listOf("Musée"), app.store.config.value.muted)
        shot("05-message")
        tap("Annuler")
        wait(articles[2].title)
        assertTrue(app.store.config.value.muted.isEmpty())
    }

    @Test
    fun followSubject() {
        start()
        wait(articles[0].title)
        options()
        tap("Suivre un sujet")
        wait("Suivre un sujet")
        tap("Transports")
        tap("Suivre 1 sujet")
        wait("#Transports")
        tap("#Transports")
        gone(articles[2].title)
        shot("06-sujet")
    }

    @Test
    fun themeChipAndSearch() {
        start()
        wait(articles[0].title)
        screen.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Sport"))
        tap("Sport")
        gone(articles[0].title)
        wait(articles[3].title)
        screen.onNodeWithContentDescription("Rechercher").performClick()
        wait("Cherche dans tous les articles")
        screen.onNode(hasSetTextAction()).performTextInput("musee")
        wait("1 article pour")
        shot("07-recherche")
    }

    @Test
    fun cleanReading() {
        start()
        wait(articles[0].title)
        tap(articles[0].title)
        wait("site du média")
        shot("08-site")
        screen.onNodeWithContentDescription("Mode lecture").performClick()
        wait("Un premier paragraphe")
        shot("09-mode-lecture")
        assertEquals(listOf(articles[0].link), app.store.read.value)
        screen.onNodeWithContentDescription("Enregistrer l’article").performClick()
        assertEquals(1, app.store.saved.value.size)
        screen.onNodeWithContentDescription("Fermer l’article").performClick()
        wait("lu")
        screen.onNodeWithContentDescription("Articles enregistrés").performClick()
        wait("Enregistrés")
        shot("10-enregistres")
    }

    @Test
    fun settings() {
        start(Config(offline = true, brief = true, muted = listOf("Football"), followed = listOf("Climat")))
        screen.onNodeWithContentDescription("Réglages").performClick()
        wait("1 sujet suivi, 1 tag")
        shot("11-reglages")
        screen.onNodeWithText("À propos").performScrollTo()
        shot("12-reglages-bas")
        screen.onNodeWithText("Notifications et calme").performScrollTo().performClick()
        wait("Horaires calmes")
        screen.onNodeWithText("Ajouter un horaire").performScrollTo().performClick()
        wait("Nouvel horaire calme")
        shot("13-horaire")
        screen.onNodeWithText("09:00").performClick()
        wait("Choisir cette heure")
        shot("14-heure")
        tap("Choisir cette heure")
        wait("Nouvel horaire calme")
        screen.onAllNodesWithText("Sport").fetchSemanticsNodes().size.let { screen.onAllNodesWithText("Sport")[it - 1].performClick() }
        screen.onNodeWithContentDescription("Lundi", ignoreCase = true).performClick()
        tap("Ajouter cet horaire")
        wait("Horaire ajouté")
        assertEquals(1, app.store.config.value.calm.size)
        // The page, the list, then the feed: each where it was left.
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("1 horaire calme")
        screen.onNodeWithContentDescription("Retour").performClick()
        wait(articles[0].title)
    }

    private fun open(rubric: Rubric, section: String? = null, inside: Screen? = null) {
        scenario!!.onActivity { it.shell.settings(rubric, section, inside) }
        screen.waitForIdle()
    }

    /** Everything written on the page, on screen or below. */
    private fun written(node: SemanticsNode = screen.onAllNodes(isRoot()).onFirst().fetchSemanticsNode()): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap { written(it) }

    private fun headings() = screen.onAllNodes(isHeading()).fetchSemanticsNodes().flatMap { written(it) }

    private val full = Config(
        offline = true, brief = true, alerts = Alert.entries.toSet(), followed = listOf("Climat"), boosted = listOf("Espace"), muted = listOf("Football"),
        words = listOf("horoscope"), blocked = listOf("Un média"), downloadNotice = true, quiet = true,
    )

    @Test
    fun theSearchKnowsEverySection() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        app.updates.choose(UpdateMode.AUTO)
        start(full)
        SETTINGS.groupBy { it.rubric to it.inside }.forEach { (page, settings) ->
            open(page.first, inside = page.second)
            val title = if (page.second == null) page.first.label else "Notifications"
            wait(title)
            screen.waitUntil(5_000) { headings().firstOrNull() == title }
            shot("40-${page.first.name.lowercase()}" + if (page.second != null) "-detail" else "")
            // The name of the page is not said twice, and no section is forgotten.
            assertEquals(settings.map { it.section }.filter { it != title }.toSet(), headings().drop(1).toSet())
            val all = written()
            settings.forEach { setting -> setting.names.forEach { assertTrue("$it in $title", it in all) } }
        }
        assertEquals(Rubric.entries.toSet(), SETTINGS.map { it.rubric }.toSet())
    }

    @Test
    fun searchLeadsToTheSetting() {
        start(full)
        screen.onNodeWithContentDescription("Réglages").performClick()
        tap("Chercher un réglage")
        screen.onNode(hasSetTextAction()).performTextInput("zzz")
        wait("Aucun réglage avec ce mot")
        screen.onNodeWithContentDescription("Effacer").performClick()
        screen.onNode(hasSetTextAction()).performTextInput("WIFI mobile")
        wait("Lecture, Lecture hors connexion")
        shot("41-recherche")
        tap("Wi-Fi et mobile")
        wait("Articles gardés")
        shot("42-trouve")
        screen.onNodeWithText("Lecture hors connexion").assertIsDisplayed()
        // The search is over: back leads to the list.
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("Goûts et filtres")
        screen.onNodeWithText("À propos").performScrollTo()
        // A page opened by another one: back goes through both.
        open(Rubric.NOTICES, "Quand et combien", Screen.Notices)
        wait("Au plus par jour")
        screen.waitForIdle()
        screen.onNodeWithText("Heures calmes").assertIsDisplayed()
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("Notifications et calme")
        // What is already open is not opened twice.
        open(Rubric.READING)
        scenario!!.onActivity { assertEquals(listOf(Screen.Feed, Screen.Settings, Screen.Part(Rubric.READING)), it.shell.screens.toList()) }
    }

    @Test
    fun looks() {
        start()
        open(Rubric.LOOK)
        LookStyle.entries.forEach { style ->
            screen.onNodeWithText(style.label).performClick()
            screen.waitForIdle()
            assertEquals(style, app.store.config.value.style)
            shot("43-apparence-${style.name.lowercase()}")
        }
        screen.onNodeWithText("Grand").performScrollTo().performClick()
        assertEquals(TextSize.LARGE, app.store.config.value.textSize)
        app.tiles.mark(true)
        open(Rubric.TILE)
        wait("Elle est dans ton volet.")
        shot("44-tuile-ajoutee")
    }

    @Test
    @Setup(fontScale = 2f)
    fun largestText() {
        start(full)
        open(Rubric.FEED)
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("Chercher un réglage")
        shot("45-grand-texte")
        listOf(Rubric.LOOK, Rubric.UPDATES, Rubric.TILE).forEach {
            open(it)
            wait(it.label)
            shot("46-grand-texte-${it.name.lowercase()}")
        }
    }

    @Test
    fun sources() {
        start()
        screen.onNodeWithContentDescription("Réglages").performClick()
        tap("Mon fil")
        wait("Choisir mes sources")
        tap("Choisir mes sources")
        wait("Généralistes")
        shot("15-sources")
        screen.onNodeWithContentDescription("Déplacer France 24").performClick()
        wait("Ses articles iront dans le thème choisi")
        shot("16-deplacer")
        screen.onAllNodesWithText("Tech").onLast().performClick()
        wait("France 24 est dans Tech")
        assertEquals(Theme.TECH, app.store.config.value.moved["france24"])
    }

    @Test
    fun ai() {
        val points = listOf(Point("Transports", "Une nouvelle ligne de nuit relie quatre capitales.", articles.take(2)), Point("Culture", "Le musée rouvre après trois ans.", listOf(articles[2])))
        start(Config(offline = false, ai = AiChoice(AiKind.CLAUDE, "un-modele")), summary = Summary("Claude", now - 3_600_000, "Une ligne de train de nuit et un musée qui rouvre font l’actualité.", points))
        wait("Résumé par Claude")
        shot("17-carte-ia")
        tap("Lire le résumé")
        wait("Refaire le résumé")
        shot("18-resume")
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("Lire le résumé")
        screen.onNodeWithContentDescription("Réglages").performClick()
        tap("Mon IA")
        wait("Changer d’IA")
        screen.onNodeWithText("Changer d’IA").performScrollTo().performClick()
        wait("Fournisseur")
        shot("19-mon-ia")
        assertNull(app.vault.get().ifEmpty { null })
    }

    @Test
    fun launcherReadsTheFeed() {
        start()
        wait(articles[0].title)
        val rows = app.contentResolver.query(FeedProvider.uri, null, null, null, null)!!
        assertEquals(listOf("title", "source", "link", "time", "image", "theme"), rows.columnNames.toList())
        assertTrue(rows.moveToFirst())
        assertEquals(articles[0].title, rows.getString(0))
        assertEquals("Monde", rows.getString(5))
        assertEquals("the same story is given once", 5, rows.count)
        rows.close()
    }

    @Test
    fun withoutConnection() {
        start()
        wait(articles[0].title)
        val manager = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).networkCallbacks.toList().forEach { it.onLost(ShadowNetwork.newInstance(1)) }
        wait("Hors connexion. 1 article est prêt à lire.")
        shot("21-hors-connexion")
        tap(articles[2].title)
        wait("article non téléchargé")
        tap(articles[0].title)
        wait("version téléchargée")
        wait("Un premier paragraphe")
    }

    /** A voice that never finishes its sentence. */
    @Implements(TextToSpeech::class)
    class SlowVoice : ShadowTextToSpeech() {
        @Implementation
        override fun speak(text: CharSequence, queueMode: Int, params: Bundle?, id: String?): Int {
            said += text.toString()
            return TextToSpeech.SUCCESS
        }
    }

    @Test
    @Setup(shadows = [SlowVoice::class])
    fun listening() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.FRENCH)
        start()
        wait(articles[0].title)
        tap(articles[0].title)
        screen.onNodeWithContentDescription("Écouter l’article").performClick()
        screen.waitUntil(10_000) { ShadowTextToSpeech.getLastTextToSpeechInstance() != null }
        val phone = ShadowTextToSpeech.getLastTextToSpeechInstance()
        Shadow.extract<ShadowTextToSpeech>(phone).onInitListener.onInit(TextToSpeech.SUCCESS)
        wait("Écoute en cours")
        assertTrue("nothing is said before the service runs", said.isEmpty())
        val service = Robolectric.buildService(VoiceService::class.java).create().startCommand(0, 1).get()
        screen.waitUntil(5_000) { said == listOf(articles[0].title) }
        screen.runOnIdle { Shadow.extract<ShadowTextToSpeech>(phone).utteranceProgressListener.onDone("2/0") }
        screen.waitUntil(5_000) { said.last() == "Un premier paragraphe inventé." }
        shot("22-ecoute")
        assertEquals(articles[0].title, shadowOf(service).lastForegroundNotification.extras.getString("android.title"))
        screen.onNodeWithContentDescription("Mettre en pause").performClick()
        wait("En pause")
        screen.onNodeWithContentDescription("Arrêter l’écoute").performClick()
        gone("En pause")
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun noticesAreChosenOneByOne() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        start(Config(offline = false, followed = listOf("Climat")))
        screen.onNodeWithContentDescription("Réglages").performClick()
        wait("Aucune notification")
        tap("Notifications et calme")
        wait("Aucune n’est active.")
        screen.onNodeWithText("Régler mes notifications").performScrollTo().performClick()
        wait("Une fois par jour")
        screen.onAllNodesWithText("Me prévenir").fetchSemanticsNodes().size.let { assertEquals(5, it) }
        shot("30-notifications")
        for (i in 0..4) screen.onAllNodesWithText("Me prévenir")[i].performScrollTo().performClick()
        screen.waitForIdle()
        val config = app.store.config.value
        assertTrue(config.brief && config.downloadNotice)
        assertEquals(Alert.entries.toSet(), config.alerts)
        screen.onNodeWithText("Climat").performScrollTo()
        shot("31-notifications")
        screen.onNodeWithText("Frandroid").performScrollTo().performClick()
        assertEquals(setOf("frandroid"), app.store.config.value.alertSources)
        shot("32-notifications")
        screen.onNodeWithText("Heures calmes").performScrollTo().performClick()
        wait("22:00")
        screen.onNodeWithText("Sans limite").performScrollTo()
        shot("33-notifications")
        tap("10")
        assertEquals(10, app.store.config.value.alertMost)
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("Actives : résumé du matin, infos importantes, sujets suivis, médias choisis, téléchargement.")
        shot("34-section")
    }

    @Test
    fun aNoticeOpensItsArticle() {
        start()
        wait(articles[2].title)
        scenario!!.onActivity { it.wanted.value = MainActivity.ARTICLE + articles[2].link }
        wait("site du média")
        scenario!!.onActivity { it.wanted.value = MainActivity.ARTICLE + "https://example.org/inconnu" }
        wait("n’est plus dans ton fil")
    }

    /** Runs [work] on the main thread, whose turn never comes by itself here. */
    private fun settle(work: suspend () -> Unit) {
        val job = app.scope.launch { work() }
        val end = System.currentTimeMillis() + 5_000
        while (!job.isCompleted && System.currentTimeMillis() < end) {
            Thread.sleep(20)
            ShadowLooper.idleMainLooper()
        }
        assertTrue(job.isCompleted)
    }

    @Test
    fun articleNoticesComeOnce() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        start(Config(offline = false, alerts = setOf(Alert.MEDIA), alertSources = setOf("lemonde")))
        wait(articles[0].title)
        val manager = shadowOf(app.getSystemService(NotificationManager::class.java))
        scenario!!.close() // Seen: nothing to tell.
        screen.waitForIdle()
        settle { app.alert() }
        assertEquals(0, manager.size())
        // The same articles, once the watch has forgotten one of them.
        app.watched.edit { it.copy(known = it.known!! - articles[2].link) }
        settle { app.alert() }
        val (over, own) = manager.allNotifications.partition { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("Le Monde", own.single().extras.getString("android.title"))
        // Touching the line over the articles must not take them away.
        assertEquals(0, over.single().flags and Notification.FLAG_AUTO_CANCEL)
        assertEquals(own.single().group, over.single().group)
        settle { app.alert() }
        assertEquals(2, manager.size())
    }

    @Test
    fun updates() {
        start()
        @Suppress("UNCHECKED_CAST")
        val state = Updates::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(app.updates) as MutableStateFlow<UpdateState>
        scenario!!.onActivity { it.wanted.value = MainActivity.UPDATES }
        wait("Version installée")
        shot("35-mises-a-jour-depart")
        assertTrue(screen.onAllNodesWithText("Utiliser les données mobiles").fetchSemanticsNodes().isEmpty())
        screen.runOnIdle { state.update { it.copy(found = Release("0.9.0", "Une page plus claire.\nUn défaut corrigé.", "https://example.org/a.apk", 3_400_000, null)) } }
        wait("La version 0.9.0 est disponible.")
        // Android has not allowed it yet: explained first, no page opened by itself.
        screen.onNodeWithText("Installer (3 Mo)").performScrollTo().performClick()
        wait("Android veut d’abord ton accord")
        assertEquals(UpdateStep.NONE, state.value.step)
        shot("36-mises-a-jour-version")
        screen.onNodeWithText("Automatique").performScrollTo().performClick()
        screen.onNodeWithText("Utiliser les données mobiles").performScrollTo().performClick()
        assertTrue(app.updates.state.value.mobile)
        shot("37-mises-a-jour-auto")
        screen.onNodeWithText("Donner mon accord").performScrollTo().performClick()
        assertEquals("android.settings.MANAGE_UNKNOWN_APP_SOURCES", shadowOf(app).nextStartedActivity.action)
        screen.onNodeWithText("Ne rien faire").performScrollTo().performClick()
        assertEquals(UpdateMode.OFF, app.updates.state.value.mode)
    }

    @Test
    fun thePageStaysWhenAndroidBuildsTheScreenAgain() {
        start(full)
        open(Rubric.BACKUP)
        wait("Dans le fichier")
        scenario!!.recreate()
        wait("Dans le fichier")
        screen.onNodeWithContentDescription("Retour").performClick()
        wait("Chercher un réglage")
    }

    @Test
    @Setup(shadows = [Signed::class])
    fun underSindryCore() {
        PretendCore.install(app, relays = true, style = "INK")
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(Hub.CORE, "Main"))
        shadowOf(app.packageManager).addIntentFilterForActivity(ComponentName(Hub.CORE, "Main"), IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        start(full)
        screen.waitUntil(5_000) { app.updates.state.value.relayed && app.shared.value != null }
        screen.onNodeWithContentDescription("Réglages").performClick()
        wait("Par Sindry Core")
        shot("47-core-reglages")
        open(Rubric.UPDATES)
        wait("Sindry Core s’occupe des mises à jour.")
        shot("48-core-mises-a-jour")
        listOf("Automatique", "Vérifier maintenant").forEach { assertTrue(it, screen.onAllNodesWithText(it).fetchSemanticsNodes().isEmpty()) }
        tap("Ouvrir Sindry Core")
        assertEquals(Hub.CORE, shadowOf(app).nextStartedActivity.component?.packageName ?: Hub.CORE)
        open(Rubric.LOOK)
        wait("Sindry Core choisit l’apparence")
        shot("49-core-apparence")
        assertTrue(screen.onAllNodesWithText("Couleurs du fond").fetchSemanticsNodes().isEmpty())
        assertEquals("its own choice is kept", full.style, app.store.config.value.style)
        PretendCore.style = null
        app.askLook()
        wait("Couleurs du fond")
        open(Rubric.ABOUT)
        wait("Sindry Core peut lire et remettre tes réglages")
    }

    @Test
    fun downloadNotice() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        fun last() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single().extras
        Notices.downloading(app, 12, 50)
        assertEquals("12 sur 50", last().getString("android.text"))
        Notices.downloaded(app, OfflineState(ready = setOf("a", "b"), problem = "1 article refusé par son site."))
        assertEquals("2 articles prêts", last().getString("android.title"))
        assertEquals("1 article refusé par son site.", last().getString("android.text"))
    }

    @Test
    fun refusedTextOffersTheBrowser() {
        start()
        wait(articles[2].title)
        tap(articles[2].title) // Only the first one is on the pretend phone.
        wait("site du média")
        screen.onNodeWithContentDescription("Mode lecture").performClick()
        wait("n’est pas accessible")
        screen.onNodeWithText("Ouvrir dans le navigateur").assertIsDisplayed()
        shot("28-refus")
        screen.onNodeWithContentDescription("Options de l’article").performClick()
        wait("Bloquer")
        shot("29-menu")
    }

    @Test
    fun stoppedPageExplainsItself() {
        start()
        wait(articles[0].title)
        tap(articles[0].title)
        wait("site du média")
        fun find(view: View): WebView? = view as? WebView ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        scenario!!.onActivity { activity ->
            val web = find(activity.window.decorView)!!
            web.webViewClient.onRenderProcessGone(web, object : RenderProcessGoneDetail() {
                override fun didCrash() = true
                override fun rendererPriorityAtExit() = 0
            })
        }
        wait("La page du média s’est arrêtée")
        shot("26-arret")
        tap("Recharger")
        gone("La page du média s’est arrêtée")
    }

    @Test
    fun morningNotice() {
        shadowOf(app).grantPermissions("android.permission.POST_NOTIFICATIONS")
        Notices.titles(app, articles.take(5))
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Tes 5 titres du matin", shown.extras.getString("android.title"))
        app.store.edit { it.copy(brief = true, briefAt = 450) }
        Planner.plan(app, app.store.config.value)
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.last()
        assertTrue(alarm.triggerAtMs > now)
        MorningReceiver().onReceive(app, Intent(app, MorningReceiver::class.java))
        assertTrue(app.getSystemService(JobScheduler::class.java).allPendingJobs.any { it.id == Planner.BRIEF })
    }

    @Test
    fun emptyFeedExplainsItself() {
        start(Config(offline = false, switches = Catalog.all(Config()).associate { it.id to false }), emptyList())
        wait("Aucun article ici")
        shot("20-vide")
    }

    private companion object {
        val said = ArrayList<String>()
    }
}
