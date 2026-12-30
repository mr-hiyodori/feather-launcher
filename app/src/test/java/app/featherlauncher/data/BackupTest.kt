package app.featherlauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    private val settings = mapOf(
        "APP_NAME_1" to "Chrome", "APP_PACKAGE_1" to "com.android.chrome", "APP_USER_1" to "UserHandle{0}",
        "IS_SHORTCUT_1" to false, "HOME_APPS_NUM" to 5, "TEXT_SIZE_SCALE" to 1.0f, "STATUS_BAR" to false,
        "HOME_ALIGNMENT" to 0x00800005, "APP_THEME" to -1, "FONT_FAMILY" to "serif",
        "HIDDEN_APPS" to setOf("a|UserHandle{0}", "b|UserHandle{0}"), "RENAME_com.android.chrome" to "Web \"x\" é",
    )

    private fun file(body: String) = """{"app":"feather-launcher","format":1,"settings":{$body}}"""

    @Test
    fun `everything saved comes back with the same types`() {
        assertEquals(settings, Backup.decode(Backup.encode(settings)))
    }

    @Test
    fun `state of this one phone is left out`() {
        val phoneOnly = mapOf("FIRST_OPEN" to false, "WALLPAPER_DARK_TEXT" to true, "HIDE_SET_DEFAULT_LAUNCHER" to true)
        assertEquals(settings, Backup.decode(Backup.encode(settings + phoneOnly)))
    }

    @Test
    fun `other files are refused`() {
        for (bad in listOf("", "hello", "[]", "{}", """{"app":"other","format":1,"settings":{}}""",
            """{"app":"feather-launcher","format":2,"settings":{}}""", """{"app":"feather-launcher","format":1}""")) {
            assertNull(bad, Backup.decode(bad))
        }
    }

    @Test
    fun `wrong types, bad values and unknown keys are skipped, the rest is kept`() {
        val decoded = Backup.decode(file(
            """"HOME_APPS_NUM":"5","APP_THEME":99,"STATUS_BAR":1,"TEXT_SIZE_SCALE":500,"HIDDEN_APPS":"x",
               "APP_NAME_1":7,"APP_NAME_9":"x","EVIL":true,"FIRST_OPEN":true,"BOLD_FONT":null,"HOME_ALIGNMENT":3,
               "ALPHABET_BAR_MODE":2""",
        ))
        assertEquals(mapOf("ALPHABET_BAR_MODE" to 2), decoded)
    }

    @Test
    fun `a backup is fitted to the apps on this phone`() {
        val fitted = Backup.fitToPhone(
            mapOf(
                "APP_NAME_1" to "Gone", "APP_PACKAGE_1" to "gone",
                "APP_NAME_2" to "Chat", "APP_PACKAGE_2" to "here", "IS_SHORTCUT_2" to true, "SHORTCUT_ID_2" to "x",
                "APP_NAME_SWIPE_LEFT" to "Samsung", "APP_PACKAGE_SWIPE_LEFT" to "gone",
                "APP_NAME_SWIPE_RIGHT" to "Phone", "APP_PACKAGE_SWIPE_RIGHT" to "here",
                "CLOCK_APP_PACKAGE" to "gone", "CLOCK_APP_CLASS_NAME" to "c", "CALENDAR_APP_PACKAGE" to "here",
                "ICON_PACK" to "gone",
            ),
        ) { it == "here" }
        assertEquals(
            mapOf(
                "APP_NAME_1" to "Gone", "APP_PACKAGE_1" to "gone",
                "APP_NAME_SWIPE_RIGHT" to "Phone", "APP_PACKAGE_SWIPE_RIGHT" to "here",
                "CALENDAR_APP_PACKAGE" to "here",
            ),
            fitted,
        )
    }
}
