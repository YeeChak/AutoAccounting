package net.ankio.auto.ui.components.dock

import kotlin.math.roundToInt

/** Positions in screen order, independent of the menu's logical direction. */
internal class DockTrack(private val count: Int, var rtl: Boolean) {
    init { require(count > 0) }

    fun position(index: Int): Float = mirror(index.coerceIn(0, count - 1)).toFloat()

    fun at(x: Float, left: Float, width: Float): Float =
        ((x - left) * count / width.coerceAtLeast(1f) - 0.5f).coerceIn(0f, count - 1f)

    fun nearest(position: Float): Int = mirror(position.roundToInt().coerceIn(0, count - 1))

    private fun mirror(index: Int) = if (rtl) count - 1 - index else index
}
