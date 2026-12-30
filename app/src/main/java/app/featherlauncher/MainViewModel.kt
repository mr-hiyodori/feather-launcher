package app.featherlauncher

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.AppUsage
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import app.featherlauncher.data.shortcutIdentity
import app.featherlauncher.helper.AppShortcut
import app.featherlauncher.helper.Icons
import app.featherlauncher.helper.SingleLiveEvent
import app.featherlauncher.helper.call
import app.featherlauncher.helper.getPrivateSpaceApps
import app.featherlauncher.helper.getPrivateSpaceUserHandle
import app.featherlauncher.helper.isDefaultLauncher
import app.featherlauncher.helper.isPackageInstalled
import app.featherlauncher.helper.isPrivateSpaceLocked
import app.featherlauncher.helper.isPrivateSpaceProfile
import app.featherlauncher.helper.loadAllApps
import app.featherlauncher.helper.logFailure
import app.featherlauncher.helper.WallpaperTextWatcher
import app.featherlauncher.helper.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Event-driven cached app repository.
 * Loads installed apps once on startup and reloads ONLY when LauncherApps.Callback,
 * user edits (rename/hide), or Private Space state changes invalidate the cache.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext: Context = application.applicationContext
    private val prefs = Prefs(appContext)
    val usage = AppUsage(appContext)

    val appList = MutableLiveData<List<AppModel>>(emptyList())
    val hiddenApps = MutableLiveData<List<AppModel>>(emptyList())
    val isFeatherDefault = MutableLiveData<Boolean>()
    val refreshHome = SingleLiveEvent<Boolean>()
    val toggleDateTime = SingleLiveEvent<Unit>()
    val updateSwipeApps = SingleLiveEvent<Unit>()
    val homeAppAlignment = MutableLiveData<Int>()
    val resetLauncherLiveData = SingleLiveEvent<Unit>()

    val privateSpaceApps = MutableLiveData<List<AppModel>>(emptyList())
    val privateSpaceLocked = MutableLiveData<Boolean>(true)
    val privateSpaceAvailable = MutableLiveData<Boolean>(false)

    /** Whether Home text should be dark on the current wallpaper; null means follow the theme. */
    val wallpaperDarkText = MutableLiveData<Boolean?>(prefs.wallpaperDarkText)
    private val wallpaperWatcher = WallpaperTextWatcher(appContext, ::setWallpaperDarkText)

    init {
        wallpaperWatcher.start()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { wallpaperWatcher.read() }?.let(::setWallpaperDarkText)
        }
    }

    private fun setWallpaperDarkText(darkText: Boolean) {
        if (wallpaperDarkText.value == darkText) return
        prefs.wallpaperDarkText = darkText
        wallpaperDarkText.value = darkText
    }

    override fun onCleared() {
        wallpaperWatcher.stop()
        super.onCleared()
    }

    var isPrivateSpaceToggling = false

    @Volatile
    private var loaded = false
    private var reloadJob: Job? = null
    private var privateSpaceJob: Job? = null

    /** O(1) lookup set of "pkg|userString" populated during background load to avoid UI-thread IPC. */
    @Volatile
    private var installedAppKeys: Set<String> = emptySet()

    @Volatile
    private var pinnedShortcutKeys: Set<String> = emptySet()

    /** Uninstalled "pkg|userString" keys whose Home slots are cleared once a reload confirms they are gone. */
    private val removedApps = HashSet<String>()

    fun ensureLoaded() {
        if (!loaded) reloadApps(debounceMs = 0L)
    }

    fun reloadApps(debounceMs: Long = 0L) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            // A failed read says nothing about which apps exist, so keep showing the previous list.
            val result = loadAllApps(appContext, prefs) ?: return@launch

            val appsKeys = HashSet<String>(result.regular.size + result.hidden.size)
            val shortcutKeys = HashSet<String>()
            for (item in result.regular + result.hidden) {
                when (item) {
                    is AppModel.App -> appsKeys.add("${item.appPackage}|${item.user}")
                    is AppModel.PinnedShortcut -> shortcutKeys.add(item.identity)
                    else -> Unit
                }
            }
            installedAppKeys = appsKeys
            pinnedShortcutKeys = shortcutKeys
            loaded = true

            for (key in removedApps) {
                if (key !in appsKeys) prefs.clearPackageSlots(key.substringBefore('|'), key.substringAfter('|'))
            }
            removedApps.clear()

            hiddenApps.value = result.hidden
            appList.value = result.regular

            // Gently rasterize icons into the bounded memory cache off the main thread.
            Icons.prewarm(appContext, viewModelScope, result.regular)
        }
        reloadPrivateSpace()
    }

    fun onPackageChanged(packageName: String) {
        Icons.evictPackage(packageName)
        reloadApps(debounceMs = 150L)
    }

    fun onPackageRemoved(packageName: String, user: UserHandle) {
        removedApps.add("$packageName|$user")
        onPackageChanged(packageName)
    }

    /**
     * Apps publish shortcuts often (chat apps do it per conversation), but only pinned ones are listed
     * here, so reload only when the set of pinned shortcuts really changed.
     */
    fun onShortcutsChanged(packageName: String, pinnedIds: List<String>, user: UserHandle) {
        val current = pinnedIds.mapTo(HashSet()) { shortcutIdentity(packageName, it, user.toString()) }
        val known = pinnedShortcutKeys.filterTo(HashSet()) {
            it.startsWith("$packageName|") && it.endsWith("|$user")
        }
        if (current != known) reloadApps(debounceMs = 150L)
    }

    fun reloadPrivateSpace() {
        privateSpaceJob?.cancel()
        privateSpaceJob = viewModelScope.launch {
            val handle = getPrivateSpaceUserHandle(appContext)
            val locked = handle == null || isPrivateSpaceLocked(appContext, handle)
            val apps = if (locked) emptyList() else getPrivateSpaceApps(appContext, prefs)
            privateSpaceAvailable.setIfChanged(handle != null)
            privateSpaceLocked.setIfChanged(locked)
            privateSpaceApps.setIfChanged(apps)
        }
    }

    private fun <T> MutableLiveData<T>.setIfChanged(newValue: T) {
        if (value != newValue) value = newValue
    }

    /** Zero-IPC check once cached; falls back to PackageManager only before initial load completes. */
    fun isFavoritePresent(packageName: String, userString: String, isShortcut: Boolean, shortcutId: String): Boolean {
        if (packageName.isEmpty()) return false
        if (!loaded) return true
        val normalizedUser = userString.ifEmpty { android.os.Process.myUserHandle().toString() }
        return if (isShortcut) {
            pinnedShortcutKeys.contains("$packageName|$shortcutId|$normalizedUser")
        } else {
            installedAppKeys.contains("$packageName|$normalizedUser") ||
                privateSpaceApps.value.orEmpty().any {
                    it.appPackage == packageName && it.user.toString() == normalizedUser
                }
        }
    }

    fun refreshDefaultLauncherStatus() {
        isFeatherDefault.value = appContext.isDefaultLauncher()
    }

    fun notifyRefreshHome(appCountUpdated: Boolean = false) {
        refreshHome.value = appCountUpdated
    }

    fun notifyToggleDateTime() {
        toggleDateTime.call()
    }

    fun updateHomeAlignment(gravity: Int) {
        prefs.homeAlignment = gravity
        homeAppAlignment.value = gravity
    }

    fun selectedApp(appModel: AppModel, flag: Int) {
        if (appModel is AppModel.PrivateSpaceHeader || appModel is AppModel.SectionHeader) return
        when (flag) {
            Constants.FLAG_LAUNCH_APP, Constants.FLAG_HIDDEN_APPS -> {
                when (appModel) {
                    is AppModel.PinnedShortcut -> launchShortcut(appModel)
                    is AppModel.App -> launchApp(appModel.appPackage, appModel.activityClassName, appModel.user)
                    else -> Unit
                }
            }

            in Constants.FLAG_SET_HOME_APP_1..Constants.FLAG_SET_HOME_APP_8 ->
                saveHomeApp(appModel, flag)

            Constants.FLAG_SET_SWIPE_LEFT_APP -> saveSwipeApp(appModel, isLeft = true)
            Constants.FLAG_SET_SWIPE_RIGHT_APP -> saveSwipeApp(appModel, isLeft = false)
            Constants.FLAG_SET_CLOCK_APP -> saveClockApp(appModel)
            Constants.FLAG_SET_CALENDAR_APP -> saveCalendarApp(appModel)
        }
    }

    private fun saveHomeApp(appModel: AppModel, slot: Int) {
        when (appModel) {
            is AppModel.App -> prefs.saveHomeSlot(
                slot = slot,
                label = appModel.appLabel,
                pkg = appModel.appPackage,
                className = appModel.activityClassName,
                user = appModel.user.toString(),
                isShortcut = false,
                shortcutId = "",
            )

            is AppModel.PinnedShortcut -> prefs.saveHomeSlot(
                slot = slot,
                label = appModel.appLabel,
                pkg = appModel.appPackage,
                className = null,
                user = appModel.user.toString(),
                isShortcut = true,
                shortcutId = appModel.shortcutId,
            )

            else -> return
        }
        refreshHome.value = false
    }

    private fun saveSwipeApp(appModel: AppModel, isLeft: Boolean) {
        when (appModel) {
            is AppModel.App -> {
                if (isLeft) {
                    prefs.appNameSwipeLeft = appModel.appLabel
                    prefs.appPackageSwipeLeft = appModel.appPackage
                    prefs.appUserSwipeLeft = appModel.user.toString()
                    prefs.appActivityClassNameSwipeLeft = appModel.activityClassName
                    prefs.isShortcutSwipeLeft = false
                    prefs.shortcutIdSwipeLeft = ""
                } else {
                    prefs.appNameSwipeRight = appModel.appLabel
                    prefs.appPackageSwipeRight = appModel.appPackage
                    prefs.appUserSwipeRight = appModel.user.toString()
                    prefs.appActivityClassNameRight = appModel.activityClassName
                    prefs.isShortcutSwipeRight = false
                    prefs.shortcutIdSwipeRight = ""
                }
            }

            is AppModel.PinnedShortcut -> {
                if (isLeft) {
                    prefs.appNameSwipeLeft = appModel.appLabel
                    prefs.appPackageSwipeLeft = appModel.appPackage
                    prefs.appUserSwipeLeft = appModel.user.toString()
                    prefs.appActivityClassNameSwipeLeft = null
                    prefs.isShortcutSwipeLeft = true
                    prefs.shortcutIdSwipeLeft = appModel.shortcutId
                } else {
                    prefs.appNameSwipeRight = appModel.appLabel
                    prefs.appPackageSwipeRight = appModel.appPackage
                    prefs.appUserSwipeRight = appModel.user.toString()
                    prefs.appActivityClassNameRight = null
                    prefs.isShortcutSwipeRight = true
                    prefs.shortcutIdSwipeRight = appModel.shortcutId
                }
            }

            else -> return
        }
        updateSwipeApps.call()
    }

    private fun saveClockApp(appModel: AppModel) {
        if (appModel is AppModel.App) {
            prefs.clockAppPackage = appModel.appPackage
            prefs.clockAppUser = appModel.user.toString()
            prefs.clockAppClassName = appModel.activityClassName
        }
    }

    private fun saveCalendarApp(appModel: AppModel) {
        if (appModel is AppModel.App) {
            prefs.calendarAppPackage = appModel.appPackage
            prefs.calendarAppUser = appModel.user.toString()
            prefs.calendarAppClassName = appModel.activityClassName
        }
    }

    private fun launchShortcut(appModel: AppModel.PinnedShortcut) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            appContext.showToast(R.string.unable_to_open_shortcut)
            return
        }
        val launcher = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val query = LauncherApps.ShortcutQuery().apply {
            setPackage(appModel.appPackage)
            setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        }
        try {
            val shortcut = launcher.getShortcuts(query, appModel.user)
                ?.find { it.id == appModel.shortcutId }
            if (shortcut == null) {
                appContext.showToast(R.string.shortcut_not_found)
                return
            }
            launcher.startShortcut(shortcut, null, null)
            usage.record(appModel)
        } catch (e: Exception) {
            logFailure("launchShortcut", e)
            appContext.showToast(R.string.unable_to_open_shortcut)
        }
    }

    /** Counts as a use of the app it belongs to. */
    fun launchAppShortcut(shortcut: AppShortcut, appModel: AppModel.App) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        try {
            appContext.getSystemService(LauncherApps::class.java).startShortcut(shortcut.info, null, null)
            recordUse(appModel)
        } catch (e: Exception) {
            logFailure("launchAppShortcut", e)
            appContext.showToast(R.string.unable_to_open_shortcut)
        }
    }

    /** Private Space use leaves no trace, and its apps are listed separately anyway. */
    private fun recordUse(appModel: AppModel.App) {
        if (!isPrivateSpaceProfile(appContext, appModel.user)) usage.record(appModel)
    }

    private fun launchApp(packageName: String, activityClassName: String?, userHandle: UserHandle) {
        try {
            val launcher = appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
            val activities = launcher.getActivityList(packageName, userHandle).map { it.componentName }
            val component = activities.firstOrNull { it.className == activityClassName }
                ?: activities.lastOrNull()?.also { prefs.updateAppActivityClassName(packageName, it.className) }
            if (component == null) {
                appContext.showToast(R.string.app_not_found)
                return
            }
            launcher.startMainActivity(component, userHandle, null, null)
            recordUse(AppModel.App("", null, packageName, component.className, user = userHandle))
        } catch (e: Exception) {
            logFailure("launchApp", e)
            appContext.showToast(R.string.unable_to_open_app)
        }
    }

    fun openPrivateSpaceSettings() {
        try {
            appContext.startActivity(
                Intent("android.settings.PRIVATE_SPACE_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            logFailure("openPrivateSpaceSettings", e)
            try {
                appContext.startActivity(
                    Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                logFailure("openPrivateSpaceSettings", e)
                appContext.showToast(R.string.unable_to_open_app)
            }
        }
    }

    fun togglePrivateSpaceLock() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val handle = getPrivateSpaceUserHandle(appContext) ?: return
        try {
            isPrivateSpaceToggling = true
            val userManager = appContext.getSystemService(Context.USER_SERVICE) as UserManager
            userManager.requestQuietModeEnabled(!userManager.isQuietModeEnabled(handle), handle)
        } catch (e: Exception) {
            logFailure("togglePrivateSpaceLock", e)
            isPrivateSpaceToggling = false
        }
    }

    fun setDefaultClockApp() {
        viewModelScope.launch {
            try {
                Constants.CLOCK_APP_PACKAGES.firstOrNull { appContext.isPackageInstalled(it) }?.let { pkg ->
                    appContext.packageManager.getLaunchIntentForPackage(pkg)?.component?.className?.let { cls ->
                        prefs.clockAppPackage = pkg
                        prefs.clockAppClassName = cls
                        prefs.clockAppUser = android.os.Process.myUserHandle().toString()
                    }
                }
            } catch (e: Exception) {
                logFailure("setDefaultClockApp", e)
            }
        }
    }
}
