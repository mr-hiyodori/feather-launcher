package app.featherlauncher.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.featherlauncher.MainViewModel
import app.featherlauncher.data.Prefs
import app.featherlauncher.helper.Icons
import app.featherlauncher.helper.dpToPx
import app.featherlauncher.helper.getUserHandleFromString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Draws the saved Home apps. This only reads the saved slots: an app that is missing right now is
 * dimmed, and its slot is cleared elsewhere, only when the app is really uninstalled.
 */
class HomeFavorites(
    private val context: Context,
    private val views: List<TextView>,
    private val prefs: Prefs,
    private val viewModel: MainViewModel,
    private val scope: CoroutineScope,
) {
    private val iconJobs = HashMap<Int, Job>(views.size)

    fun populate() {
        val count = prefs.homeAppsNum
        views.forEachIndexed { index, view ->
            view.visibility = if (index < count) View.VISIBLE else View.GONE
            if (index < count) bind(view, index + 1)
        }
    }

    fun setAlignment(horizontalGravity: Int) {
        views.forEach { it.gravity = horizontalGravity or Gravity.CENTER_VERTICAL }
        populate()
    }

    private fun bind(view: TextView, slot: Int) {
        iconJobs.remove(slot)?.cancel()
        val pkg = prefs.getAppPackage(slot)
        val userString = prefs.getAppUser(slot)
        val name = if (pkg.isEmpty()) "" else prefs.getAppName(slot)
        val present = pkg.isEmpty() || viewModel.isFavoritePresent(
            pkg, userString, prefs.getIsShortcut(slot), prefs.getShortcutId(slot),
        )

        view.text = name
        // Empty slots are as tall as slots with an icon, so the rows stay evenly spaced.
        view.minHeight = if (prefs.showHomeAppIcons) ROW_DP.dpToPx() else 0
        view.alpha = if (present) 1f else MISSING_ALPHA
        if (pkg.isEmpty() || !prefs.showHomeAppIcons) {
            view.setCompoundDrawablesRelative(null, null, null, null)
            return
        }

        val className = prefs.getAppActivityClassName(slot).ifBlank { null }
        val user = getUserHandleFromString(context, userString)
        val pack = prefs.iconPack
        val cached = Icons.getCached(Icons.cacheKey(pack, pkg, className, user))
        if (cached != null) {
            setIcon(view, Icons.sizedDrawable(context.resources, cached, ICON_DP.dpToPx()))
            return
        }
        iconJobs[slot] = scope.launch {
            val bitmap = Icons.load(context, pkg, className, user, name, pack)
            setIcon(view, Icons.sizedDrawable(context.resources, bitmap, ICON_DP.dpToPx()))
        }
    }

    /** Icons sit on the outer edge, so they line up in a column for left and right alignment. */
    private fun setIcon(view: TextView, icon: Drawable) {
        view.compoundDrawablePadding = ICON_GAP_DP.dpToPx()
        if (prefs.homeAlignment == Gravity.END) {
            view.setCompoundDrawablesRelative(null, null, icon, null)
        } else {
            view.setCompoundDrawablesRelative(icon, null, null, null)
        }
    }

    private companion object {
        const val ICON_DP = 40
        const val ICON_GAP_DP = 20
        const val ROW_DP = 60
        const val MISSING_ALPHA = 0.4f
    }
}
