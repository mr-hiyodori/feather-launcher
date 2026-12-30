package app.featherlauncher.data

import android.os.UserHandle
import java.text.CollationKey

sealed class AppModel : Comparable<AppModel> {
    abstract val appLabel: String
    abstract val key: CollationKey?
    abstract val appPackage: String
    abstract val user: UserHandle?
    abstract val isNew: Boolean
    abstract val stableId: Long

    data class App(
        override val appLabel: String,
        override val key: CollationKey?,
        override val appPackage: String,
        val activityClassName: String?,
        override val isNew: Boolean = false,
        override val user: UserHandle,
    ) : AppModel() {
        override val stableId: Long = fnv1a64("A|$appPackage|${activityClassName.orEmpty()}|$user")
    }

    data class PinnedShortcut(
        override val appLabel: String,
        override val key: CollationKey?,
        override val appPackage: String,
        val shortcutId: String,
        override val isNew: Boolean = false,
        override val user: UserHandle,
    ) : AppModel() {
        val identity: String
            get() = shortcutIdentity(appPackage, shortcutId, user.toString())

        override val stableId: Long = fnv1a64("S|$identity")
    }

    data class SectionHeader(
        val letter: Char,
    ) : AppModel() {
        override val appLabel: String = letter.toString()
        override val key: CollationKey? = null
        override val appPackage: String = ""
        override val user: UserHandle? = null
        override val isNew: Boolean = false
        override val stableId: Long = 0x100000000L + letter.code.toLong()
    }

    data class PrivateSpaceHeader(
        val isLocked: Boolean = true,
    ) : AppModel() {
        override val appLabel: String = ""
        override val key: CollationKey? = null
        override val appPackage: String = ""
        override val user: UserHandle? = null
        override val isNew: Boolean = false
        override val stableId: Long = 0x200000000L
    }

    override fun compareTo(other: AppModel): Int = when {
        key != null && other.key != null -> key!!.compareTo(other.key)
        else -> appLabel.compareTo(other.appLabel, true)
    }
}

private fun fnv1a64(input: String): Long {
    var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
    for (i in input.indices) {
        hash = hash xor input[i].code.toLong()
        hash *= 0x100000001b3L
    }
    return hash
}
