package app.featherlauncher.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Counts the launches made from Feather, so the most used apps can come first under their letter.
 * Kept in its own file, which is left out of backups.
 */
class AppUsage(context: Context) {
    private val store: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Goes up with every launch, so lists can tell whether their order is outdated. */
    var version = 0
        private set

    fun record(app: AppModel) {
        val key = app.stableId.toString()
        val now = System.currentTimeMillis().toDouble() / HALF_LIFE_MS
        val old = if (store.contains(key)) store.getFloat(key, 0f).toDouble() else null
        store.edit { putFloat(key, addLaunch(old, now).toFloat()) }
        version++
    }

    /** Higher means used more; apps never launched from here come last. */
    fun scoreOf(app: AppModel): Float = store.getFloat(app.stableId.toString(), Float.NEGATIVE_INFINITY)

    companion object {
        private const val FILE = "app_usage"
        private val HALF_LIFE_MS = TimeUnit.DAYS.toMillis(14).toDouble()

        /**
         * A launch loses half its weight every half-life. Storing log2 of the total, measured from a fixed
         * date, keeps the order right without ever rewriting the apps that were not launched.
         */
        fun addLaunch(score: Double?, now: Double): Double =
            if (score == null) now else max(score, now) + ln(1 + 2.0.pow(-abs(score - now))) / ln(2.0)
    }
}
