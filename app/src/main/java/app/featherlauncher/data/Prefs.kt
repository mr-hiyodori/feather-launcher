package app.featherlauncher.data

import android.content.Context
import android.content.SharedPreferences
import android.view.Gravity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit

class Prefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILENAME, Context.MODE_PRIVATE)

    var firstOpen: Boolean
        get() = prefs.getBoolean(FIRST_OPEN, true)
        set(value) = prefs.edit { putBoolean(FIRST_OPEN, value) }

    var firstSettingsOpen: Boolean
        get() = prefs.getBoolean(FIRST_SETTINGS_OPEN, true)
        set(value) = prefs.edit { putBoolean(FIRST_SETTINGS_OPEN, value) }

    var autoShowKeyboard: Boolean
        get() = prefs.getBoolean(AUTO_SHOW_KEYBOARD, false)
        set(value) = prefs.edit { putBoolean(AUTO_SHOW_KEYBOARD, value) }

    var homeAppsNum: Int
        get() = prefs.getInt(HOME_APPS_NUM, 5)
        set(value) = prefs.edit { putInt(HOME_APPS_NUM, value.coerceIn(0, 8)) }

    var homeAlignment: Int
        get() = prefs.getInt(HOME_ALIGNMENT, Gravity.START)
        set(value) = prefs.edit { putInt(HOME_ALIGNMENT, value) }

    var homeVerticalAlignment: Int
        get() = prefs.getInt(HOME_VERTICAL_ALIGNMENT, Gravity.CENTER_VERTICAL)
        set(value) = prefs.edit { putInt(HOME_VERTICAL_ALIGNMENT, value) }

    var appLabelAlignment: Int
        get() = prefs.getInt(APP_LABEL_ALIGNMENT, Gravity.START)
        set(value) = prefs.edit { putInt(APP_LABEL_ALIGNMENT, value) }

    var showStatusBar: Boolean
        get() = prefs.getBoolean(STATUS_BAR, true)
        set(value) = prefs.edit { putBoolean(STATUS_BAR, value) }

    var dateTimeVisibility: Int
        get() = prefs.getInt(DATE_TIME_VISIBILITY, Constants.DateTime.ON)
        set(value) = prefs.edit { putInt(DATE_TIME_VISIBILITY, value) }

    /** Until chosen, the battery shows only when the status bar, which also has it, is hidden. */
    var showBattery: Boolean
        get() = prefs.getBoolean(SHOW_BATTERY, !showStatusBar)
        set(value) = prefs.edit { putBoolean(SHOW_BATTERY, value) }

    var alphabetBarMode: Int
        get() = prefs.getInt(ALPHABET_BAR_MODE, Constants.AlphabetBar.BOTH)
        set(value) = prefs.edit { putInt(ALPHABET_BAR_MODE, value) }

    var showSectionHeaders: Boolean
        get() = prefs.getBoolean(SHOW_SECTION_HEADERS, true)
        set(value) = prefs.edit { putBoolean(SHOW_SECTION_HEADERS, value) }

    var hapticFeedback: Boolean
        get() = prefs.getBoolean(HAPTIC_FEEDBACK, true)
        set(value) = prefs.edit { putBoolean(HAPTIC_FEEDBACK, value) }

    var swipeLeftEnabled: Boolean
        get() = prefs.getBoolean(SWIPE_LEFT_ENABLED, true)
        set(value) = prefs.edit { putBoolean(SWIPE_LEFT_ENABLED, value) }

    var swipeRightEnabled: Boolean
        get() = prefs.getBoolean(SWIPE_RIGHT_ENABLED, true)
        set(value) = prefs.edit { putBoolean(SWIPE_RIGHT_ENABLED, value) }

    var appTheme: Int
        get() = prefs.getInt(APP_THEME, AppCompatDelegate.MODE_NIGHT_YES)
        set(value) = prefs.edit { putInt(APP_THEME, value) }

    var textSizeScale: Float
        get() = prefs.getFloat(TEXT_SIZE_SCALE, 1.0f)
        set(value) = prefs.edit { putFloat(TEXT_SIZE_SCALE, value) }

    var boldFont: Boolean
        get() = prefs.getBoolean(BOLD_FONT, false)
        set(value) = prefs.edit { putBoolean(BOLD_FONT, value) }

    var fontFamily: String
        get() = prefs.getString(FONT_FAMILY, Constants.Font.SANS) ?: Constants.Font.SANS
        set(value) = prefs.edit { putString(FONT_FAMILY, value) }

    var iconPack: String
        get() = prefs.getString(ICON_PACK, "") ?: ""
        set(value) = prefs.edit { putString(ICON_PACK, value) }

    var showHomeAppIcons: Boolean
        get() = prefs.getBoolean(SHOW_APP_ICONS_HOME, true)
        set(value) = prefs.edit { putBoolean(SHOW_APP_ICONS_HOME, value) }

    var showDrawerAppIcons: Boolean
        get() = prefs.getBoolean(SHOW_APP_ICONS_DRAWER, true)
        set(value) = prefs.edit { putBoolean(SHOW_APP_ICONS_DRAWER, value) }

    var hideSetDefaultLauncher: Boolean
        get() = prefs.getBoolean(HIDE_SET_DEFAULT_LAUNCHER, false)
        set(value) = prefs.edit { putBoolean(HIDE_SET_DEFAULT_LAUNCHER, value) }

    /** Last known answer to "is dark text readable on this wallpaper?"; null until it is known. */
    var wallpaperDarkText: Boolean?
        get() = if (prefs.contains(WALLPAPER_DARK_TEXT)) prefs.getBoolean(WALLPAPER_DARK_TEXT, false) else null
        set(value) = prefs.edit { if (value == null) remove(WALLPAPER_DARK_TEXT) else putBoolean(WALLPAPER_DARK_TEXT, value) }

    var hiddenApps: Set<String>
        get() = prefs.getStringSet(HIDDEN_APPS, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit { putStringSet(HIDDEN_APPS, HashSet(value)) }

    // Home app slots 1..8
    fun getAppName(slot: Int): String = prefs.getString("APP_NAME_$slot", "") ?: ""
    fun setAppName(slot: Int, value: String) = prefs.edit { putString("APP_NAME_$slot", value) }

    fun getAppPackage(slot: Int): String = prefs.getString("APP_PACKAGE_$slot", "") ?: ""
    fun setAppPackage(slot: Int, value: String) = prefs.edit { putString("APP_PACKAGE_$slot", value) }

    fun getAppActivityClassName(slot: Int): String =
        prefs.getString("APP_ACTIVITY_CLASS_NAME_$slot", "") ?: ""

    fun setAppActivityClassName(slot: Int, value: String?) =
        prefs.edit { putString("APP_ACTIVITY_CLASS_NAME_$slot", value ?: "") }

    fun getAppUser(slot: Int): String = prefs.getString("APP_USER_$slot", "") ?: ""
    fun setAppUser(slot: Int, value: String) = prefs.edit { putString("APP_USER_$slot", value) }

    fun getIsShortcut(slot: Int): Boolean = prefs.getBoolean("IS_SHORTCUT_$slot", false)
    fun setIsShortcut(slot: Int, value: Boolean) = prefs.edit { putBoolean("IS_SHORTCUT_$slot", value) }

    fun getShortcutId(slot: Int): String = prefs.getString("SHORTCUT_ID_$slot", "") ?: ""
    fun setShortcutId(slot: Int, value: String) = prefs.edit { putString("SHORTCUT_ID_$slot", value) }

    fun saveHomeSlot(
        slot: Int,
        label: String,
        pkg: String,
        className: String?,
        user: String,
        isShortcut: Boolean,
        shortcutId: String,
    ) {
        prefs.edit {
            putString("APP_NAME_$slot", label)
            putString("APP_PACKAGE_$slot", pkg)
            putString("APP_ACTIVITY_CLASS_NAME_$slot", className ?: "")
            putString("APP_USER_$slot", user)
            putBoolean("IS_SHORTCUT_$slot", isShortcut)
            putString("SHORTCUT_ID_$slot", shortcutId)
        }
    }

    /** The visible Home slot holding this app or shortcut, or null. */
    fun findHomeSlot(packageName: String, className: String?, user: String, shortcutId: String): Int? =
        (1..homeAppsNum).firstOrNull { slot ->
            val savedClass = getAppActivityClassName(slot)
            getAppPackage(slot) == packageName && getAppUser(slot) == user && getShortcutId(slot) == shortcutId &&
                (savedClass.isEmpty() || className.isNullOrEmpty() || savedClass == className)
        }

    /** The first empty Home slot, adding one below the others if needed; null when all eight are used. */
    fun takeFreeHomeSlot(): Int? {
        (1..homeAppsNum).firstOrNull { getAppPackage(it).isEmpty() }?.let { return it }
        val next = homeAppsNum + 1
        if (next !in HOME_SLOTS) return null
        homeAppsNum = next
        return next
    }

    /** Empties the Home slots of an uninstalled app, including shortcuts that belonged to it. */
    fun clearPackageSlots(packageName: String, user: String) {
        for (slot in HOME_SLOTS) {
            if (getAppPackage(slot) == packageName && getAppUser(slot) == user) clearHomeSlot(slot)
        }
    }

    fun clearShortcutSlots(packageName: String, shortcutId: String, user: String) {
        for (slot in HOME_SLOTS) {
            if (getIsShortcut(slot) && getAppPackage(slot) == packageName &&
                getShortcutId(slot) == shortcutId && getAppUser(slot) == user
            ) clearHomeSlot(slot)
        }
    }

    /**
     * Carries a rename over to Home and the swipe apps. Only names still equal to [oldLabel] change,
     * so a name the user gave one Home slot is kept.
     */
    fun renameSavedApp(packageName: String, shortcutId: String?, oldLabel: String, newLabel: String) {
        val id = shortcutId.orEmpty()
        for (slot in HOME_SLOTS) {
            if (getAppPackage(slot) == packageName && getShortcutId(slot) == id && getAppName(slot) == oldLabel) {
                setAppName(slot, newLabel)
            }
        }
        if (appPackageSwipeLeft == packageName && shortcutIdSwipeLeft == id && appNameSwipeLeft == oldLabel) {
            appNameSwipeLeft = newLabel
        }
        if (appPackageSwipeRight == packageName && shortcutIdSwipeRight == id && appNameSwipeRight == oldLabel) {
            appNameSwipeRight = newLabel
        }
    }

    fun clearHomeSlot(slot: Int) {
        prefs.edit {
            putString("APP_NAME_$slot", "")
            putString("APP_PACKAGE_$slot", "")
            putString("APP_ACTIVITY_CLASS_NAME_$slot", "")
            putString("APP_USER_$slot", "")
            putBoolean("IS_SHORTCUT_$slot", false)
            putString("SHORTCUT_ID_$slot", "")
        }
    }

    // Swipe / clock / calendar shortcuts
    var appNameSwipeLeft: String
        get() = prefs.getString(APP_NAME_SWIPE_LEFT, "Camera") ?: "Camera"
        set(value) = prefs.edit { putString(APP_NAME_SWIPE_LEFT, value) }

    var appNameSwipeRight: String
        get() = prefs.getString(APP_NAME_SWIPE_RIGHT, "Phone") ?: "Phone"
        set(value) = prefs.edit { putString(APP_NAME_SWIPE_RIGHT, value) }

    var appPackageSwipeLeft: String
        get() = prefs.getString(APP_PACKAGE_SWIPE_LEFT, "") ?: ""
        set(value) = prefs.edit { putString(APP_PACKAGE_SWIPE_LEFT, value) }

    var appActivityClassNameSwipeLeft: String?
        get() = prefs.getString(APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT, "")
        set(value) = prefs.edit { putString(APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT, value ?: "") }

    var appPackageSwipeRight: String
        get() = prefs.getString(APP_PACKAGE_SWIPE_RIGHT, "") ?: ""
        set(value) = prefs.edit { putString(APP_PACKAGE_SWIPE_RIGHT, value) }

    var appActivityClassNameRight: String?
        get() = prefs.getString(APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT, "")
        set(value) = prefs.edit { putString(APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT, value ?: "") }

    var appUserSwipeLeft: String
        get() = prefs.getString(APP_USER_SWIPE_LEFT, "") ?: ""
        set(value) = prefs.edit { putString(APP_USER_SWIPE_LEFT, value) }

    var appUserSwipeRight: String
        get() = prefs.getString(APP_USER_SWIPE_RIGHT, "") ?: ""
        set(value) = prefs.edit { putString(APP_USER_SWIPE_RIGHT, value) }

    var isShortcutSwipeLeft: Boolean
        get() = prefs.getBoolean(IS_SHORTCUT_SWIPE_LEFT, false)
        set(value) = prefs.edit { putBoolean(IS_SHORTCUT_SWIPE_LEFT, value) }

    var shortcutIdSwipeLeft: String
        get() = prefs.getString(SHORTCUT_ID_SWIPE_LEFT, "") ?: ""
        set(value) = prefs.edit { putString(SHORTCUT_ID_SWIPE_LEFT, value) }

    var isShortcutSwipeRight: Boolean
        get() = prefs.getBoolean(IS_SHORTCUT_SWIPE_RIGHT, false)
        set(value) = prefs.edit { putBoolean(IS_SHORTCUT_SWIPE_RIGHT, value) }

    var shortcutIdSwipeRight: String
        get() = prefs.getString(SHORTCUT_ID_SWIPE_RIGHT, "") ?: ""
        set(value) = prefs.edit { putString(SHORTCUT_ID_SWIPE_RIGHT, value) }

    var clockAppPackage: String
        get() = prefs.getString(CLOCK_APP_PACKAGE, "") ?: ""
        set(value) = prefs.edit { putString(CLOCK_APP_PACKAGE, value) }

    var clockAppUser: String
        get() = prefs.getString(CLOCK_APP_USER, "") ?: ""
        set(value) = prefs.edit { putString(CLOCK_APP_USER, value) }

    var clockAppClassName: String?
        get() = prefs.getString(CLOCK_APP_CLASS_NAME, "")
        set(value) = prefs.edit { putString(CLOCK_APP_CLASS_NAME, value ?: "") }

    var calendarAppPackage: String
        get() = prefs.getString(CALENDAR_APP_PACKAGE, "") ?: ""
        set(value) = prefs.edit { putString(CALENDAR_APP_PACKAGE, value) }

    var calendarAppUser: String
        get() = prefs.getString(CALENDAR_APP_USER, "") ?: ""
        set(value) = prefs.edit { putString(CALENDAR_APP_USER, value) }

    var calendarAppClassName: String?
        get() = prefs.getString(CALENDAR_APP_CLASS_NAME, "")
        set(value) = prefs.edit { putString(CALENDAR_APP_CLASS_NAME, value ?: "") }

    fun updateAppActivityClassName(packageName: String, activityClassName: String) {
        for (i in HOME_SLOTS) {
            if (getAppPackage(i) == packageName) setAppActivityClassName(i, activityClassName)
        }
        if (clockAppPackage == packageName) clockAppClassName = activityClassName
        if (calendarAppPackage == packageName) calendarAppClassName = activityClassName
        if (appPackageSwipeLeft == packageName) appActivityClassNameSwipeLeft = activityClassName
        if (appPackageSwipeRight == packageName) appActivityClassNameRight = activityClassName
    }

    fun getAppRenameLabel(identifier: String): String =
        prefs.getString("RENAME_$identifier", "") ?: ""

    fun setAppRenameLabel(identifier: String, renameLabel: String) =
        prefs.edit { putString("RENAME_$identifier", renameLabel) }

    fun exportBackup(): String = Backup.encode(prefs.all)

    /** Replaces everything a backup covers in one step; what the file leaves out returns to its default. */
    fun restoreBackup(settings: Map<String, Any>) {
        prefs.edit(commit = true) {
            prefs.all.keys.filter(Backup::covers).forEach(::remove)
            for ((key, value) in settings) {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
        }
    }

    companion object {
        private val HOME_SLOTS = 1..8
        private const val PREFS_FILENAME = "app.featherlauncher"
        private const val FIRST_OPEN = "FIRST_OPEN"
        private const val FIRST_SETTINGS_OPEN = "FIRST_SETTINGS_OPEN"
        private const val AUTO_SHOW_KEYBOARD = "AUTO_SHOW_KEYBOARD"
        private const val HOME_APPS_NUM = "HOME_APPS_NUM"
        private const val HOME_ALIGNMENT = "HOME_ALIGNMENT"
        private const val HOME_VERTICAL_ALIGNMENT = "HOME_VERTICAL_ALIGNMENT"
        private const val APP_LABEL_ALIGNMENT = "APP_LABEL_ALIGNMENT"
        private const val STATUS_BAR = "STATUS_BAR"
        private const val DATE_TIME_VISIBILITY = "DATE_TIME_VISIBILITY"
        private const val ALPHABET_BAR_MODE = "ALPHABET_BAR_MODE"
        private const val SHOW_BATTERY = "SHOW_BATTERY"
        private const val SHOW_SECTION_HEADERS = "SHOW_SECTION_HEADERS"
        private const val HAPTIC_FEEDBACK = "HAPTIC_FEEDBACK"
        private const val SWIPE_LEFT_ENABLED = "SWIPE_LEFT_ENABLED"
        private const val SWIPE_RIGHT_ENABLED = "SWIPE_RIGHT_ENABLED"
        private const val HIDDEN_APPS = "HIDDEN_APPS"
        private const val APP_THEME = "APP_THEME"
        private const val TEXT_SIZE_SCALE = "TEXT_SIZE_SCALE"
        private const val BOLD_FONT = "BOLD_FONT"
        private const val FONT_FAMILY = "FONT_FAMILY"
        private const val ICON_PACK = "ICON_PACK"
        private const val SHOW_APP_ICONS_HOME = "SHOW_APP_ICONS_HOME"
        private const val SHOW_APP_ICONS_DRAWER = "SHOW_APP_ICONS_DRAWER"
        private const val HIDE_SET_DEFAULT_LAUNCHER = "HIDE_SET_DEFAULT_LAUNCHER"
        private const val WALLPAPER_DARK_TEXT = "WALLPAPER_DARK_TEXT"

        private const val APP_NAME_SWIPE_LEFT = "APP_NAME_SWIPE_LEFT"
        private const val APP_NAME_SWIPE_RIGHT = "APP_NAME_SWIPE_RIGHT"
        private const val APP_PACKAGE_SWIPE_LEFT = "APP_PACKAGE_SWIPE_LEFT"
        private const val APP_PACKAGE_SWIPE_RIGHT = "APP_PACKAGE_SWIPE_RIGHT"
        private const val APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT = "APP_ACTIVITY_CLASS_NAME_SWIPE_LEFT"
        private const val APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT = "APP_ACTIVITY_CLASS_NAME_SWIPE_RIGHT"
        private const val APP_USER_SWIPE_LEFT = "APP_USER_SWIPE_LEFT"
        private const val APP_USER_SWIPE_RIGHT = "APP_USER_SWIPE_RIGHT"
        private const val IS_SHORTCUT_SWIPE_LEFT = "IS_SHORTCUT_SWIPE_LEFT"
        private const val SHORTCUT_ID_SWIPE_LEFT = "SHORTCUT_ID_SWIPE_LEFT"
        private const val IS_SHORTCUT_SWIPE_RIGHT = "IS_SHORTCUT_SWIPE_RIGHT"
        private const val SHORTCUT_ID_SWIPE_RIGHT = "SHORTCUT_ID_SWIPE_RIGHT"
        private const val CLOCK_APP_PACKAGE = "CLOCK_APP_PACKAGE"
        private const val CLOCK_APP_USER = "CLOCK_APP_USER"
        private const val CLOCK_APP_CLASS_NAME = "CLOCK_APP_CLASS_NAME"
        private const val CALENDAR_APP_PACKAGE = "CALENDAR_APP_PACKAGE"
        private const val CALENDAR_APP_USER = "CALENDAR_APP_USER"
        private const val CALENDAR_APP_CLASS_NAME = "CALENDAR_APP_CLASS_NAME"
    }
}
