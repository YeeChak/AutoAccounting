/*
 * Copyright (C) 2023 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package net.ankio.auto.ui.utils

import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.ListPopupWindow
import android.widget.ListView
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import net.ankio.auto.R
import net.ankio.auto.databinding.ListPopupWindowItemBinding
import net.ankio.auto.ui.theme.GlassSurface
import net.ankio.auto.ui.theme.TileTone
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class MenuSymbol(
    @param:DrawableRes val icon: Int,
    val tone: TileTone = TileTone.Blue,
    val destructive: Boolean = false,
)

/** One anchored, single-tap menu for filters, receipt types and contextual commands. */
class ListPopupUtilsGeneric<T> private constructor(private val context: Context) {
    private var anchor: View? = null
    private var choices = ChoiceMenu<T>(emptyMap())
    private var selection: ((ChoiceMenu<T>) -> Unit)? = null
    private var onClick: ((Int, String, T) -> Unit)? = null
    private var onDismiss: (() -> Unit)? = null
    private var symbol: ((T) -> MenuSymbol?)? = null
    private var minWidth = 0
    private var height = ListPopupWindow.WRAP_CONTENT
    private var modal = true
    private var visibleMenu: ListPopupWindow? = null

    companion object {
        fun <T> create(context: Context) = ListPopupUtilsGeneric<T>(context)
    }

    fun setAnchor(view: View) = apply { anchor = view }
    fun setList(list: Map<String, T>) = apply { choices = ChoiceMenu(list) }
    fun setSelectedValue(value: T) = apply { selection = { it.select(value) } }
    fun setOnItemClick(listener: (Int, String, T) -> Unit) = apply { onClick = listener }
    fun setOnDismiss(listener: () -> Unit) = apply { onDismiss = listener }
    internal fun setSymbol(provider: (T) -> MenuSymbol?) = apply { symbol = provider }
    fun setHeight(value: Int) = apply { height = value }
    fun setModal(value: Boolean) = apply { modal = value }
    fun setMinWidth(value: Int) = apply { minWidth = value }

    fun show() = apply {
        val host = requireNotNull(anchor)
        val click = requireNotNull(onClick)
        val items = choices
        if (!host.isAttachedToWindow || !host.isShown || items.rows.isEmpty()) return@apply
        if (host.getTag(R.id.aa_choice_popup) != null || visibleMenu?.isShowing == true) return@apply
        selection?.invoke(items)
        val bounds = bounds(host, items)
        val material = GlassSurface(context, menu = true)
        val popup = ListPopupWindow(context, null, 0, R.style.AaPopup)
        val detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = popup.dismiss()
        }
        fun release() {
            host.removeOnAttachStateChangeListener(detach)
            if (host.getTag(R.id.aa_choice_popup) === popup) host.setTag(R.id.aa_choice_popup, null)
            if (visibleMenu === popup) visibleMenu = null
        }
        popup.apply {
            anchorView = host
            setDropDownGravity(Gravity.START)
            width = bounds.width
            horizontalOffset = bounds.offset
            verticalOffset = dp(4)
            height = this@ListPopupUtilsGeneric.height
            isModal = modal
            animationStyle = 0
            setBackgroundDrawable(material)
            setListSelector(context.getDrawable(R.drawable.aa_menu_focus))
            setAdapter(ChoiceAdapter(items, symbol))
            setOnDismissListener {
                release()
                onDismiss?.invoke()
            }
            setOnItemClickListener { _, _, position, _ ->
                val item = items.choose(position) ?: return@setOnItemClickListener
                // Release the anchor before a command opens another menu on that same view.
                dismiss()
                click(position, item.label, item.value)
            }
        }
        visibleMenu = popup
        host.setTag(R.id.aa_choice_popup, popup)
        host.addOnAttachStateChangeListener(detach)
        try {
            popup.show()
            material.revealFrom(host)
        } catch (_: WindowManager.BadTokenException) {
            // An overlay can be closed between the click and the next window transaction.
            release()
            onDismiss?.invoke()
            return@apply
        }
        popup.listView?.apply {
            divider = null
            dividerHeight = 0
            if (items.checkedIndex >= 0) {
                choiceMode = ListView.CHOICE_MODE_SINGLE
                setItemChecked(items.checkedIndex, true)
                setSelection(items.checkedIndex)
            }
        }
    }

    fun dismiss() = apply { visibleMenu?.dismiss() }
    fun toggle() = if (visibleMenu?.isShowing == true) dismiss() else show()

    private fun dp(unit: Int) = (unit * context.resources.displayMetrics.density).roundToInt()

    private fun bounds(host: View, items: ChoiceMenu<T>): MenuBounds {
        val frame = Rect()
        host.getWindowVisibleDisplayFrame(frame)
        val location = IntArray(2)
        host.getLocationOnScreen(location)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = context.resources.getDimension(R.dimen.aa_menu_text)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val textWidth = ceil(items.rows.maxOf { paint.measureText(it.label) }).toInt()
        // Surface + row insets, optional symbol and checkmark, plus glyph overhang.
        val extras = 40 + (if (symbol != null) 44 else 0) + (if (items.checkedIndex >= 0) 34 else 0)
        val target = (textWidth + dp(extras)).coerceIn(dp(if (symbol != null) 204 else 170), dp(360))
        return MenuBounds.fit(
            maxOf(minWidth, target), frame.left, frame.right, location[0], host.width, dp(12),
            host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        )
    }
}

private class ChoiceAdapter<T>(
    private val menu: ChoiceMenu<T>,
    private val symbol: ((T) -> MenuSymbol?)?,
) : BaseAdapter() {
    override fun getCount() = menu.rows.size
    override fun getItem(position: Int) = menu.rows[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = convertView?.tag as? ListPopupWindowItemBinding
            ?: ListPopupWindowItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
                .also { it.root.tag = it }
        val item = getItem(position)
        val mark = symbol?.invoke(item.value)
        val checked = position == menu.checkedIndex
        row.root.isActivated = checked
        ViewCompat.setStateDescription(
            row.root,
            if (checked) parent.context.getString(R.string.aa_selected) else null
        )
        row.label.text = item.label
        row.label.setTextColor(parent.context.getColor(when {
            mark?.destructive == true -> R.color.aa_rose
            checked -> R.color.aa_accent
            else -> R.color.aa_ink
        }))
        row.symbol.isVisible = mark != null
        if (mark != null) {
            row.symbol.setImageResource(mark.icon)
            mark.tone.applyTo(row.symbol)
        }
        row.tick.visibility = when {
            checked -> View.VISIBLE
            menu.checkedIndex >= 0 -> View.INVISIBLE
            else -> View.GONE
        }
        return row.root
    }
}
