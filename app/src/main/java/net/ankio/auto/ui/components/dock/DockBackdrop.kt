package net.ankio.auto.ui.components.dock

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.graphics.withScale
import kotlin.math.min
import kotlin.math.roundToInt

/** Record the page once. The Dock is a sibling, so it can never sample its own reflection. */
class DockScene(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    internal val page = if (Build.VERSION.SDK_INT >= 31) RenderNode("Page content") else null

    override fun dispatchDraw(canvas: Canvas) {
        val node = page
        if (node == null || !canvas.isHardwareAccelerated || width == 0 || height == 0) {
            super.dispatchDraw(canvas)
            return
        }
        node.setPosition(0, 0, width, height)
        val recording = node.beginRecording()
        try {
            super.dispatchDraw(recording)
        } finally {
            node.endRecording()
        }
        canvas.drawRenderNode(node)
    }

    override fun onDetachedFromWindow() {
        page?.discardDisplayList()
        super.onDetachedFromWindow()
    }
}

/** A small, retained GPU layer. Geometry changes re-record it; scrolling only updates child nodes. */
@RequiresApi(31)
internal class DockBackdrop(private val density: Float) {
    private val texture = RenderNode("Dock glass")
    private val scale = min(1f, 1.15f / density)
    private val bleed = (12 * density * scale).roundToInt()
    private var source: RenderNode? = null
    private var lastX = -1
    private var lastY = -1

    fun position(page: RenderNode, x: Int, y: Int, width: Int, height: Int, surface: Int) {
        if (width <= 0 || height <= 0) return
        val w = (width * scale).roundToInt() + 2 * bleed
        val h = (height * scale).roundToInt() + 2 * bleed
        val resize = texture.setPosition(0, 0, w, h)
        if (resize) {
            val radius = 7.5f * scale * density
            val blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            val effect = if (Build.VERSION.SDK_INT >= 33) {
                // A driver that rejects the shader still gets native blur and the drawn rim.
                runCatching { refract(w, h, blur) }.getOrDefault(blur)
            } else blur
            texture.setRenderEffect(effect)
        }
        if (!resize && page === source && x == lastX && y == lastY && texture.hasDisplayList()) return
        source = page
        lastX = x
        lastY = y
        val canvas = texture.beginRecording()
        try {
            canvas.drawColor(surface)
            canvas.translate(bleed - x * scale, bleed - y * scale)
            canvas.scale(scale, scale)
            canvas.drawRenderNode(page)
        } finally {
            texture.endRecording()
        }
    }

    fun draw(canvas: Canvas) {
        if (!texture.hasDisplayList()) return
        canvas.withScale(1f / scale, 1f / scale) {
            translate(-bleed.toFloat(), -bleed.toFloat())
            drawRenderNode(texture)
        }
    }

    fun release() {
        texture.discardDisplayList()
        source = null
    }

    @RequiresApi(33)
    private fun refract(width: Int, height: Int, blur: RenderEffect): RenderEffect {
        val shader = RuntimeShader(REFRACTION)
        shader.setFloatUniform("center", width / 2f, height / 2f)
        shader.setFloatUniform("radius", height / 2f - bleed)
        return RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader, "scene"), blur
        )
    }

    private companion object {
        // Distance to the nearest point on the capsule's medial axis gives its edge normal.
        // The middle stays undistorted; the outer band bends light and catches a diagonal glint.
        const val REFRACTION = """
            uniform shader scene;
            uniform float2 center;
            uniform float radius;

            half4 main(float2 p) {
                float2 q = p - center;
                float limit = max(center.x - center.y, 0.0);
                q.x -= clamp(q.x, -limit, limit);
                float d = length(q);
                float2 n = q / max(d, 0.01);
                float edge = smoothstep(0.57, 1.0, d / radius);
                float2 shift = n * (radius * 0.36 * edge * edge);
                half4 color = scene.eval(p - shift);
                float glint = dot(n, float2(-0.48, -0.877));
                color.rgb += half3(0.14 * edge * pow(abs(glint), 5.0));
                return color;
            }
        """
    }
}
