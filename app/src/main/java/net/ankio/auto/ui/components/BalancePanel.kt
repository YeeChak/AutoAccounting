package net.ankio.auto.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.widget.LinearLayout
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.withClip
import net.ankio.auto.R
import java.lang.ref.WeakReference

/** A software overlay has no RenderNode outline clip. Keep its artwork inside the same corners. */
class BalancePanel(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private var softwareClip: Path? = null

    init {
        clipToOutline = true
        val layers = background?.mutate() as? LayerDrawable
        val vector = layers?.findDrawableByLayerId(R.id.balance_wave)
        if (vector != null) {
            val artwork = wave(vector).toDrawable(resources).apply { isFilterBitmap = true }
            layers.setDrawableByLayerId(R.id.balance_wave, artwork)
        }
    }

    // Only the decorative paths are shared. Numbers, text, user data and the scalable
    // background stay live. The bitmap is collectible as soon as the last panel goes away.
    private companion object {
        private var cachedWave = WeakReference<Bitmap>(null)

        @Synchronized
        fun wave(vector: Drawable): Bitmap {
            cachedWave.get()?.let { return it }
            return vector.toBitmap(492, 327).also { cachedWave = WeakReference(it) }
        }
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
