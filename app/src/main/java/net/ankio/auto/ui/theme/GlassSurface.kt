package net.ankio.auto.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.view.doOnDetach
import androidx.core.view.doOnPreDraw
import net.ankio.auto.R
import net.ankio.auto.ui.components.dock.DockScene
import kotlin.math.roundToInt

internal fun Context.allowsGlassMotion() = ValueAnimator.areAnimatorsEnabled() &&
    getSystemService(PowerManager::class.java)?.isPowerSaveMode != true

/** A thin specular rim over a diffuse surface. Sheets never sample the window underneath. */
internal class GlassSurface(
    context: Context,
    private val menu: Boolean = false,
    private val roundBottom: Boolean = true,
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val corner = context.resources.getDimension(
        if (menu) R.dimen.aa_menu_radius else R.dimen.aa_sheet_radius
    )
    private val surface = context.getColor(R.color.aa_surface)
    private val high = context.getColor(R.color.aa_surface_high)
    private val dark = ColorUtils.calculateLuminance(surface) < 0.45
    private val frost = if (dark) 208 else 193
    private val shape = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private var backdrop: GlassBackdrop? = null

    override fun getPadding(padding: Rect): Boolean {
        val pad = if (menu) (6 * density).roundToInt() else 0
        padding.set(pad, pad, pad, pad)
        return menu
    }

    override fun getOutline(outline: Outline) {
        if (roundBottom) outline.setRoundRect(bounds, corner) else outline.setRect(bounds)
    }

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val rect = RectF(bounds)
        rect.inset(density / 2f, density / 2f)
        shape.rewind()
        val bottom = if (roundBottom) corner else 0f
        shape.addRoundRect(rect, floatArrayOf(corner, corner, corner, corner, bottom, bottom, bottom, bottom), Path.Direction.CW)
        val top = if (menu) high else surface
        val base = ColorUtils.blendARGB(surface, if (dark) Color.BLACK else 0xffc9d8f5.toInt(), if (menu) 0.13f else 0.045f)
        fill.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            top, base, Shader.TileMode.CLAMP
        )
        val light = if (dark) 0x60ffffff else Color.WHITE
        val edge = if (dark) 0x10ffffff else 0x18141d30
        rim.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(light, edge, light), null, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated) {
            backdrop?.let { layer -> canvas.withClip(shape) { layer.draw(this) } }
        }
        canvas.drawPath(shape, fill)
        canvas.drawPath(shape, rim)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = if (backdrop == null) alpha else alpha * frost / 255
        rim.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha() = rim.alpha

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        rim.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    /** Wait for the popup window to choose above/below and constrain itself to the screen. */
    fun revealFrom(anchor: View) {
        val panel = callback as? View ?: return
        if (!anchor.context.allowsGlassMotion()) return
        panel.doOnPreDraw {
            if (!anchor.isAttachedToWindow) return@doOnPreDraw
            val popup = IntArray(2).also(panel::getLocationOnScreen)
            val origin = IntArray(2).also(anchor::getLocationOnScreen)
            if (Build.VERSION.SDK_INT >= 31 && panel.isHardwareAccelerated) {
                bindBackdrop(panel, anchor, popup)
            }
            panel.pivotX = (origin[0] + anchor.width / 2f - popup[0]).coerceIn(0f, panel.width.toFloat())
            panel.pivotY = if (popup[1] >= origin[1]) 0f else panel.height.toFloat()
            panel.scaleX = 0.88f
            panel.scaleY = 0.84f
            panel.alpha = 0.48f
            panel.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(165L).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    @RequiresApi(31)
    private fun bindBackdrop(panel: View, anchor: View, popup: IntArray) {
        // Reuse the activity's render node. In a floating editor only record our own
        // decorative header, never the application behind the editor or its text fields.
        val source = generateSequence(anchor) { it.parent as? View }.firstOrNull {
            it is DockScene || it.id == R.id.amount_surface || it.id == R.id.platformCard
        } ?: return
        val node = if (source is DockScene) {
            source.page?.takeIf { it.hasDisplayList() } ?: return
        } else {
            val background = source.background ?: return
            RenderNode("Menu header").apply {
                setPosition(0, 0, source.width, source.height)
                val recording = beginRecording()
                try {
                    background.draw(recording)
                } finally {
                    endRecording()
                }
            }
        }
        val offset = IntArray(2).also(source::getLocationOnScreen)
        backdrop = GlassBackdrop(density, corner).apply {
            position(node, popup[0] - offset[0], popup[1] - offset[1], panel.width, panel.height, surface)
        }
        fill.alpha = alpha * frost / 255
        invalidateSelf()
        panel.doOnDetach {
            backdrop?.release()
            backdrop = null
        }
    }
}
