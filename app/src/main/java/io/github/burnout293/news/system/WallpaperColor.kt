package io.github.burnout293.news.system

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Main colour of the wallpaper in place, when Android knows it. */
class WallpaperColor(context: Context) {
    private val manager = WallpaperManager.getInstance(context)
    private val _accent = MutableStateFlow<Int?>(null)
    val accent: StateFlow<Int?> = _accent.asStateFlow()

    init {
        if (Build.VERSION.SDK_INT >= 27) watch()
    }

    @RequiresApi(27)
    private fun watch() {
        fun read(colors: WallpaperColors?) {
            _accent.value = colors?.primaryColor?.toArgb()
        }
        manager.addOnColorsChangedListener({ colors, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) read(colors)
        }, Handler(Looper.getMainLooper()))
        read(manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM))
    }
}
