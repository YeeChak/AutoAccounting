package net.ankio.auto.ui.components.dock

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import kotlin.math.min
import net.ankio.auto.ui.theme.GlassBackdrop

/** All paths and brushes are reused. The label and icon layer is drawn separately at full resolution. */
internal class DockGlass(
    private val density: Float,
    private val surface: Int,
    val accent: Int
) {
    private val dark = ColorUtils.calculateLuminance(surface) < 0.45
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private val outline = Path()
    private val lens = RectF()
    private val lensClip = Path()
    private val backdrop = if (Build.VERSION.SDK_INT >= 31) GlassBackdrop(density) else null
    private var frost: Shader? = null
    private var edge: Shader? = null
    private var selection: Shader? = null
    private var selectionRim: Shader? = null
    private var ready = false
    var reveal = 1f

    private fun white(alpha: Int) = ColorUtils.setAlphaComponent(Color.WHITE, alpha)
    private fun tint(alpha: Int) = ColorUtils.setAlphaComponent(accent, alpha)
    private fun gradient(h: Float, vararg colors: Int) =
        LinearGradient(0f, 0f, 0f, h, colors, null, Shader.TileMode.CLAMP)

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        bounds.set(0f, 0f, w, h)
        outline.rewind()
        outline.addRoundRect(bounds, h / 2f, h / 2f, Path.Direction.CW)
        frost = if (dark) {
            gradient(h, 0xB53D414B.toInt(), 0xA222242D.toInt(), 0xB1282934.toInt())
        } else {
            gradient(h, white(188), white(121), white(126), white(166))
        }
        edge = LinearGradient(
            0f, 0f, w * 0.27f, h,
            intArrayOf(white(245), tint(22), white(208), tint(32), white(245)),
            null, Shader.TileMode.MIRROR
        )
        selection = if (dark) gradient(h, tint(55), tint(68), tint(51), tint(38))
        else gradient(h, tint(43), tint(28), tint(42), tint(57))
        selectionRim = gradient(h, white(242), tint(42), white(102), white(248))
    }

    fun position(scene: DockScene, x: Int, y: Int) {
        val page = scene.page ?: return
        if (Build.VERSION.SDK_INT >= 31 && !bounds.isEmpty) {
            backdrop?.position(page, x, y, bounds.width().toInt(), bounds.height().toInt(), surface)
            ready = true
        }
    }

    fun draw(canvas: Canvas, center: Float, slot: Float, press: Float, stretch: Float) {
        if (bounds.isEmpty) return
        canvas.withClip(outline) { drawInside(this, center, slot, press, stretch) }
    }

    private fun drawInside(canvas: Canvas, center: Float, slot: Float, press: Float, stretch: Float) {
        val live = ready && reveal > 0f && canvas.isHardwareAccelerated && Build.VERSION.SDK_INT >= 31
        val radius = bounds.height() / 2f
        if (live) {
            backdrop?.draw(canvas)
            if (reveal < 1f) {
                canvas.drawColor(ColorUtils.setAlphaComponent(surface, ((1f - reveal) * 255).toInt()))
            }
        } else {
            canvas.drawColor(ColorUtils.setAlphaComponent(surface, 234))
        }
        paint.style = Paint.Style.FILL
        paint.shader = frost
        canvas.drawRect(bounds, paint)

        val gap = density * (5f - 2.5f * press)
        val half = min(bounds.width() / 2f - gap, slot * (0.49f + 0.055f * press + 0.08f * stretch))
        val cx = center.coerceIn(half + gap, bounds.width() - half - gap)
        lens.set(cx - half, gap, cx + half, bounds.height() - gap)
        val r = lens.height() / 2f
        if (live && press > 0f && reveal == 1f) canvas.withSave {
            lensClip.rewind()
            lensClip.addRoundRect(lens, r, r, Path.Direction.CW)
            canvas.clipPath(lensClip)
            val zoom = 1f + press * 0.30f
            canvas.scale(zoom, zoom, cx, radius)
            backdrop?.draw(canvas)
            canvas.drawRect(bounds, paint)
        }
        paint.shader = selection
        canvas.drawRoundRect(lens, r, r, paint)
        if (press > 0f) {
            paint.shader = null
            paint.color = white((press * 40).toInt())
            canvas.drawRoundRect(lens, r, r, paint)
            paint.color = Color.WHITE
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density * (1.05f + 0.35f * press)
        paint.shader = selectionRim
        canvas.drawRoundRect(lens, r, r, paint)
        paint.strokeWidth = density * 2.6f
        paint.shader = edge
        canvas.drawRoundRect(bounds, radius, radius, paint)
        paint.shader = null
    }

    fun release() {
        if (Build.VERSION.SDK_INT >= 31) backdrop?.release()
        ready = false
    }
}
