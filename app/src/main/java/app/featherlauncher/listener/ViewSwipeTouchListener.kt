package app.featherlauncher.listener

import android.content.Context
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import app.featherlauncher.data.Constants
import kotlin.math.abs

internal open class ViewSwipeTouchListener(c: Context?, private val targetView: View) : OnTouchListener {
    private var longPressRunnable: Runnable? = null
    private val gestureDetector = GestureDetector(c, GestureListener())

    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        when (motionEvent.actionMasked) {
            MotionEvent.ACTION_DOWN -> view.isPressed = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                cancelPendingLongPress()
            }
        }
        return gestureDetector.onTouchEvent(motionEvent)
    }

    private fun cancelPendingLongPress() {
        longPressRunnable?.let { targetView.removeCallbacks(it) }
        longPressRunnable = null
    }

    private inner class GestureListener : SimpleOnGestureListener() {
        private val swipeThreshold = 100
        private val swipeVelocityThreshold = 100

        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onClick(targetView)
            return super.onSingleTapUp(e)
        }

        override fun onLongPress(e: MotionEvent) {
            cancelPendingLongPress()
            val runnable = Runnable {
                longPressRunnable = null
                onLongClick(targetView)
            }
            longPressRunnable = runnable
            targetView.postDelayed(runnable, Constants.LONG_PRESS_DELAY_MS)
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
    open fun onLongClick(view: View) {}
    open fun onClick(view: View) {}
}
