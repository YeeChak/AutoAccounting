package net.ankio.auto.ui.components.dock

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.get
import androidx.core.view.size
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import kotlin.math.min
import com.google.android.material.R as MaterialR

/** Keep Material's menu, keyboard and accessibility handling. Only a horizontal drag takes over. */
class LiquidDock(context: Context, attrs: AttributeSet?) : BottomNavigationView(context, attrs) {
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val surface = MaterialColors.getColor(this, MaterialR.attr.colorSurface)
    private val dark = ColorUtils.calculateLuminance(surface) < 0.45
    private val glass = DockGlass(density, surface, if (dark) 0xFFAACFFF.toInt() else 0xFF1554C4.toInt())
    private val track = DockTrack(menu.size, false)
    private var trackLeft = 0f
    private var trackWidth = 0f
    private var focus = 0f
    private var press = 0f
    private var stretch = 0f
    private val glide = OvershootInterpolator(0.72f)
    private var slide: ValueAnimator? = null
    private var squeeze: ValueAnimator? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var ignoreUntilUp = false

    init {
        // The tray handles system insets once, outside the rounded glass.
        ViewCompat.setOnApplyWindowInsetsListener(this, null)
        background = null
        isItemActiveIndicatorEnabled = false
        isItemHorizontalTranslationEnabled = false
        itemRippleColor = null
        val idle = if (dark) 0xFFF3F5FF.toInt() else 0xFF222631.toInt()
        val ink = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(glass.accent, idle)
        )
        itemIconTintList = ink
        itemTextColor = ink
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.height / 2f)
                outline.alpha = 0.78f
            }
        }
        elevation = 8f * density
        outlineAmbientShadowColor = Color.rgb(21, 31, 59)
        outlineSpotShadowColor = Color.rgb(18, 30, 55)
    }

    fun alignBackdrop(scene: DockScene, tray: View) {
        glass.position(scene, left + tray.left - scene.left, top + tray.top - scene.top)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        glass.resize(w, h)
        invalidateOutline()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val items = getChildAt(0)
        trackLeft = items.left.toFloat()
        trackWidth = items.width.toFloat()
        track.rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        if (!dragging && slide?.isRunning != true) focus = selectedPosition()
    }

    private fun selectedPosition(): Float {
        for (i in 0 until menu.size) if (menu[i].isChecked) return track.position(i)
        return track.position(0)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (trackWidth > 0) {
            val slot = trackWidth / menu.size
            glass.draw(canvas, trackLeft + (focus + 0.5f) * slot, slot, press, stretch)
        }
        super.dispatchDraw(canvas)
    }

    /** Match the active host after a tab switch, restoration or Back. */
    fun syncSelection() {
        if (dragging) return
        val target = selectedPosition()
        slide?.cancel()
        glass.reveal = 1f
        stretch = 0f
        val start = focus
        if (!isLaidOut || !isShown || !ValueAnimator.areAnimatorsEnabled() || abs(start - target) < 0.005f) {
            focus = target
            invalidate()
            return
        }
        slide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 235L + (min(3f, abs(target - start)) * 13).toLong()
            interpolator = LinearInterpolator()
            addUpdateListener {
                val fraction = it.animatedFraction
                val t = glide.getInterpolation(fraction)
                // Avoid blurring both full page trees during the fragment crossfade.
                glass.reveal = ((fraction - 0.76f) / 0.24f).coerceIn(0f, 1f)
                focus = start + (target - start) * t
                stretch = (4f * t * (1f - t)).coerceAtLeast(0f)
                invalidate()
            }
            start()
        }
    }

    private fun pressing(active: Boolean) {
        squeeze?.cancel()
        val end = if (active) 1f else 0f
        if (press == end || !ValueAnimator.areAnimatorsEnabled()) {
            press = end
            invalidate()
            return
        }
        squeeze = ValueAnimator.ofFloat(press, end).apply {
            duration = if (active) 95L else 175L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                press = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun cancelChild(event: MotionEvent) {
        val cancel = MotionEvent.obtain(event)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun finishDrag() {
        dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
        pressing(false)
        syncSelection()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (accessibility?.isTouchExplorationEnabled == true || trackWidth <= 0f) {
            return super.dispatchTouchEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            ignoreUntilUp = false
            downX = event.x
            downY = event.y
            pressing(true)
            super.dispatchTouchEvent(event)
            return true
        }
        if (ignoreUntilUp) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) cancelChild(event)
                ignoreUntilUp = true
                finishDrag()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.x - downX) > slop && abs(event.x - downX) > abs(event.y - downY)) {
                    cancelChild(event)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    slide?.cancel()
                    glass.reveal = 1f
                }
                if (dragging) {
                    val next = track.at(event.x, trackLeft, trackWidth)
                    stretch = min(1f, abs(next - focus))
                    focus = next
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    if (event.y in -slop.toFloat()..(height + slop).toFloat()) {
                        val index = track.nearest(track.at(event.x, trackLeft, trackWidth))
                        selectedItemId = menu[index].itemId
                    }
                    finishDrag()
                    return true
                }
                pressing(false)
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        slide?.cancel()
        squeeze?.cancel()
        dragging = false
        press = 0f
        stretch = 0f
        glass.reveal = 1f
        glass.release()
        super.onDetachedFromWindow()
    }
}
