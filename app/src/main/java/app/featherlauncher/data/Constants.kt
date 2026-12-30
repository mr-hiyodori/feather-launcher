package app.featherlauncher.data

object Constants {

    object Key {
        const val FLAG = "flag"
        const val RENAME = "rename"
        const val INITIAL_LETTER = "initial_letter"
    }

    object DateTime {
        const val OFF = 0
        const val ON = 1
        const val DATE_ONLY = 2

        fun isTimeVisible(dateTimeVisibility: Int): Boolean = dateTimeVisibility == ON
        fun isDateVisible(dateTimeVisibility: Int): Boolean =
            dateTimeVisibility == ON || dateTimeVisibility == DATE_ONLY
    }

    object AlphabetBar {
        const val BOTH = 0        // Home + App Drawer (Niagara-style)
        const val AUTO_HIDE = 1   // Hidden at rest on Home; wave fans out on edge touch
        const val DRAWER_ONLY = 2 // App Drawer only
        const val OFF = 3
    }

    object Font {
        const val SANS_LIGHT = "sans_light"
        const val SANS = "sans"
        const val MONOSPACE = "monospace"
        const val SERIF = "serif"
    }

    val CLOCK_APP_PACKAGES = arrayOf(
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.oneplus.deskclock",
        "com.miui.clock",
    )

    const val FLAG_LAUNCH_APP = 100
    const val FLAG_HIDDEN_APPS = 101

    const val FLAG_SET_HOME_APP_1 = 1
    const val FLAG_SET_HOME_APP_2 = 2
    const val FLAG_SET_HOME_APP_3 = 3
    const val FLAG_SET_HOME_APP_4 = 4
    const val FLAG_SET_HOME_APP_5 = 5
    const val FLAG_SET_HOME_APP_6 = 6
    const val FLAG_SET_HOME_APP_7 = 7
    const val FLAG_SET_HOME_APP_8 = 8

    const val FLAG_SET_SWIPE_LEFT_APP = 11
    const val FLAG_SET_SWIPE_RIGHT_APP = 12
    const val FLAG_SET_CLOCK_APP = 13
    const val FLAG_SET_CALENDAR_APP = 14

    const val REQUEST_CODE_LAUNCHER_SELECTOR = 678

    const val LONG_PRESS_DELAY_MS = 450L
    const val ONE_HOUR_IN_MILLIS = 3600000L
    const val MIN_ANIM_REFRESH_RATE = 30f
}
