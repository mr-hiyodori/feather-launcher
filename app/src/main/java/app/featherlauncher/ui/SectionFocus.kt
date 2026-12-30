package app.featherlauncher.ui

import android.view.View
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import app.featherlauncher.helper.isSystemAnimationsDisabled

/**
 * Shows one letter's rows and hides the rest while the finger is on the alphabet bar.
 *
 * The list itself never changes, so the rows are already where they will rest: lifting the finger only
 * brings the neighbours back. Hidden rows are INVISIBLE, which keeps their space and blocks their touches.
 */
class SectionFocus(private val recycler: RecyclerView) : RecyclerView.OnChildAttachStateChangeListener {

    private var visibleRange: IntRange? = null

    init {
        recycler.addOnChildAttachStateChangeListener(this)
    }

    fun show(range: IntRange) {
        visibleRange = range
        apply()
    }

    fun clear() {
        if (visibleRange == null) return
        visibleRange = null
        val fade = !recycler.context.isSystemAnimationsDisabled()
        for (row in recycler.children) {
            if (row.visibility == View.VISIBLE) continue
            row.visibility = View.VISIBLE
            if (fade) {
                row.alpha = 0f
                row.animate().alpha(1f).setDuration(FADE_MS).start()
            }
        }
    }

    /** Rows can keep their view but change position in a layout pass, so call this after each one. */
    fun apply() {
        if (visibleRange != null) recycler.children.forEach(::applyTo)
    }

    private fun applyTo(row: View) {
        val range = visibleRange
        val shown = range == null || recycler.getChildLayoutPosition(row) in range
        row.animate().cancel()
        row.alpha = 1f
        row.visibility = if (shown) View.VISIBLE else View.INVISIBLE
    }

    override fun onChildViewAttachedToWindow(view: View) = applyTo(view)

    override fun onChildViewDetachedFromWindow(view: View) = Unit

    private companion object {
        const val FADE_MS = 120L
    }
}
