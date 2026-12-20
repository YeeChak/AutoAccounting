package net.ankio.auto.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.google.android.material.button.MaterialButton
import net.ankio.auto.ui.theme.allowsGlassMotion

/** 保留 MaterialButton 的焦点、键盘和读屏行为。只响应真实按压，不在布局或滚动时启动动画。 */
class GlassButton(context: Context, attrs: AttributeSet?) : MaterialButton(context, attrs) {
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private val rim = RectF()
    private var reacting = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val half = edge.strokeWidth / 2f
        rim.set(half, insetTop + half, w - half, h - insetBottom - half)
        if (!rim.isEmpty) {
            edge.shader = LinearGradient(
                w * 0.25f, rim.top, w * 0.75f, rim.bottom,
                HIGHLIGHTS, null, Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (rim.isEmpty || !isEnabled) return
        val radius = minOf(cornerRadius.toFloat(), rim.height() / 2f)
        canvas.drawRoundRect(rim, radius, radius, edge)
    }

    override fun setPressed(pressed: Boolean) {
        val changed = pressed != isPressed
        super.setPressed(pressed)
        if (!changed || !isAttachedToWindow || !isLaidOut) return
        if (pressed) {
            if (!isEnabled || !context.allowsGlassMotion()) return
            reacting = true
            animate().scaleX(0.976f).scaleY(0.952f).setDuration(78L).setInterpolator(PRESS).start()
        } else if (reacting) {
            reacting = false
            animate().scaleX(1f).scaleY(1f).setDuration(175L).setInterpolator(RELEASE).start()
        }
    }

    override fun onDetachedFromWindow() {
        if (reacting || scaleX != 1f || scaleY != 1f) {
            animate().cancel()
            scaleX = 1f
            scaleY = 1f
            reacting = false
        }
        super.onDetachedFromWindow()
    }

    private companion object {
        val HIGHLIGHTS = intArrayOf(0x55ffffff, 0x06ffffff, 0x12132961, 0x3bffffff)
        val PRESS = DecelerateInterpolator()
        val RELEASE = OvershootInterpolator(0.8f)
    }
}
