package app.featherlauncher.helper

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import app.featherlauncher.BuildConfig
import app.featherlauncher.R
import app.featherlauncher.data.AppModel
import app.featherlauncher.data.Constants
import app.featherlauncher.data.Prefs
import app.featherlauncher.data.shortcutIdentity
import java.text.Collator
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun Context.showToast(message: String?, duration: Int = Toast.LENGTH_SHORT) {
    if (message.isNullOrBlank()) return
    Toast.makeText(this, message, duration).show()
}

fun Context.showToast(stringResource: Int, duration: Int = Toast.LENGTH_SHORT) {
    Toast.makeText(this, getString(stringResource), duration).show()
}

data class LoadedApps(
    val regular: List<AppModel>,
    val hidden: List<AppModel>,
)

/**
 * Single pass over LauncherApps + pinned shortcuts that splits regular and hidden apps
 * in one scan so we never enumerate packages twice.
 */
suspend fun loadAllApps(
    context: Context,
    prefs: Prefs,
): LoadedApps? = withContext(Dispatchers.IO) {
    val regular = ArrayList<AppModel>(96)
    val hidden = ArrayList<AppModel>(8)

    try {
        val hiddenSet = prefs.hiddenApps
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val collator = Collator.getInstance()
        val now = System.currentTimeMillis()

        for (profile in userManager.userProfiles) {
            if (isPrivateSpaceProfile(context, profile)) continue
            val profileStr = profile.toString()
            for (app in launcherApps.getActivityList(null, profile)) {
                val pkg = app.applicationInfo.packageName
                if (pkg == BuildConfig.APPLICATION_ID) continue
                val labelShown = prefs.getAppRenameLabel(pkg).ifBlank { app.label.toString() }
                val appModel = AppModel.App(
                    appLabel = labelShown,
                    key = collator.getCollationKey(labelShown),
                    appPackage = pkg,
                    activityClassName = app.componentName.className,
                    isNew = (now - app.firstInstallTime) < Constants.ONE_HOUR_IN_MILLIS,
                    user = profile,
                )
                if (hiddenSet.contains("$pkg|$profileStr")) {
                    hidden.add(appModel)
                } else {
                    regular.add(appModel)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            regular.addAll(getPinnedShortcuts(context, prefs, collator))
        }

        val comparator = compareBy<AppModel, Any>(collator) { it.appLabel }
        regular.sortWith(comparator)
        hidden.sortWith(comparator)
    } catch (e: Exception) {
        logFailure("loadAllApps", e)
        return@withContext null
    }
    LoadedApps(regular = regular, hidden = hidden)
}

@RequiresApi(Build.VERSION_CODES.O)
private fun getPinnedShortcuts(
    context: Context,
    prefs: Prefs,
    collator: Collator,
): List<AppModel.PinnedShortcut> {
    val pinned = ArrayList<AppModel.PinnedShortcut>()
    val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        ?: return pinned
    if (!launcherApps.hasShortcutHostPermission()) return pinned

    val query = LauncherApps.ShortcutQuery().apply {
        setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
    }
    val seen = HashSet<String>()
    for (profile in launcherApps.profiles) {
        if (isPrivateSpaceProfile(context, profile)) continue
        try {
            launcherApps.getShortcuts(query, profile)?.forEach { shortcut ->
                val identity = shortcutIdentity(shortcut.`package`, shortcut.id, profile.toString())
                if (shortcut.isPinned && seen.add(identity)) {
                    val label = prefs.getAppRenameLabel(identity)
                        .ifBlank { prefs.getAppRenameLabel(shortcut.id) }
                        .takeIf { it.isNotBlank() }
                        ?: shortcut.shortLabel?.toString()
                        ?: shortcut.longLabel?.toString().orEmpty()
                    pinned.add(
                        AppModel.PinnedShortcut(
                            appLabel = label,
                            key = collator.getCollationKey(label),
                            appPackage = shortcut.`package`,
                            shortcutId = shortcut.id,
                            isNew = false,
                            user = profile,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            logFailure("getPinnedShortcuts", e)
        }
    }
    return pinned
}

fun isPrivateSpaceProfile(context: Context, userHandle: UserHandle): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
    return try {
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        launcherApps.getLauncherUserInfo(userHandle)?.userType == "android.os.usertype.profile.PRIVATE"
    } catch (e: Exception) {
        logFailure("isPrivateSpaceProfile", e)
        false
    }
}

fun isPrivateSpaceLocked(context: Context, userHandle: UserHandle): Boolean {
    return try {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        userManager.isQuietModeEnabled(userHandle)
    } catch (e: Exception) {
        logFailure("isPrivateSpaceLocked", e)
        true
    }
}

fun getPrivateSpaceUserHandle(context: Context): UserHandle? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
    val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
    for (profile in userManager.userProfiles) {
        if (isPrivateSpaceProfile(context, profile)) return profile
    }
    return null
}

suspend fun getPrivateSpaceApps(
    context: Context,
    prefs: Prefs,
): List<AppModel> = withContext(Dispatchers.IO) {
    val appList = ArrayList<AppModel>()
    try {
        val handle = getPrivateSpaceUserHandle(context) ?: return@withContext appList
        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val collator = Collator.getInstance()

        for (app in launcherApps.getActivityList(null, handle)) {
            val pkg = app.applicationInfo.packageName
            if (pkg == BuildConfig.APPLICATION_ID) continue
            val labelShown = prefs.getAppRenameLabel(pkg).ifBlank { app.label.toString() }
            appList.add(
                AppModel.App(
                    appLabel = labelShown,
                    key = collator.getCollationKey(labelShown),
                    appPackage = pkg,
                    activityClassName = app.componentName.className,
                    isNew = false,
                    user = handle,
                )
            )
        }
        appList.sortWith(compareBy(collator) { it.appLabel })
    } catch (e: Exception) {
        logFailure("getPrivateSpaceApps", e)
    }
    appList
}

fun getUserHandleFromString(context: Context, userHandleString: String): UserHandle {
    if (userHandleString.isNotEmpty()) {
        val userManager = context.getSystemService(Context.USER_SERVICE) as UserManager
        for (userHandle in userManager.userProfiles) {
            if (userHandle.toString() == userHandleString) return userHandle
        }
    }
    return android.os.Process.myUserHandle()
}

fun getDefaultLauncherPackage(context: Context): String {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val result = context.packageManager.resolveActivity(intent, 0)
    return result?.activityInfo?.packageName ?: "android"
}

fun openAppInfo(context: Context, userHandle: UserHandle, packageName: String) {
    try {
        val launcher = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val component = launcher.getActivityList(packageName, userHandle).first().componentName
        launcher.startAppDetailsActivity(component, userHandle, null, null)
    } catch (e: Exception) {
        logFailure("openAppInfo", e)
        context.showToast(R.string.unable_to_open_app_info)
    }
}

@SuppressLint("WrongConstant", "PrivateApi")
fun expandNotificationDrawer(context: Context) {
    try {
        val statusBarService = context.getSystemService("statusbar")
        val statusBarManager = Class.forName("android.app.StatusBarManager")
        statusBarManager.getMethod("expandNotificationsPanel").invoke(statusBarService)
    } catch (e: Exception) {
        logFailure("expandNotificationDrawer", e)
    }
}

/** Starts [intent], telling the user when nothing on the phone can handle it. */
fun Context.startOrToast(intent: Intent) {
    try {
        startActivity(intent)
    } catch (e: Exception) {
        logFailure("startActivity ${intent.action}", e)
        showToast(R.string.unable_to_open_app)
    }
}

fun openDialerApp(context: Context) = context.startOrToast(Intent(Intent.ACTION_DIAL))

fun openCameraApp(context: Context) =
    context.startOrToast(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

fun openAlarmApp(context: Context) = context.startOrToast(Intent(AlarmClock.ACTION_SHOW_ALARMS))

// Lint also matches our own disabled FakeHomeActivity here; the calendar category rules it out.
@SuppressLint("UnsafeImplicitIntentLaunch")
fun openCalendar(context: Context) {
    try {
        val calendarUri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()
        context.startActivity(Intent(Intent.ACTION_VIEW, calendarUri))
    } catch (e: Exception) {
        logFailure("openCalendar", e)
        context.startOrToast(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR))
    }
}

fun isTablet(context: Context): Boolean {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val metrics = DisplayMetrics()
    @Suppress("DEPRECATION")
    wm.defaultDisplay.getMetrics(metrics)
    val w = metrics.widthPixels / metrics.xdpi
    val h = metrics.heightPixels / metrics.ydpi
    return sqrt(w.toDouble().pow(2.0) + h.toDouble().pow(2.0)) >= 7.0
}

fun Context.isSystemApp(packageName: String, user: UserHandle? = null): Boolean {
    if (packageName.isBlank()) return true
    return try {
        val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        val targetUser = user ?: android.os.Process.myUserHandle()
        val activityList = launcherApps.getActivityList(packageName, targetUser)
        val info = if (activityList.isNotEmpty()) {
            activityList.first().applicationInfo
        } else {
            packageManager.getApplicationInfo(packageName, 0)
        }
        (info.flags and ApplicationInfo.FLAG_SYSTEM != 0) ||
            (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0)
    } catch (e: Exception) {
        logFailure("isSystemApp", e)
        false
    }
}

fun Context.uninstall(packageName: String) {
    val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))
    startOrToast(intent)
}

@ColorInt
fun Context.getColorFromAttr(
    @AttrRes attrColor: Int,
    typedValue: TypedValue = TypedValue(),
    resolveRefs: Boolean = true,
): Int {
    theme.resolveAttribute(attrColor, typedValue, resolveRefs)
    return typedValue.data
}

@RequiresApi(Build.VERSION_CODES.N_MR1)
fun Context.deletePinnedShortcut(packageName: String, shortcutIdToDelete: String, user: UserHandle): Boolean {
    val launcherApps = getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    val query = LauncherApps.ShortcutQuery().apply {
        setPackage(packageName)
        setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
    }
    return try {
        val pinned = launcherApps.getShortcuts(query, user).orEmpty()
        val remaining = pinned.filter { it.id != shortcutIdToDelete }.map { it.id }
        launcherApps.pinShortcuts(packageName, remaining, user)
        true
    } catch (e: Exception) {
        logFailure("deletePinnedShortcut", e)
        showToast(R.string.unable_to_delete_shortcut)
        false
    }
}
