package app.featherlauncher.listener

import android.content.Context
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import kotlin.math.abs

/** Swipes, taps and long presses for the Home background and for each Home app. */
internal open class SwipeTouchListener(
    context: Context,
    private val targetView: View,
    private val showPressed: Boolean = false,
) : OnTouchListener {
    private val gestureDetector = GestureDetector(context, GestureListener())

    override fun onTouch(view: View, motionEvent: MotionEvent): Boolean {
        if (showPressed) {
            when (motionEvent.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.isPressed = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.isPressed = false
            }
        }
        return gestureDetector.onTouchEvent(motionEvent)
    }

    private inner class GestureListener : SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onClick(targetView)
            return super.onSingleTapUp(e)
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            onDoubleClick()
            return true
        }

        // GestureDetector already waits for the system long-press timeout; add no delay of our own.
        override fun onLongPress(e: MotionEvent) = onLongClick(targetView)

        override fun onFling(
            event1: MotionEvent?,
            event2: MotionEvent,
            velocityX: Float,
            velocityY: Float,
        ): Boolean {
            val diffY = event2.y - (event1?.y ?: 0f)
            val diffX = event2.x - (event1?.x ?: 0f)
            if (abs(diffX) > abs(diffY)) {
                if (abs(diffX) > SWIPE_THRESHOLD && abs(velocityX) > SWIPE_THRESHOLD) {
                    if (diffX > 0) onSwipeRight() else onSwipeLeft()
                }
            } else if (abs(diffY) > SWIPE_THRESHOLD && abs(velocityY) > SWIPE_THRESHOLD) {
                if (diffY < 0) onSwipeUp() else onSwipeDown()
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
    open fun onDoubleClick() {}

    private companion object {
        const val SWIPE_THRESHOLD = 100
    }
}
