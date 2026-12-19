package net.ankio.auto.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.LinearLayout
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.recyclerview.widget.RecyclerView
import net.ankio.auto.R

/** Apply row layouts without replacing the widget layout, click handlers or preference store. */
internal fun PreferenceGroup.styleRows() {
    for (i in 0 until preferenceCount) {
        val item = getPreference(i)
        if (item is PreferenceCategory) {
            item.layoutResource = R.layout.aa_preference_header
            item.styleRows()
        } else {
            item.layoutResource = R.layout.aa_preference_row
        }
    }
}

/** One flat fill per visible group. Category headers are FrameLayouts, rows are LinearLayouts. */
internal class PreferenceGroups(context: Context) : RecyclerView.ItemDecoration() {
    private val density = context.resources.displayMetrics.density
    private val radius = 20f * density
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.aa_surface) }
    private val line = Paint().apply {
        color = context.getColor(R.color.aa_line)
        strokeWidth = density.coerceAtLeast(1f) * 0.65f
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val start = parent.paddingLeft.toFloat()
        val end = (parent.width - parent.paddingRight).toFloat()
        val count = parent.childCount
        var index = 0
        while (index < count) {
            val child = parent.getChildAt(index)
            if (child !is LinearLayout) {
                index++
                continue
            }
            val first = index
            while (index + 1 < count && parent.getChildAt(index + 1) is LinearLayout) index++
            val top = child.top.toFloat()
            val bottom = parent.getChildAt(index).bottom.toFloat()
            canvas.drawRoundRect(start, top, end, bottom, radius, radius, panel)
            for (row in first until index) {
                val y = parent.getChildAt(row).bottom.toFloat()
                canvas.drawLine(start + 16 * density, y, end - 16 * density, y, line)
            }
            index++
        }
    }
}
