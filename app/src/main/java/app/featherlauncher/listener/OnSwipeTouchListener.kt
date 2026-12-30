package app.featherlauncher.listener

import android.content.Context
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import app.featherlauncher.data.Constants
import kotlin.math.abs

internal open class OnSwipeTouchListener(c: Context?) : OnTouchListener {
    private var activeView: View? = null
    private var longPressRunnable: Runnable? = null
    private val gestureDetector = GestureDetector(c, GestureListener())

    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        activeView = view
        when (motionEvent.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cancelPendingLongPress()
        }
        return gestureDetector.onTouchEvent(motionEvent)
    }

    private fun cancelPendingLongPress() {
        longPressRunnable?.let { activeView?.removeCallbacks(it) }
        longPressRunnable = null
    }

    private inner class GestureListener : SimpleOnGestureListener() {
        private val swipeThreshold = 100
        private val swipeVelocityThreshold = 100

        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onClick()
            return super.onSingleTapUp(e)
        }

        override fun onLongPress(e: MotionEvent) {
            val view = activeView ?: return
            cancelPendingLongPress()
            val runnable = Runnable {
                longPressRunnable = null
                onLongClick()
            }
            longPressRunnable = runnable
            view.postDelayed(runnable, Constants.LONG_PRESS_DELAY_MS)
        }

        override fun onFling(
            event1: MotionEvent?,
            event2: MotionEvent,
            velocityX: Float,
            velocityY: Float,
        ): Boolean {
            val diffY = event2.y - (event1?.y ?: 0f)
            val diffX = event2.x - (event1?.x ?: 0f)
            if (abs(diffX) > abs(diffY)) {
                if (abs(diffX) > swipeThreshold && abs(velocityX) > swipeVelocityThreshold) {
                    if (diffX > 0) onSwipeRight() else onSwipeLeft()
                }
            } else {
                if (abs(diffY) > swipeThreshold && abs(velocityY) > swipeVelocityThreshold) {
                    if (diffY < 0) onSwipeUp() else onSwipeDown()
                }
            }
            return false
        }
    }

    open fun onSwipeRight() {}
    open fun onSwipeLeft() {}
    open fun onSwipeUp() {}
    open fun onSwipeDown() {}
    open fun onLongClick() {}
    open fun onClick() {}
}
