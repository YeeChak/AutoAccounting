package net.ankio.auto.ui.utils

/** A null filter value (e.g. "All") is an option, distinct from a missing row. */
internal class ChoiceMenu<T>(options: Map<String, T>) {
    data class Item<T>(val label: String, val value: T)

    val rows = options.map { Item(it.key, it.value) }
    var checkedIndex = -1
        private set

    fun select(value: T) {
        checkedIndex = rows.indexOfFirst { it.value == value }
    }

    fun choose(position: Int): Item<T>? = rows.getOrNull(position)?.also {
        if (checkedIndex >= 0) checkedIndex = position
    }
}

/** Coordinates in the visible window. The popup is aligned to the anchor's start edge. */
internal data class MenuBounds(val width: Int, val offset: Int) {
    companion object {
        fun fit(
            width: Int, start: Int, end: Int, anchorLeft: Int, anchorWidth: Int,
            inset: Int, rtl: Boolean
        ): MenuBounds {
            val space = (end - start).coerceAtLeast(1)
            val margin = inset.coerceIn(0, (space - 1) / 2)
            val actualWidth = width.coerceIn(1, space - 2 * margin)
            val left = if (rtl) anchorLeft + anchorWidth - actualWidth else anchorLeft
            val desired = left.coerceIn(start + margin, start + space - margin - actualWidth)
            return MenuBounds(actualWidth, desired - left)
        }
    }
}
