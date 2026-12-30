package app.featherlauncher.helper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager

/**
 * Locks the screen for a double tap on Home, and does nothing else: it asks for no events and cannot
 * read the screen. The other way to lock, a device admin, would turn off fingerprint and face unlock
 * until the PIN is entered.
 */
class LockService : AccessibilityService() {

    override fun onServiceConnected() {
        running = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        // Set only while Android keeps the service connected; onUnbind clears it.
        @Suppress("StaticFieldLeak")
        private var running: LockService? = null

        /** Android 9 was the first version that lets a service lock the screen. */
        val isSupported: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        fun isOn(context: Context): Boolean =
            (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager)
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == context.packageName }

        fun lockScreen() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                running?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }
        }

        /** Returns false when Android has not connected the service, so only its settings can turn it off. */
        fun turnOff(): Boolean {
            val service = running ?: return false
            service.disableSelf()
            running = null
            return true
        }
    }
}
