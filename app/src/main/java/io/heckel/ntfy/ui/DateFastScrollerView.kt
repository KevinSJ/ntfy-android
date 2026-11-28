package io.heckel.ntfy.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import io.heckel.ntfy.R
import kotlin.math.roundToInt

/**
 * Material 3 edge-docked fast-scroll date scrubber for a vertical [RecyclerView].
 * Displays a draggable pill handle on the trailing edge while scrolling, and a floating
 * date callout bubble next to the handle while scrubbing through notifications.
 */
class DateFastScrollerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val thumbWidth = 26f * density
    private val thumbHeight = 48f * density
    private val thumbMarginTop = 12f * density
    private val thumbMarginBottom = 16f * density
    private val touchTargetWidth = 48f * density
    private val touchTargetVerticalSlop = 28f * density

    private val trackWidth = 4f * density
    private val trackMarginEnd = 11f * density

    private val bubblePaddingH = 16f * density
    private val bubbleHeight = 40f * density
    private val bubbleMarginToThumb = 14f * density
    private val bubbleCornerRadius = 20f * density

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbActivePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val chevronActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val thumbRect = RectF()
    private val trackRect = RectF()
    private val bubbleRect = RectF()
    private val thumbPath = Path()
    private val chevronPath = Path()

    private var recyclerView: RecyclerView? = null
    private var labelProvider: ((position: Int) -> String?)? = null
    private var onDragStateChanged: ((dragging: Boolean) -> Unit)? = null

    private var scrollFraction: Float = 0f
    private var isDragging: Boolean = false
    private var currentBubbleText: String? = null
    private var lastHapticLabel: String? = null

    private var thumbVisibility: Float = 0f // 0f = hidden, 1f = visible
    private var bubbleVisibility: Float = 0f // 0f = hidden, 1f = visible

    private var thumbAnimator: ValueAnimator? = null
    private var bubbleAnimator: ValueAnimator? = null

    private val autoHideRunnable = Runnable {
        if (!isDragging) {
            animateThumbVisibility(0f)
        }
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            if (!isDragging) {
                syncScrollFractionFromRecyclerView()
                if (dy != 0 && canFastScroll()) {
                    showThumbAndScheduleHide()
                }
            }
        }

        override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE && !isDragging) {
                scheduleAutoHide()
            }
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // Enables clean shadow layer on bubble & handle
        refreshColors()
    }

    fun refreshColors() {
        val surfaceContainerHigh = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorSurfaceContainerHighest,
            Color.LTGRAY
        )
        val primary = MaterialColors.getColor(
            this,
            androidx.appcompat.R.attr.colorPrimary,
            Color.parseColor("#338574")
        )
        val onPrimary = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnPrimary,
            Color.WHITE
        )
        val primaryContainer = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorPrimaryContainer,
            primary
        )
        val onPrimaryContainer = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnPrimaryContainer,
            onPrimary
        )
        val onSurfaceVariant = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            Color.DKGRAY
        )
        val outlineVariant = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOutlineVariant,
            Color.GRAY
        )

        thumbPaint.color = surfaceContainerHigh
        thumbPaint.setShadowLayer(4f * density, 0f, 1.5f * density, Color.argb(55, 0, 0, 0))

        thumbActivePaint.color = primaryContainer
        thumbActivePaint.setShadowLayer(6f * density, 0f, 2f * density, Color.argb(70, 0, 0, 0))

        thumbStrokePaint.color = outlineVariant
        chevronPaint.color = onSurfaceVariant
        chevronActivePaint.color = onPrimaryContainer

        trackPaint.color = Color.argb(
            90,
            Color.red(outlineVariant),
            Color.green(outlineVariant),
            Color.blue(outlineVariant)
        )

        bubblePaint.color = primary
        bubblePaint.setShadowLayer(6f * density, 0f, 2f * density, Color.argb(70, 0, 0, 0))
        bubbleTextPaint.color = onPrimary
        invalidate()
    }

    fun attachToRecyclerView(
        rv: RecyclerView,
        labelProvider: (position: Int) -> String?,
        onDragStateChanged: ((dragging: Boolean) -> Unit)? = null
    ) {
        recyclerView?.removeOnScrollListener(scrollListener)
        recyclerView = rv
        this.labelProvider = labelProvider
        this.onDragStateChanged = onDragStateChanged
        rv.addOnScrollListener(scrollListener)
        syncScrollFractionFromRecyclerView()
    }

    fun showTemporarily() {
        syncScrollFractionFromRecyclerView()
        if (canFastScroll()) {
            showThumbAndScheduleHide()
        }
    }

    fun hideImmediately() {
        removeCallbacks(autoHideRunnable)
        thumbAnimator?.cancel()
        bubbleAnimator?.cancel()
        isDragging = false
        thumbVisibility = 0f
        bubbleVisibility = 0f
        currentBubbleText = null
        invalidate()
    }

    private fun canFastScroll(): Boolean {
        val rv = recyclerView ?: return false
        val itemCount = rv.adapter?.itemCount ?: 0
        if (itemCount < MIN_ITEMS_FOR_FAST_SCROLL) return false
        val range = rv.computeVerticalScrollRange()
        val extent = rv.computeVerticalScrollExtent()
        return range > extent * 1.15f && height > (thumbHeight + thumbMarginTop + thumbMarginBottom)
    }

    private fun syncScrollFractionFromRecyclerView() {
        val rv = recyclerView ?: return
        val range = rv.computeVerticalScrollRange()
        val extent = rv.computeVerticalScrollExtent()
        val offset = rv.computeVerticalScrollOffset()
        val maxOffset = (range - extent).coerceAtLeast(1)
        scrollFraction = (offset.toFloat() / maxOffset.toFloat()).coerceIn(0f, 1f)
        invalidate()
    }

    private fun showThumbAndScheduleHide() {
        removeCallbacks(autoHideRunnable)
        animateThumbVisibility(1f)
        scheduleAutoHide()
    }

    private fun scheduleAutoHide() {
        removeCallbacks(autoHideRunnable)
        postDelayed(autoHideRunnable, AUTO_HIDE_DELAY_MS)
    }

    private fun animateThumbVisibility(target: Float) {
        if (thumbVisibility == target && thumbAnimator?.isRunning != true) return
        thumbAnimator?.cancel()
        thumbAnimator = ValueAnimator.ofFloat(thumbVisibility, target).apply {
            duration = if (target > thumbVisibility) 160L else 240L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                thumbVisibility = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateBubbleVisibility(target: Float) {
        if (bubbleVisibility == target && bubbleAnimator?.isRunning != true) return
        bubbleAnimator?.cancel()
        bubbleAnimator = ValueAnimator.ofFloat(bubbleVisibility, target).apply {
            duration = if (target > bubbleVisibility) 130L else 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                bubbleVisibility = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun availableTrackHeight(): Float {
        return (height - thumbMarginTop - thumbMarginBottom - thumbHeight).coerceAtLeast(1f)
    }

    private fun currentThumbTop(): Float {
        return thumbMarginTop + scrollFraction * availableTrackHeight()
    }

    private fun isRtl(): Boolean = layoutDirection == LAYOUT_DIRECTION_RTL

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!canFastScroll()) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (thumbVisibility < 0.1f) return false
                val inHorizontalHitZone = if (isRtl()) {
                    event.x <= touchTargetWidth
                } else {
                    event.x >= width - touchTargetWidth
                }
                val thumbTop = currentThumbTop()
                val inVerticalHitZone = event.y >= (thumbTop - touchTargetVerticalSlop) &&
                    event.y <= (thumbTop + thumbHeight + touchTargetVerticalSlop)

                if (inHorizontalHitZone && inVerticalHitZone) {
                    isDragging = true
                    removeCallbacks(autoHideRunnable)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    animateThumbVisibility(1f)
                    animateBubbleVisibility(1f)
                    onDragStateChanged?.invoke(true)
                    scrubToTouchY(event.y)
                    return true
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isDragging) return false
                scrubToTouchY(event.y)
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isDragging) return false
                isDragging = false
                lastHapticLabel = null
                parent?.requestDisallowInterceptTouchEvent(false)
                animateBubbleVisibility(0f)
                onDragStateChanged?.invoke(false)
                scheduleAutoHide()
                return true
            }
        }
        return false
    }

    private fun scrubToTouchY(touchY: Float) {
        val rv = recyclerView ?: return
        val itemCount = rv.adapter?.itemCount ?: 0
        if (itemCount <= 0) return

        val clampedY = (touchY - thumbMarginTop - thumbHeight / 2f).coerceIn(0f, availableTrackHeight())
        scrollFraction = (clampedY / availableTrackHeight()).coerceIn(0f, 1f)

        val targetPosition = (scrollFraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
        val layoutManager = rv.layoutManager as? LinearLayoutManager
        if (layoutManager != null) {
            layoutManager.scrollToPositionWithOffset(targetPosition, 0)
        } else {
            rv.scrollToPosition(targetPosition)
        }

        val label = labelProvider?.invoke(targetPosition)
        if (!label.isNullOrEmpty()) {
            currentBubbleText = label
            if (label != lastHapticLabel) {
                if (lastHapticLabel != null) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                lastHapticLabel = label
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (thumbVisibility <= 0.01f && bubbleVisibility <= 0.01f) return
        if (width == 0 || height == 0) return

        val rtl = isRtl()
        val thumbTop = currentThumbTop()
        val thumbCenterY = thumbTop + thumbHeight / 2f

        // 1. Subtle track while dragging
        if (bubbleVisibility > 0.01f) {
            val savedTrackAlpha = trackPaint.alpha
            trackPaint.alpha = (90 * bubbleVisibility).roundToInt()
            val trackLeft = if (rtl) trackMarginEnd else width - trackMarginEnd - trackWidth
            trackRect.set(
                trackLeft,
                thumbMarginTop + thumbHeight / 4f,
                trackLeft + trackWidth,
                height - thumbMarginBottom - thumbHeight / 4f
            )
            canvas.drawRoundRect(trackRect, trackWidth / 2f, trackWidth / 2f, trackPaint)
            trackPaint.alpha = savedTrackAlpha
        }

        // 2. Edge-docked Material 3 thumb handle
        if (thumbVisibility > 0.01f) {
            val slideOffset = (1f - thumbVisibility) * thumbWidth
            val thumbLeft = if (rtl) -slideOffset else width - thumbWidth + slideOffset
            val thumbRight = thumbLeft + thumbWidth
            thumbRect.set(thumbLeft, thumbTop, thumbRight, thumbTop + thumbHeight)

            val innerRadius = thumbHeight / 2f
            val outerRadius = 4f * density
            val radii = if (rtl) {
                floatArrayOf(
                    outerRadius, outerRadius,
                    innerRadius, innerRadius,
                    innerRadius, innerRadius,
                    outerRadius, outerRadius
                )
            } else {
                floatArrayOf(
                    innerRadius, innerRadius,
                    outerRadius, outerRadius,
                    outerRadius, outerRadius,
                    innerRadius, innerRadius
                )
            }

            thumbPath.reset()
            thumbPath.addRoundRect(thumbRect, radii, Path.Direction.CW)

            val fillPaint = if (isDragging) thumbActivePaint else thumbPaint
            val prevFillAlpha = fillPaint.alpha
            val prevStrokeAlpha = thumbStrokePaint.alpha
            fillPaint.alpha = (255 * thumbVisibility).roundToInt()
            thumbStrokePaint.alpha = (110 * thumbVisibility).roundToInt()

            canvas.drawPath(thumbPath, fillPaint)
            if (!isDragging) {
                canvas.drawPath(thumbPath, thumbStrokePaint)
            }

            fillPaint.alpha = prevFillAlpha
            thumbStrokePaint.alpha = prevStrokeAlpha

            // Subtle up/down chevrons inside the handle
            val cx = thumbRect.centerX() + (if (rtl) -1f else 1f) * density
            val chevronHalfW = 4f * density
            val chevronH = 3.2f * density
            val chevronGap = 4.5f * density

            chevronPath.reset()
            // Up chevron
            chevronPath.moveTo(cx - chevronHalfW, thumbCenterY - chevronGap)
            chevronPath.lineTo(cx, thumbCenterY - chevronGap - chevronH)
            chevronPath.lineTo(cx + chevronHalfW, thumbCenterY - chevronGap)
            // Down chevron
            chevronPath.moveTo(cx - chevronHalfW, thumbCenterY + chevronGap)
            chevronPath.lineTo(cx, thumbCenterY + chevronGap + chevronH)
            chevronPath.lineTo(cx + chevronHalfW, thumbCenterY + chevronGap)

            val iconPaint = if (isDragging) chevronActivePaint else chevronPaint
            val prevIconAlpha = iconPaint.alpha
            iconPaint.alpha = (255 * thumbVisibility).roundToInt()
            canvas.drawPath(chevronPath, iconPaint)
            iconPaint.alpha = prevIconAlpha
        }

        // 3. Floating date callout bubble next to thumb
        val label = currentBubbleText
        if (bubbleVisibility > 0.01f && !label.isNullOrEmpty()) {
            val textWidth = bubbleTextPaint.measureText(label)
            val bubbleW = (textWidth + bubblePaddingH * 2f).coerceAtLeast(72f * density)
            val bubbleTop = (thumbCenterY - bubbleHeight / 2f)
                .coerceIn(thumbMarginTop, (height - thumbMarginBottom - bubbleHeight).coerceAtLeast(thumbMarginTop))

            val bubbleLeft = if (rtl) {
                thumbWidth + bubbleMarginToThumb
            } else {
                width - thumbWidth - bubbleMarginToThumb - bubbleW
            }
            bubbleRect.set(bubbleLeft, bubbleTop, bubbleLeft + bubbleW, bubbleTop + bubbleHeight)

            val prevBubbleAlpha = bubblePaint.alpha
            val prevTextAlpha = bubbleTextPaint.alpha
            bubblePaint.alpha = (255 * bubbleVisibility).roundToInt()
            bubbleTextPaint.alpha = (255 * bubbleVisibility).roundToInt()

            canvas.drawRoundRect(bubbleRect, bubbleCornerRadius, bubbleCornerRadius, bubblePaint)

            val fontMetrics = bubbleTextPaint.fontMetrics
            val textBaseline = bubbleRect.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
            canvas.drawText(label, bubbleRect.centerX(), textBaseline, bubbleTextPaint)

            bubblePaint.alpha = prevBubbleAlpha
            bubbleTextPaint.alpha = prevTextAlpha
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(autoHideRunnable)
        thumbAnimator?.cancel()
        bubbleAnimator?.cancel()
        recyclerView?.removeOnScrollListener(scrollListener)
    }

    companion object {
        private const val MIN_ITEMS_FOR_FAST_SCROLL = 6
        private const val AUTO_HIDE_DELAY_MS = 1800L
    }
}
