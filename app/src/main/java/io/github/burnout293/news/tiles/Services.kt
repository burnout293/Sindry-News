package io.github.burnout293.news.tiles

import android.annotation.SuppressLint
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.data.clock
import io.github.burnout293.news.system.Notices
import io.github.burnout293.news.system.Planner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the five tiles share. */
abstract class NewsTile : TileService() {
    protected val app get() = application as NewsApp
    private var watch: Job? = null

    /** The face of the tile, again at each change. */
    abstract fun faces(): Flow<Face>

    override fun onCreate() {
        super.onCreate()
        app.tiles.follow()
    }

    override fun onTileAdded() {
        app.tiles.mark(javaClass, true)
        // Drawn at once: Android listens to an active tile only when asked, and it would stay blank until then.
        app.scope.launch { show(faces().first()) }
    }

    override fun onTileRemoved() = app.tiles.mark(javaClass, false)

    override fun onStartListening() {
        app.tiles.mark(javaClass, true) // Only a tile in the panel is listened to.
        watch?.cancel()
        watch = app.scope.launch { faces().distinctUntilChanged().collect(::show) }
    }

    override fun onStopListening() {
        watch?.cancel()
    }

    override fun onDestroy() {
        watch?.cancel()
        super.onDestroy()
    }

    private fun show(face: Face) {
        val tile = qsTile ?: return
        tile.label = app.tiles.name(javaClass)
        tile.state = if (face.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = face.detail
        if (Build.VERSION.SDK_INT >= 30) tile.stateDescription = face.detail
        tile.updateTile()
        app.tiles.shown(javaClass, face)
    }

    protected fun open(page: String, wish: NewsApp.Wish? = null) {
        app.wish = wish
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Notices.open(this, page))
        else collapse(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(MainActivity.PAGE, page))
    }

    /** Runs [action] once the phone is really unlocked: before that, the panel would stay open over the page. */
    protected fun unlocked(action: () -> Unit) {
        if (!isLocked) return action()
        unlockAndRun {
            app.scope.launch {
                withTimeoutOrNull(3_000) { while (isLocked) delay(50) }
                action()
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    protected fun collapse(intent: Intent) = startActivityAndCollapse(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Reads the main titles aloud; then pauses and goes on, whatever is being read. */
class ListenTile : NewsTile() {
    override fun faces() = combine(app.voice.state, app.voice.problem) { _, _ -> Tiles.listenFace(app) }

    override fun onClick() {
        val voice = app.voice
        when {
            voice.state.value != null -> voice.toggle()
            // Known since the last try: the page tells what to do.
            voice.problem.value?.voice == true -> open(MainActivity.LISTEN)
            !voice.startNews(app) { open(MainActivity.LISTEN) } -> open(MainActivity.LISTEN, NewsApp.Wish.LISTEN)
        }
    }
}

/** Prepares the summary now, and opens it. */
class DigestTile : NewsTile() {
    override fun faces() = combine(app.store.config, app.summary, app.titles) { _, _, _ -> Tiles.digestFace(app) }

    override fun onClick() {
        val config = app.store.config.value
        unlocked {
            when {
                !Tiles.usesAi(config) -> open(MainActivity.TITLES, NewsApp.Wish.DIGEST)
                config.ai == null -> open(MainActivity.AI)
                else -> open(MainActivity.SUMMARY, NewsApp.Wish.DIGEST)
            }
        }
    }
}

/** Downloads the articles before a journey without a connection. */
class TripTile : NewsTile() {
    override fun faces() = combine(app.trip, app.offline.state, app.online, app.store.config) { trip, offline, online, config ->
        val n = offline.ready.size
        when {
            (trip || offline.running) && offline.total > 0 -> Face(true, "${offline.done}/${offline.total}")
            trip || offline.running -> Face(true, "En cours")
            !online -> Face(false, "Réseau absent")
            !config.offline -> Face(false, "À activer")
            n == 0 && offline.problem != null -> Face(false, "Échec")
            else -> Face(false, if (n > 1) "$n articles" else if (n == 1) "1 article" else "Vide")
        }
    }

    override fun onClick() {
        val config = app.store.config.value
        when {
            // Under way, not allowed, or on mobile data without the user's agreement: the settings say it all.
            app.trip.value || app.offline.state.value.running || !config.offline -> open(MainActivity.OFFLINE)
            !app.online.value -> connect()
            getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered && !config.offlineOnMobile -> open(MainActivity.OFFLINE)
            else -> {
                app.trip.value = true
                Planner.trip(app, config)
            }
        }
    }

    private fun connect() {
        val intent = Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 0, intent, android.app.PendingIntent.FLAG_IMMUTABLE))
        else collapse(intent)
    }
}

/** Opens the saved articles. How many there are is nobody's business on a locked screen. */
class SavedTile : NewsTile() {
    override fun faces() = app.store.saved.map { list ->
        Face(false, if (isLocked) null else if (list.isEmpty()) "Vide" else if (list.size > 1) "${list.size} articles" else "1 article")
    }

    override fun onClick() = unlocked { open(MainActivity.SAVED) }
}

/** Switches the morning notification. */
class MorningTile : NewsTile() {
    override fun faces() = app.store.config.map { config ->
        when {
            !Notices.allowed(app) -> Face(false, "Bloqué")
            config.brief -> Face(true, clock(config.briefAt))
            else -> Face(false, "Coupé")
        }
    }

    override fun onClick() {
        if (Notices.allowed(app)) app.store.edit { it.copy(brief = !it.brief) } else open(MainActivity.MORNING, NewsApp.Wish.MORNING)
    }
}
