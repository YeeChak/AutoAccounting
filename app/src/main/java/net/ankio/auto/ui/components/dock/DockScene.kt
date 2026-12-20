package net.ankio.auto.ui.components.dock

import android.content.Context
import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import android.util.AttributeSet
import android.widget.FrameLayout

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
