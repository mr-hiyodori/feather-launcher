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
 * Niagara-inspired right-edge Alphabet Wave Scrubber.
 *
 * Proportions grounded in ergonomic one-handed study:
 * - Compact lower-right thumb-zone rail (~21dp per letter, anchored in the natural thumb arc)
 *   so every letter from ★ to Z is reachable without shifting grip.
 * - Wide sweeping raised-cosine wave arc (~176dp radius, ~86dp peak leftward bow) keeping
 *   letters crisp and uniform while curving gracefully around the thumb.
 * - Soft translucent floating preview disc centered inside the concave wave pocket.
 * - Optional auto-hide at rest (invisible until touched, then fans smoothly into the wave).
 * - Android 10+ 200dp system gesture exclusion centered on the thumb zone.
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
    var autoHideAtRest: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var showHomeAnchor: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                rebuildEntries()
            }
        }

    private var sectionLetters: List<Char> = emptyList()
    private var entries: List<Char> = emptyList()

    private val touchStripWidthPx = 56f.dpToPx()
    private val restRightInsetPx = 32f.dpToPx()
    private val maxWaveOffsetPx = 86f.dpToPx()
    private val waveRadiusPx = 172f.dpToPx()
    private val badgeRadiusPx = 22f.dpToPx()
    private val badgeCenterFromRightPx = 156f.dpToPx()
    private val railTouchSlopPx = 20f.dpToPx()
    private val idealStepPx = 20.5f.dpToPx()

    private val baseTextSizePx = spToPx(13.5f)
    private val peakTextSizePx = spToPx(15f)
    private val badgeTextSizePx = spToPx(22f)

    private var primaryColor = Color.WHITE
    private var animationsDisabled = false

    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = baseTextSizePx
    }

    private val activeLetterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = peakTextSizePx
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = badgeTextSizePx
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

    /** Home draws the letters on the wallpaper, so their color can differ from the theme. */
    fun setLetterColor(color: Int) {
        if (primaryColor == color) return
        primaryColor = color
        applyColors()
        invalidate()
    }

    private fun applyColors() {
        letterPaint.color = primaryColor
        activeLetterPaint.color = primaryColor
        // Niagara-style soft translucent circular disc without harsh outlines.
        badgeBgPaint.color = withAlpha(primaryColor, 34)
        badgeTextPaint.color = withAlpha(primaryColor, 220)
    }

    fun refreshThemeColors() {
        primaryColor = context.getColorFromAttr(R.attr.primaryColor)
        applyColors()
        animationsDisabled = context.isSystemAnimationsDisabled()

        // Fixed glyph sizes with zero blur shadow layers keep Skia's GPU glyph atlas 100% warm
        // (eliminating per-frame shadow mask allocations and GL mtrack growth while scrubbing).
        letterPaint.textSize = baseTextSizePx
        activeLetterPaint.textSize = peakTextSizePx

        // Same font as the app names. Plain sans is too thin at this size, so use its medium weight.
        val font = TypedValue().also { context.theme.resolveAttribute(R.attr.mainFontFamily, it, true) }
            .string?.toString() ?: "sans-serif"
        val railFont = if (font.startsWith("sans-serif")) "sans-serif-medium" else font
        letterPaint.typeface = Typeface.create(railFont, Typeface.NORMAL)
        activeLetterPaint.typeface = Typeface.create(font, Typeface.BOLD)
        badgeTextPaint.typeface = Typeface.create(railFont, Typeface.BOLD)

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
        computeRailBounds()
        updateGestureExclusion()
        invalidate()
    }

    private fun computeRailBounds() {
        if (height <= 0) return
        val maxBottom = height * 0.875f
        val minTop = height * 0.16f
        val desiredSpan = (entries.size.coerceAtLeast(1) * idealStepPx)
            .coerceAtMost(maxBottom - minTop)
        railBottom = maxBottom
        railTop = (maxBottom - desiredSpan).coerceAtLeast(minTop)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeRailBounds()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        computeRailBounds()
        updateGestureExclusion()
    }

    private fun updateGestureExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || height <= 0 || width <= 0) return
        // Center Android's 200dp per-edge exclusion cap directly over the thumb-zone alphabet rail.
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

        val now = SystemClock.uptimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(1L, 50L)) / 1000f
        lastFrameMs = now
        val target = if (isTouching) 1f else 0f
        if (animationsDisabled) {
            activeFactor = target
            if (!isTouching) selectedIndex = -1
        } else if (abs(activeFactor - target) > 0.004f) {
            val rate = if (isTouching) 20f else 11f
            val step = (dt * rate).coerceAtMost(1f)
            activeFactor += (target - activeFactor) * step
            postInvalidateOnAnimation()
        } else {
            activeFactor = target
            if (!isTouching) selectedIndex = -1
        }

        if (autoHideAtRest && activeFactor <= 0.004f) return

        val span = (railBottom - railTop).coerceAtLeast(1f)
        val itemHeight = span / entries.size.toFloat()
        val restCenterX = width - restRightInsetPx
        val baseAlpha = if (autoHideAtRest) (220f * activeFactor).toInt() else 185

        val baseBaselineOffset = -(letterPaint.ascent() + letterPaint.descent()) * 0.5f
        val activeBaselineOffset = -(activeLetterPaint.ascent() + activeLetterPaint.descent()) * 0.5f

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
            paint.alpha = if (isSelected) 255 else (baseAlpha + ((255 - baseAlpha) * waveFactor).toInt()).coerceIn(0, 255)

            val drawX = restCenterX - maxWaveOffsetPx * waveFactor
            val baselineY = itemCenterY + if (isSelected) activeBaselineOffset else baseBaselineOffset
            canvas.drawText(ch.toString(), drawX, baselineY, paint)
        }

        // Soft floating circular preview inside the concave wave arc.
        if (activeFactor > 0.05f && selectedIndex in entries.indices && touchY >= 0f) {
            val badgeX = (width - badgeCenterFromRightPx).coerceAtLeast(badgeRadiusPx + 8f)
            val badgeY = touchY.coerceIn(railTop, railBottom)
            val r = badgeRadiusPx * (0.88f + 0.12f * activeFactor)

            badgeBgPaint.alpha = (38 * activeFactor).toInt().coerceIn(0, 255)
            badgeTextPaint.alpha = (230 * activeFactor).toInt().coerceIn(0, 255)

            canvas.drawCircle(badgeX, badgeY, r, badgeBgPaint)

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
