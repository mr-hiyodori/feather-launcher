package app.featherlauncher.helper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils

/** Above this luminance black text has more contrast than white (WCAG contrast crossover). */
private const val DARK_TEXT_LUMINANCE = 0.179

/**
 * Tells whether text drawn straight on the wallpaper should be dark, now and after each wallpaper
 * change. Reports nothing when Android cannot describe the wallpaper; the theme color is used then.
 */
class WallpaperTextWatcher(context: Context, private val onChanged: (darkText: Boolean) -> Unit) {
    private val manager = WallpaperManager.getInstance(context.applicationContext)
    private var listener: WallpaperManager.OnColorsChangedListener? = null

    fun start() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1 || listener != null) return
        listener = WallpaperManager.OnColorsChangedListener { colors, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) colors?.let { onChanged(needsDarkText(it)) }
        }.also { manager.addOnColorsChangedListener(it, Handler(Looper.getMainLooper())) }
    }

    /** Asks the system service, so call it off the main thread. */
    fun read(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        return try {
            manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.let(::needsDarkText)
        } catch (e: Exception) {
            logFailure("getWallpaperColors", e)
            null
        }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return
        listener?.let(manager::removeOnColorsChangedListener)
        listener = null
    }

    @RequiresApi(Build.VERSION_CODES.O_MR1)
    private fun needsDarkText(colors: WallpaperColors): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        } else {
            ColorUtils.calculateLuminance(colors.primaryColor.toArgb()) > DARK_TEXT_LUMINANCE
        }
}
