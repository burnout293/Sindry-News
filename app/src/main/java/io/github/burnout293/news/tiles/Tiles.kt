package io.github.burnout293.news.tiles

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.edit
import io.github.burnout293.news.MainActivity
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.R
import io.github.burnout293.news.data.BriefKind
import io.github.burnout293.news.data.Config
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What a tile shows. Some phones cut [detail] after 6 letters: what matters comes first. */
data class Face(val on: Boolean, val detail: String?)

/** A quick tile: [page] is where a long press leads. [active] ones are told when to change, the others look each time the panel opens. */
data class QuickTile(val type: Class<out TileService>, @param:StringRes val name: Int, @param:DrawableRes val icon: Int, val why: String, val page: String, val active: Boolean)

class Tiles(private val app: NewsApp) {
    private val notes = app.getSharedPreferences("tiles", Context.MODE_PRIVATE)
    private val _added = MutableStateFlow(notes.getStringSet("added", null).orEmpty().toSet())

    /** Class names of the tiles in the user's panel, as far as Android said. */
    val added: StateFlow<Set<String>> = _added.asStateFlow()
    private var following = false

    fun mark(type: Class<*>, there: Boolean) {
        _added.update { if (there) it + type.name else it - type.name }
        notes.edit { putStringSet("added", _added.value) }
    }

    /** Remembers what a tile shows, even once the app is closed. */
    fun shown(type: Class<*>, face: Face) = notes.edit { putString(type.name, trace(type, face)) }

    /** The name counts too: Android keeps the old one after an update of the app. */
    private fun trace(type: Class<*>, face: Face) = name(type) + face

    fun name(type: Class<*>): String = app.getString(all.first { it.type == type }.name)

    /** Asks Android to redraw the active tiles whenever what they show changes. */
    fun follow() {
        if (following) return
        following = true
        val listen = combine(app.voice.state, app.voice.problem) { _, _ -> listenFace(app) }
        val digest = combine(app.store.config, app.summary, app.titles) { _, _, _ -> digestFace(app) }
        for ((type, faces) in listOf(ListenTile::class.java to listen, DigestTile::class.java to digest)) app.scope.launch {
            faces.distinctUntilChanged().collect { face ->
                // Never without a reason: Android may leave a tile grey when it is asked during an update of the app.
                if (type.name !in added.value || notes.getString(type.name, null) == trace(type, face)) return@collect
                try {
                    TileService.requestListeningState(app, ComponentName(app, type))
                } catch (e: RuntimeException) {
                    Log.w("Tiles", "Tile not told", e) // Some phones have no panel for tiles.
                }
            }
        }
    }

    companion object {
        val all = listOf(
            QuickTile(ListenTile::class.java, R.string.tile_listen, R.drawable.g_headphones, "Lit les 5 titres principaux à voix haute. Un nouvel appui met en pause.", MainActivity.LISTEN, true),
            QuickTile(DigestTile::class.java, R.string.tile_digest, R.drawable.g_newspaper, "Prépare ton résumé et l’ouvre : titres ou IA, selon ton réglage.", MainActivity.MORNING, true),
            QuickTile(TripTile::class.java, R.string.tile_trip, R.drawable.g_download, "Télécharge les derniers articles, pour un trajet sans réseau.", MainActivity.OFFLINE, false),
            QuickTile(SavedTile::class.java, R.string.tile_saved, R.drawable.g_bookmark, "Ouvre tes articles enregistrés.", MainActivity.SAVED, false),
            QuickTile(MorningTile::class.java, R.string.tile_morning, R.drawable.g_sunrise, "Active ou coupe la notification du matin.", MainActivity.MORNING, false),
        )

        private val WHEN = DateTimeFormatter.ofPattern("HH:mm, d/MM")

        /** A date and not "yesterday": the tile can stay unchanged for days. */
        fun moment(time: Long, zone: ZoneId = ZoneId.systemDefault()): String = WHEN.format(Instant.ofEpochMilli(time).atZone(zone))

        fun listenFace(app: NewsApp): Face {
            val now = app.voice.state.value
            return when {
                now?.playing == true -> Face(true, "Lecture")
                now != null -> Face(false, "Pause")
                app.voice.problem.value != null -> Face(false, if (app.voice.problem.value?.voice == true) "Voix à régler" else "Vide")
                else -> Face(false, "5 titres")
            }
        }

        fun usesAi(config: Config) = config.briefKind == BriefKind.AI

        fun digestFace(app: NewsApp): Face {
            val config = app.store.config.value
            if (usesAi(config) && config.ai == null) return Face(false, "IA à ajouter")
            val last = if (usesAi(config)) app.summary.value else app.titles.value
            return Face(false, last?.let { moment(it.at) } ?: "À préparer")
        }
    }
}
