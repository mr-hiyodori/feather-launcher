package app.featherlauncher.helper

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

/**
 * Memory-bounded, async bitmap icon cache.
 *
 * Unlike caching raw AdaptiveIconDrawable instances (which retain large multi-layer
 * resources and decode synchronously on the UI thread), every icon is rasterized on
 * Dispatchers.IO directly to the target display size (~36dp) so each entry costs ~14–25 KB
 * and scrolling never triggers PackageManager/LauncherApps IPC on the main thread.
 */
object Icons {

    private val PACK_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.gau.go.launcherex.theme",
        "com.novalauncher.THEME",
        "com.teslacoilsw.launcher.THEME",
    )
    private val PACK_CATEGORIES = listOf("com.anddoes.launcher.THEME")

    data class Pack(val packageName: String, val label: String)

    // Bounded 4–8 MiB memory cache measured in KiB (128+ rasterized 36dp icons use ~2 MiB total).
    private val maxCacheKb: Int =
        ((Runtime.getRuntime().maxMemory() / 1024L) / 16L).toInt().coerceIn(4 * 1024, 8 * 1024)

    private val cache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    @Volatile
    private var filterPack: String? = null

    @Volatile
    private var filter: AppFilter? = null

    @Volatile
    private var prewarmJob: Job? = null

    fun cacheKey(
        pack: String,
        packageName: String,
        className: String?,
        user: UserHandle,
    ): String = "$pack|${user.hashCode()}|$packageName|${className.orEmpty()}"

    /** O(1) main-thread memory cache read; never performs IPC or decoding. */
    fun getCached(key: String): Bitmap? = cache.get(key)

    /** Resolves and rasterizes an icon off the main thread. */
    suspend fun load(
        context: Context,
        packageName: String,
        className: String?,
        user: UserHandle,
        label: String,
        pack: String = Prefs(context).iconPack,
    ): Bitmap {
        val key = cacheKey(pack, packageName, className, user)
        cache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            val appContext = context.applicationContext
            val targetPx = 42.dpToPx().coerceIn(56, 168)
            val drawable = packIcon(appContext, pack, packageName, className)
                ?: systemIcon(appContext, packageName, className, user)
            val bitmap = if (drawable != null) {
                rasterize(drawable, targetPx)
            } else {
                monogram(appContext, label, packageName, targetPx)
            }
            cache.put(key, bitmap)
            bitmap
        }
    }

    /**
     * Gently warms the icon cache off the main thread right after the app list loads,
     * eliminating first-scroll icon decoding hitches.
     */
    fun prewarm(context: Context, scope: CoroutineScope, apps: List<AppModel>) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        if (!prefs.showDrawerAppIcons && !prefs.showHomeAppIcons) return
        val pack = prefs.iconPack

        prewarmJob?.cancel()
        prewarmJob = scope.launch(Dispatchers.IO) {
            // Let first Home frame settle before touching PackageManager/ApkAssets.
            delay(350L)
            if (pack.isNotEmpty()) appFilter(appContext, pack)
            val targetPx = 42.dpToPx().coerceIn(56, 168)
            var warmed = 0
            for (item in apps) {
                ensureActive()
                val user = item.user ?: continue
                if (item.appPackage.isEmpty()) continue
                val className = (item as? AppModel.App)?.activityClassName
                val key = cacheKey(pack, item.appPackage, className, user)
                if (cache.get(key) != null) continue
                val drawable = packIcon(appContext, pack, item.appPackage, className)
                    ?: systemIcon(appContext, item.appPackage, className, user)
                val bitmap = if (drawable != null) {
                    rasterize(drawable, targetPx)
                } else {
                    monogram(appContext, item.appLabel, item.appPackage, targetPx)
                }
                cache.put(key, bitmap)
                warmed++
                // Pace tail pre-warming gently so large multi-split APKs don't spike mmap/CPU.
                if (warmed > 18) delay(15L)
            }
        }
    }

    fun evictPackage(packageName: String) {
        val needle = "|$packageName|"
        val snapshot = cache.snapshot()
        for (key in snapshot.keys) {
            if (key.contains(needle)) cache.remove(key)
        }
    }

    fun clearCache() {
        prewarmJob?.cancel()
        cache.evictAll()
        filterPack = null
        filter = null
    }

    fun sizedDrawable(resources: Resources, bitmap: Bitmap, sizePx: Int): Drawable {
        return BitmapDrawable(resources, bitmap).apply {
            setBounds(0, 0, sizePx, sizePx)
        }
    }

    fun packs(context: Context): List<Pack> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, String>()
        val add: (android.content.pm.ResolveInfo) -> Unit = { activity ->
            val pkg = activity.activityInfo.packageName
            if (pkg !in found) found[pkg] = activity.loadLabel(pm).toString()
        }
        PACK_ACTIONS.forEach { action ->
            pm.queryIntentActivities(Intent(action), 0).forEach(add)
        }
        PACK_CATEGORIES.forEach { category ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).forEach(add)
        }
        return found.map { Pack(it.key, it.value) }.sortedBy { it.label.lowercase() }
    }

    private fun rasterize(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null &&
            drawable.bitmap.width <= sizePx && drawable.bitmap.height <= sizePx
        ) {
            return drawable.bitmap
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }

    private fun packIcon(context: Context, pack: String, packageName: String, className: String?): Drawable? {
        if (pack.isEmpty()) return null
        val drawableName = appFilter(context, pack)?.drawableFor(packageName, className) ?: return null
        return try {
            val resources = context.packageManager.getResourcesForApplication(pack)
            var id = resources.getIdentifier(drawableName, "drawable", pack)
            if (id == 0) id = resources.getIdentifier(drawableName, "mipmap", pack)
            if (id == 0) null else ResourcesCompat.getDrawable(resources, id, null)
        } catch (e: Exception) {
            logFailure("packIcon", e)
            null
        }
    }

    private fun systemIcon(
        context: Context,
        packageName: String,
        className: String?,
        user: UserHandle,
    ): Drawable? {
        return try {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            val activities = launcherApps.getActivityList(packageName, user)
            val match = activities.firstOrNull { className.isNullOrEmpty() || it.componentName.className == className }
                ?: activities.firstOrNull()
            match?.getIcon(context.resources.displayMetrics.densityDpi)
        } catch (e: Exception) {
            logFailure("systemIcon", e)
            null
        }
    }

    private fun monogram(context: Context, label: String, seed: String, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.HSVToColor(floatArrayOf((abs(seed.hashCode()) % 360).toFloat(), 0.42f, 0.52f))
        val corner = size * 0.28f
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), corner, corner, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.5f
        paint.typeface = typeface(context)
        val metrics = paint.fontMetrics
        canvas.drawText(
            label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
            size / 2f,
            size / 2f - (metrics.ascent + metrics.descent) / 2f,
            paint,
        )
        return bitmap
    }

    private fun typeface(context: Context): Typeface = when (Prefs(context).fontFamily) {
        Constants.Font.MONOSPACE -> Typeface.MONOSPACE
        Constants.Font.SERIF -> Typeface.SERIF
        Constants.Font.SANS -> Typeface.SANS_SERIF
        else -> Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    private fun appFilter(context: Context, pack: String): AppFilter? {
        if (filterPack == pack) return filter
        synchronized(this) {
            if (filterPack == pack) return filter
            val parsed = try {
                val resources = context.packageManager.getResourcesForApplication(pack)
                val id = resources.getIdentifier("appfilter", "xml", pack)
                val result = AppFilter()
                if (id != 0) {
                    val parser = resources.getXml(id)
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && parser.name == "item") {
                            val component = parser.getAttributeValue(null, "component")
                            val drawable = parser.getAttributeValue(null, "drawable")
                            if (!component.isNullOrBlank() && !drawable.isNullOrBlank()) {
                                result.add(component, drawable)
                            }
                        }
                        event = parser.next()
                    }
                    parser.close()
                }
                result
            } catch (e: Exception) {
                logFailure("appFilter", e)
                AppFilter()
            }
            filter = parsed
            filterPack = pack
            return parsed
        }
    }
}
