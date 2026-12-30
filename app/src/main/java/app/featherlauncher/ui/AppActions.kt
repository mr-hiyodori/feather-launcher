package app.featherlauncher.ui

import android.content.Context
import android.os.Build
import android.os.Process
import app.featherlauncher.MainViewModel
import app.featherlauncher.R
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.Prefs
import app.featherlauncher.helper.deletePinnedShortcut
import app.featherlauncher.helper.isSystemApp
import app.featherlauncher.helper.openAppInfo
import app.featherlauncher.helper.showToast
import app.featherlauncher.helper.uninstall

/** Long-press menu actions shared by the drawer on Home and the app picker. */
class AppActions(
    private val context: Context,
    private val prefs: Prefs,
    private val viewModel: MainViewModel,
) {
    fun showInfo(app: AppModel) =
        openAppInfo(context, app.user ?: Process.myUserHandle(), app.appPackage)

    fun delete(app: AppModel) {
        when (app) {
            is AppModel.PinnedShortcut -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
                if (context.deletePinnedShortcut(app.appPackage, app.shortcutId, app.user)) {
                    prefs.clearShortcutSlots(app.appPackage, app.shortcutId, app.user.toString())
                    viewModel.reloadApps()
                }
            }

            is AppModel.App -> when {
                app.user != Process.myUserHandle() -> showInfo(app)
                context.isSystemApp(app.appPackage, app.user) -> {
                    context.showToast(R.string.system_app_cannot_delete)
                    showInfo(app)
                }
                else -> context.uninstall(app.appPackage)
            }

            else -> Unit
        }
    }

    /** Returns true when no hidden apps are left. */
    fun setHidden(app: AppModel, hidden: Boolean): Boolean {
        if (app is AppModel.PinnedShortcut) {
            context.showToast(R.string.cannot_hide_shortcut)
            return false
        }
        val key = "${app.appPackage}|${app.user ?: Process.myUserHandle()}"
        val updated = prefs.hiddenApps.toMutableSet()
        if (hidden) updated.add(key) else updated.remove(key)
        prefs.hiddenApps = updated
        viewModel.reloadApps()
        return updated.isEmpty()
    }

    fun isFavorite(app: AppModel): Boolean = favoriteSlot(app) != null

    fun toggleFavorite(app: AppModel) {
        val current = favoriteSlot(app)
        if (current != null) {
            prefs.clearHomeSlot(current)
            viewModel.notifyRefreshHome()
            return
        }
        val slot = prefs.takeFreeHomeSlot()
        if (slot == null) {
            context.showToast(R.string.favorites_full)
            return
        }
        viewModel.selectedApp(app, slot)
        context.showToast(context.getString(R.string.favorite_added, app.appLabel))
    }

    private fun favoriteSlot(app: AppModel): Int? = prefs.findHomeSlot(
        packageName = app.appPackage,
        className = (app as? AppModel.App)?.activityClassName,
        user = app.user.toString(),
        shortcutId = (app as? AppModel.PinnedShortcut)?.shortcutId.orEmpty(),
    )

    fun rename(app: AppModel, label: String) {
        val shortcut = app as? AppModel.PinnedShortcut
        if (shortcut == null && app !is AppModel.App) return
        prefs.setAppRenameLabel(shortcut?.identity ?: app.appPackage, label)
        prefs.renameSavedApp(app.appPackage, shortcut?.shortcutId, oldLabel = app.appLabel, newLabel = label)
        viewModel.reloadApps()
    }
}
