package app.featherlauncher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import app.featherlauncher.R
import app.featherlauncher.data.AlphabetIndex
import app.featherlauncher.helper.dpToPx
import app.featherlauncher.helper.getColorFromAttr
import app.featherlauncher.helper.isSystemAnimationsDisabled
import kotlin.math.abs
import kotlin.math.cos

/**
 * Niagara-inspired right-edge alphabet scrubber with raised-cosine wave physics,
 * inline floating preview badge, haptic ticks, and Android 10+ gesture exclusion.
 *
 * Only the rightmost [touchStripWidthPx] intercepts ACTION_DOWN so the wider canvas
 * can render the leftward wave arc and preview disc without clipping or blocking
 * touches over the app list underneath.
 */
class AlphabetWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onScrubStart(letter: Char)
        fun onLetterSelected(letter: Char)
        fun onScrubEnd(letter: Char?)
    }

    var listener: Listener? = null
    var hapticEnabled: Boolean = true
    var showHomeAnchor: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                rebuildEntries()
            }
        }

    private var sectionLetters: List<Char> = emptyList()
    private var entries: List<Char> = emptyList()

    private val touchStripWidthPx = 42f.dpToPx()
    private val restRightInsetPx = 14f.dpToPx()
    private val maxWaveOffsetPx = 34f.dpToPx()
    private val waveRadiusPx = 88f.dpToPx()
    private val badgeRadiusPx = 23f.dpToPx()
    private val badgeCenterFromRightPx = 82f.dpToPx()
    private val railTouchSlopPx = 16f.dpToPx()

    private val baseTextSizePx = spToPx(10.5f)
    private val peakTextSizePx = spToPx(19f)
    private val badgeTextSizePx = spToPx(23f)

    private var primaryColor = Color.WHITE
    private var inverseColor = Color.BLACK
    private var shadowColor = 0x80000000.toInt()
    private var animationsDisabled = false

    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val activeLetterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f.dpToPx()
    }

    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = badgeTextSizePx
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    private val textBounds = Rect()
    private val exclusionRect = Rect()
    private val exclusionList = listOf(exclusionRect)

    private var isTouching = false
    private var touchY = -1f
    private var selectedIndex = -1
    private var activeFactor = 0f
    private var lastFrameMs = 0L

    private var railTop = 0f
    private var railBottom = 0f

    init {
        refreshThemeColors()
    }

    fun refreshThemeColors() {
        primaryColor = context.getColorFromAttr(R.attr.primaryColor)
        inverseColor = context.getColorFromAttr(R.attr.primaryInverseColor)
        shadowColor = context.getColorFromAttr(R.attr.primaryTextShadowColor)
        animationsDisabled = context.isSystemAnimationsDisabled()

        letterPaint.color = primaryColor
        letterPaint.setShadowLayer(2f.dpToPx(), 0f, 1f.dpToPx(), shadowColor)

        activeLetterPaint.color = primaryColor
        activeLetterPaint.setShadowLayer(3f.dpToPx(), 0f, 1f.dpToPx(), shadowColor)

        badgeBgPaint.color = withAlpha(inverseColor, 224)
        badgeStrokePaint.color = withAlpha(primaryColor, 48)
        badgeTextPaint.color = primaryColor
        invalidate()
    }

    fun setLetters(letters: List<Char>) {
        if (sectionLetters == letters) return
        sectionLetters = letters
        rebuildEntries()
    }

    private fun rebuildEntries() {
        val built = ArrayList<Char>(sectionLetters.size + 1)
        if (showHomeAnchor) built.add(AlphabetIndex.HOME_SYMBOL)
        built.addAll(sectionLetters)
        entries = built
        if (selectedIndex >= entries.size) selectedIndex = -1
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Sit comfortably in the reachable vertical thumb band, clear of status bar & gesture pill.
        railTop = h * 0.14f
        railBottom = h * 0.88f
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && height > 0 && width > 0) {
            // Respect Android's 200dp per-edge system gesture exclusion cap, centered on the thumb zone.
            val capPx = 196.dpToPx()
            val midY = ((railTop + railBottom) * 0.5f).toInt()
            val half = (capPx / 2).coerceAtMost(height / 2)
            exclusionRect.set(
                (width - touchStripWidthPx.toInt()).coerceAtLeast(0),
                (midY - half).coerceAtLeast(0),
                width,
                (midY + half).coerceAtMost(height),
            )
            ViewCompat.setSystemGestureExclusionRects(this, exclusionList)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (entries.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x < width - touchStripWidthPx) return false
                if (event.y < railTop - railTouchSlopPx || event.y > railBottom + railTouchSlopPx) {
                    return false
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                isTouching = true
                touchY = event.y.coerceIn(railTop, railBottom)
                lastFrameMs = SystemClock.uptimeMillis()
                if (animationsDisabled) activeFactor = 1f
                val idx = indexForY(touchY)
                selectedIndex = idx
                val letter = entries[idx]
                triggerHaptic()
                listener?.onScrubStart(letter)
                listener?.onLetterSelected(letter)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isTouching) return false
                touchY = event.y.coerceIn(railTop, railBottom)
                val idx = indexForY(touchY)
                if (idx != selectedIndex) {
                    selectedIndex = idx
                    val letter = entries[idx]
                    triggerHaptic()
                    listener?.onLetterSelected(letter)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isTouching) return false
                val finalLetter = entries.getOrNull(selectedIndex)
                isTouching = false
                lastFrameMs = SystemClock.uptimeMillis()
                if (animationsDisabled) {
                    activeFactor = 0f
                    selectedIndex = -1
                }
                listener?.onScrubEnd(finalLetter)
                invalidate()
                return true
            }
        }
        return false
    }

    private fun indexForY(y: Float): Int {
        val span = (railBottom - railTop).coerceAtLeast(1f)
        val fraction = ((y - railTop) / span).coerceIn(0f, 0.9999f)
        return (fraction * entries.size).toInt().coerceIn(0, entries.lastIndex)
    }

    private fun triggerHaptic() {
        if (!hapticEnabled) return
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TEXT_HANDLE_MOVE
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        performHapticFeedback(constant)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (entries.isEmpty() || height <= 0 || width <= 0) return

        // Advance wave interpolation smoothly without allocating ValueAnimators.
        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(1L, 50L)) / 1000f
        lastFrameMs = now
        val target = if (isTouching) 1f else 0f
        if (animationsDisabled) {
            activeFactor = target
            if (!isTouching) selectedIndex = -1
        } else if (abs(activeFactor - target) > 0.005f) {
            val rate = if (isTouching) 22f else 12f
            val step = (dt * rate).coerceAtMost(1f)
            activeFactor += (target - activeFactor) * step
            postInvalidateOnAnimation()
        } else {
            activeFactor = target
            if (!isTouching) selectedIndex = -1
        }

        val span = (railBottom - railTop).coerceAtLeast(1f)
        val itemHeight = span / entries.size.toFloat()
        val restCenterX = width - restRightInsetPx

        for (i in entries.indices) {
            val ch = entries[i]
            val itemCenterY = railTop + (i + 0.5f) * itemHeight
            var waveFactor = 0f

            if (activeFactor > 0.001f && touchY >= 0f) {
                val dist = abs(touchY - itemCenterY)
                if (dist < waveRadiusPx) {
                    val bell = 0.5f * (1f + cos(Math.PI * (dist / waveRadiusPx)).toFloat())
                    waveFactor = bell * activeFactor
                }
            }

            val isSelected = isTouching && i == selectedIndex
            val paint = if (isSelected) activeLetterPaint else letterPaint
            paint.textSize = baseTextSizePx + (peakTextSizePx - baseTextSizePx) * waveFactor
            paint.alpha = if (isSelected) 255 else (118 + (137 * waveFactor)).toInt().coerceIn(0, 255)

            val drawX = restCenterX - maxWaveOffsetPx * waveFactor
            val label = ch.toString()
            paint.getTextBounds(label, 0, 1, textBounds)
            val baselineY = itemCenterY + textBounds.height() * 0.5f - textBounds.bottom
            canvas.drawText(label, drawX, baselineY, paint)
        }

        // Floating monochrome preview disc beside the thumb while scrubbing.
        if (activeFactor > 0.05f && selectedIndex in entries.indices && touchY >= 0f) {
            val badgeX = (width - badgeCenterFromRightPx).coerceAtLeast(badgeRadiusPx + 8f)
            val badgeY = touchY.coerceIn(railTop, railBottom)
            val scale = 0.84f + 0.16f * activeFactor
            val r = badgeRadiusPx * scale

            badgeBgPaint.alpha = (224 * activeFactor).toInt().coerceIn(0, 255)
            badgeStrokePaint.alpha = (56 * activeFactor).toInt().coerceIn(0, 255)
            badgeTextPaint.alpha = (255 * activeFactor).toInt().coerceIn(0, 255)

            canvas.drawCircle(badgeX, badgeY, r, badgeBgPaint)
            canvas.drawCircle(badgeX, badgeY, r, badgeStrokePaint)

            val activeLabel = entries[selectedIndex].toString()
            badgeTextPaint.getTextBounds(activeLabel, 0, 1, textBounds)
            val baselineY = badgeY + textBounds.height() * 0.5f - textBounds.bottom
            canvas.drawText(activeLabel, badgeX, baselineY, badgeTextPaint)
        }
    }

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
