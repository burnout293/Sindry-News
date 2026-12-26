package io.github.burnout293.news.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.R
import io.github.burnout293.news.system.Notices
import io.github.burnout293.news.system.Planner
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the tile shows. Some phones cut [detail] after 6 letters: what matters comes first. */
private data class Face(val on: Boolean, val detail: String)

/** The tile of the app: downloads the articles, to read them without a connection. */
class TripTile : TileService() {
    private val app get() = application as NewsApp
    private var watch: Job? = null

    private fun faces() = combine(app.trip, app.offline.state, app.online, app.store.config) { trip, offline, online, config ->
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
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        else collapse(intent)
    }

    override fun onTileAdded() {
        app.tiles.mark(true)
        app.scope.launch { show(faces().first()) }
    }

    override fun onTileRemoved() = app.tiles.mark(false)

    override fun onStartListening() {
        app.tiles.mark(true) // Only a tile in the panel is listened to.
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
        tile.label = getString(R.string.tile_download) // Android keeps the old name after an update of the app.
        tile.state = if (face.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = face.detail
        if (Build.VERSION.SDK_INT >= 30) tile.stateDescription = face.detail
        tile.updateTile()
    }

    private fun open(page: String) {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Notices.open(this, page))
        else collapse(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(MainActivity.PAGE, page))
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun collapse(intent: Intent) = startActivityAndCollapse(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
