package app.featherlauncher.helper

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.UserHandle
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One of the actions an app offers when it is held, such as "New chat". */
class AppShortcut(val label: String, val icon: Drawable?, val info: ShortcutInfo)

object AppShortcuts {
    private const val MAX = 5
    private const val ICON_DP = 24

    /** A round icon or photo fills 79% of its square, so anything well below that is a bare symbol. */
    private const val SYMBOL_MAX_COVERAGE = 0.72

    /** Android only answers the default launcher, so anywhere else this is simply empty. */
    suspend fun load(context: Context, packageName: String, className: String?, user: UserHandle): List<AppShortcut> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return emptyList()
        return withContext(Dispatchers.IO) {
            try {
                query(context, packageName, className, user)
            } catch (e: Exception) {
                logFailure("loadShortcuts", e)
                emptyList()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.N_MR1)
    private fun query(context: Context, packageName: String, className: String?, user: UserHandle): List<AppShortcut> {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
            )
        if (!className.isNullOrEmpty()) query.setActivity(ComponentName(packageName, className))

        val iconPx = ICON_DP.dpToPx()
        val resources = context.resources
        val onDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return launcherApps.getShortcuts(query, user).orEmpty()
            .filter { it.isEnabled }
            .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
            .mapNotNull { info ->
                val label = (info.shortLabel ?: info.longLabel)?.toString()?.trim()
                if (label.isNullOrEmpty()) null else info to label
            }
            .take(MAX)
            .map { (info, label) ->
                val icon = launcherApps.getShortcutIconDrawable(info, resources.displayMetrics.densityDpi)
                AppShortcut(label, icon?.let { draw(it, iconPx, onDark) }?.toDrawable(resources), info)
            }
    }

    private fun draw(icon: Drawable, sizePx: Int, onDark: Boolean): Bitmap {
        val bitmap = icon.toBitmap(sizePx, sizePx)
        // Adaptive icons always bring their own background.
        val hasBackground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && icon is AdaptiveIconDrawable
        return if (hasBackground) bitmap else readable(bitmap, onDark)
    }

    /** Many apps ship a bare black or white symbol. One that would vanish on the menu gets a disc behind it. */
    private fun readable(icon: Bitmap, onDark: Boolean): Bitmap {
        val pixels = IntArray(icon.width * icon.height)
        icon.getPixels(pixels, 0, icon.width, 0, 0, icon.width, icon.height)
        val solid = pixels.filter { Color.alpha(it) > 128 }
        if (solid.isEmpty() || solid.size > pixels.size * SYMBOL_MAX_COVERAGE) return icon

        val luminance = solid.sumOf { ColorUtils.calculateLuminance(it) } / solid.size
        if (if (onDark) luminance > 0.15 else luminance < 0.6) return icon

        val size = icon.width.toFloat()
        val inset = size * 0.2f
        return createBitmap(icon.width, icon.height).applyCanvas {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.color = if (onDark) Color.WHITE else Color.DKGRAY
            drawCircle(size / 2, size / 2, size / 2, paint)
            drawBitmap(icon, null, RectF(inset, inset, size - inset, size - inset), paint)
        }
    }
}
