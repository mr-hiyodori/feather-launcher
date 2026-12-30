package app.featherlauncher.helper

import android.util.Log

/** Records a failure the app recovers from, so it can be found with `adb logcat -s Feather`. */
fun logFailure(where: String, error: Throwable) {
    Log.w("Feather", "$where failed", error)
}
