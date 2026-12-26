package io.github.burnout293.news

import android.content.ComponentName
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import io.github.burnout293.news.tiles.Tiles
import io.github.burnout293.news.ui.Root
import io.github.burnout293.news.ui.Shell
import java.util.function.Consumer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as NewsApp

    /** Set once the interface exists. */
    var shell: Shell? = null

    /** Whether the phone can blur the wallpaper right now: Android turns it off to save energy. */
    val canBlur = MutableStateFlow(false)
    private var blurListener: Any? = null
    private var blurred = false

    /** Grows each time the app comes back, to check again what the user may have changed in Android's settings. */
    val returns = MutableStateFlow(0)

    /** The page a notification or a tile asked for, until it is shown. */
    val wanted = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 31) watchBlur()
        if (savedInstanceState == null) wanted.value = page(intent)
        setContent { Root(this, app) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        page(intent)?.let { wanted.value = it }
    }

    private fun page(intent: Intent): String? {
        if (intent.action != TileService.ACTION_QS_TILE_PREFERENCES) return intent.getStringExtra(PAGE)
        // A long press on a tile: its own page.
        @Suppress("DEPRECATION")
        val tile = intent.getParcelableExtra<ComponentName>(Intent.EXTRA_COMPONENT_NAME)?.className
        return Tiles.all.find { it.type.name == tile }?.page ?: TILES
    }

    override fun onStart() {
        super.onStart()
        returns.value++
        app.tiles.follow()
        app.scope.launch {
            val answered = app.news.refresh()
            val metered = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
            val config = app.store.config.value
            if (answered && config.offline && (config.offlineOnMobile || !metered)) app.download()
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 31) unwatchBlur()
        super.onDestroy()
    }

    @RequiresApi(31)
    private fun watchBlur() {
        val listener = Consumer<Boolean> { canBlur.value = it }
        blurListener = listener
        windowManager.addCrossWindowBlurEnabledListener(listener)
    }

    @RequiresApi(31)
    private fun unwatchBlur() {
        @Suppress("UNCHECKED_CAST")
        (blurListener as? Consumer<Boolean>)?.let(windowManager::removeCrossWindowBlurEnabledListener)
    }

    /** Blurs the wallpaper behind the app. */
    fun blur(on: Boolean) {
        if (Build.VERSION.SDK_INT < 31 || on == blurred) return
        blurred = on
        window.attributes = window.attributes.apply {
            blurBehindRadius = if (on) (BLUR_DP * resources.displayMetrics.density).toInt() else 0
            flags = if (on) flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND else flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        }
    }

    companion object {
        const val PAGE = "page"
        const val SUMMARY = "summary"
        const val TITLES = "titles"
        const val SAVED = "saved"
        const val LISTEN = "listen"
        const val OFFLINE = "offline"
        const val MORNING = "morning"
        const val AI = "ai"
        const val TILES = "tiles"
        private const val BLUR_DP = 26
    }
}
