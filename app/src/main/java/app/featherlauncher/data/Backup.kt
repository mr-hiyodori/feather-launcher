package app.featherlauncher.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Turns the saved settings into a file and back.
 *
 * A file can come from anywhere, and a value of the wrong type would crash the Home app on every start.
 * So only the keys listed here are read, and only values that are valid for them.
 */
object Backup {
    const val MAX_BYTES = 1_000_000
    private const val APP = "feather-launcher"
    private const val FORMAT = 1

    private val text: (Any) -> Any? = { it as? String }
    private val flag: (Any) -> Any? = { it as? Boolean }
    private fun oneOf(vararg allowed: Int): (Any) -> Any? = { v -> (v as? Int)?.takeIf { it in allowed } }

    private const val START = 0x00800003 // Gravity.START
    private const val END = 0x00800005 // Gravity.END
    private const val CENTER = 17
    private const val TOP = 48
    private const val MIDDLE = 16
    private const val BOTTOM = 80

    private val rules: Map<String, (Any) -> Any?> = buildMap {
        for (key in listOf(
            "AUTO_SHOW_KEYBOARD", "STATUS_BAR", "SHOW_BATTERY", "SHOW_SECTION_HEADERS", "HAPTIC_FEEDBACK",
            "SWIPE_LEFT_ENABLED", "SWIPE_RIGHT_ENABLED", "BOLD_FONT", "SHOW_APP_ICONS_HOME", "SHOW_APP_ICONS_DRAWER",
        )) put(key, flag)
        put("HOME_APPS_NUM", oneOf(*(0..8).toList().toIntArray()))
        put("HOME_ALIGNMENT", oneOf(START, CENTER, END))
        put("APP_LABEL_ALIGNMENT", oneOf(START, CENTER, END))
        put("HOME_VERTICAL_ALIGNMENT", oneOf(TOP, MIDDLE, BOTTOM))
        put("DATE_TIME_VISIBILITY", oneOf(0, 1, 2))
        put("ALPHABET_BAR_MODE", oneOf(0, 1, 2, 3))
        put("APP_THEME", oneOf(-1, 1, 2))
        put("TEXT_SIZE_SCALE") { v -> (v as? Number)?.toFloat()?.takeIf { it in 0.6f..2f } }
        put("FONT_FAMILY", text)
        put("ICON_PACK", text)
        put("HIDDEN_APPS") { v ->
            (v as? JSONArray)?.let { list -> (0 until list.length()).mapNotNullTo(HashSet()) { list.opt(it) as? String } }
        }
        for (slot in 1..8) putApp("_$slot")
        putApp("_SWIPE_LEFT")
        putApp("_SWIPE_RIGHT")
        for (key in listOf("CLOCK_APP", "CALENDAR_APP")) {
            for (part in listOf("PACKAGE", "USER", "CLASS_NAME")) put("${key}_$part", text)
        }
    }

    private fun MutableMap<String, (Any) -> Any?>.putApp(suffix: String) {
        for (key in listOf("APP_NAME", "APP_PACKAGE", "APP_ACTIVITY_CLASS_NAME", "APP_USER", "SHORTCUT_ID")) {
            put(key + suffix, text)
        }
        put("IS_SHORTCUT$suffix", flag)
    }

    private fun ruleFor(key: String): ((Any) -> Any?)? = rules[key] ?: if (key.startsWith("RENAME_")) text else null

    fun covers(key: String): Boolean = ruleFor(key) != null

    fun encode(settings: Map<String, *>): String {
        val saved = JSONObject()
        for ((key, value) in settings.toSortedMap()) {
            if (value == null || !covers(key)) continue
            saved.put(key, if (value is Set<*>) JSONArray(value) else value)
        }
        return JSONObject().put("app", APP).put("format", FORMAT).put("settings", saved).toString(2)
    }

    /** The settings in a backup file, or null if [content] is not one. */
    fun decode(content: String): Map<String, Any>? {
        val root = try {
            JSONObject(content)
        } catch (_: JSONException) {
            return null
        }
        if (root.optString("app") != APP || root.optInt("format") != FORMAT) return null
        val saved = root.optJSONObject("settings") ?: return null
        val result = HashMap<String, Any>()
        for (key in saved.keys()) {
            ruleFor(key)?.invoke(saved.get(key))?.let { result[key] = it }
        }
        return result
    }

    /**
     * Fits a backup to this phone. Home apps that are not installed stay (dimmed, and back once installed),
     * but pinned shortcuts belong to the phone that made them, and a clock, calendar, swipe app or icon pack
     * that is missing here goes back to the default instead of leaving a dead button.
     */
    fun fitToPhone(settings: Map<String, Any>, isInstalled: (String) -> Boolean): Map<String, Any> {
        val dropped = HashSet<String>()
        fun drop(suffix: String) {
            rules.keys.filterTo(dropped) { it.endsWith(suffix) }
        }

        fun missing(key: String): Boolean =
            (settings[key] as? String).orEmpty().let { it.isNotEmpty() && !isInstalled(it) }

        for (slot in 1..8) if (settings["IS_SHORTCUT_$slot"] == true) drop("_$slot")
        for (side in listOf("_SWIPE_LEFT", "_SWIPE_RIGHT")) {
            if (settings["IS_SHORTCUT$side"] == true || missing("APP_PACKAGE$side")) drop(side)
        }
        for (app in listOf("CLOCK_APP", "CALENDAR_APP")) {
            if (missing("${app}_PACKAGE")) dropped += listOf("${app}_PACKAGE", "${app}_USER", "${app}_CLASS_NAME")
        }
        if (missing("ICON_PACK")) dropped += "ICON_PACK"
        return settings - dropped
    }
}
