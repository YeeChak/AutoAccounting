package net.ankio.auto.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.util.AttributeSet
import android.widget.LinearLayout
import androidx.core.graphics.withClip
import net.ankio.auto.R

/** A software overlay has no RenderNode outline clip. Keep its artwork inside the same corners. */
class BalancePanel(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private var softwareClip: Path? = null

    init {
        clipToOutline = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        softwareClip = null
    }

    override fun draw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) {
            super.draw(canvas)
            return
        }
        val clip = softwareClip ?: Path().apply {
            val radius = resources.getDimension(R.dimen.aa_balance_radius)
            addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, Path.Direction.CW)
            softwareClip = this
        }
        canvas.withClip(clip) { super.draw(canvas) }
    }
}
