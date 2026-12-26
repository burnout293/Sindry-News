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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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

    override fun onTileAdded() = app.tiles.mark(javaClass, true)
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
        tile.state = if (face.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = face.detail
        if (Build.VERSION.SDK_INT >= 30) tile.stateDescription = face.detail
        tile.updateTile()
    }

    protected fun open(page: String, wish: NewsApp.Wish? = null) {
        app.wish = wish
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Notices.open(this, page))
        else collapse(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(MainActivity.PAGE, page))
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
        val go = Runnable {
            when {
                !Tiles.usesAi(config) -> open(MainActivity.TITLES, NewsApp.Wish.DIGEST)
                config.ai == null -> open(MainActivity.AI)
                else -> open(MainActivity.SUMMARY, NewsApp.Wish.DIGEST)
            }
        }
        if (isLocked) unlockAndRun(go) else go.run()
    }
}

/** Downloads the articles before a journey without a connection. */
class TripTile : NewsTile() {
    override fun faces() = combine(app.trip, app.offline.state, app.online, app.store.config) { trip, offline, online, config ->
        val n = offline.ready.size
        when {
            (trip || offline.running) && offline.total > 0 -> Face(true, "${offline.done} sur ${offline.total}")
            trip || offline.running -> Face(true, "Préparation")
            !online -> Face(false, "Pas de réseau")
            !config.offline -> Face(false, "À activer")
            else -> Face(false, if (n > 1) "$n articles prêts" else if (n == 1) "1 article prêt" else "Rien de prêt")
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
        Face(false, if (isLocked) null else if (list.isEmpty()) "Rien pour le moment" else if (list.size > 1) "${list.size} articles" else "1 article")
    }

    override fun onClick() = if (isLocked) unlockAndRun { open(MainActivity.SAVED) } else open(MainActivity.SAVED)
}

/** Switches the morning notification. */
class MorningTile : NewsTile() {
    override fun faces() = app.store.config.map { config ->
        when {
            !Notices.allowed(app) -> Face(false, "À autoriser")
            config.brief -> Face(true, "À " + clock(config.briefAt))
            else -> Face(false, "Coupé")
        }
    }

    override fun onClick() {
        if (Notices.allowed(app)) app.store.edit { it.copy(brief = !it.brief) } else open(MainActivity.MORNING, NewsApp.Wish.MORNING)
    }
}
