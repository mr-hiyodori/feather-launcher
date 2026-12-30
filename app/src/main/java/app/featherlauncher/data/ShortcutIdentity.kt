package app.featherlauncher.data

fun shortcutIdentity(packageName: String, shortcutId: String, userHandle: String): String =
    "$packageName|$shortcutId|$userHandle"
