package net.ankio.auto.ui.theme

import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.withScale
import kotlin.math.min
import kotlin.math.roundToInt

/** A small, retained GPU layer. Geometry changes re-record it; scrolling only updates child nodes. */
@RequiresApi(31)
internal class GlassBackdrop(private val density: Float, private val cornerPx: Float? = null) {
    private val texture = RenderNode("Glass backdrop")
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
            val radius = (if (cornerPx == null) 7.5f else 11f) * scale * density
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
        val halfWidth = width / 2f - bleed
        val halfHeight = height / 2f - bleed
        val radius = min(halfWidth, min(halfHeight, cornerPx?.times(scale) ?: halfHeight))
        shader.setFloatUniform("radius", radius.coerceAtLeast(0.5f))
        shader.setFloatUniform("straight", halfWidth - radius, halfHeight - radius)
        return RenderEffect.createChainEffect(
            RenderEffect.createRuntimeShaderEffect(shader, "scene"), blur
        )
    }

    private companion object {
        // Clamp to the inner rectangle. For a capsule its height collapses to zero.
        // The middle stays undistorted; the outer band bends light and catches a diagonal glint.
        const val REFRACTION = """
            uniform shader scene;
            uniform float2 center;
            uniform float2 straight;
            uniform float radius;

            half4 main(float2 p) {
                float2 q = p - center;
                q -= clamp(q, -straight, straight);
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
