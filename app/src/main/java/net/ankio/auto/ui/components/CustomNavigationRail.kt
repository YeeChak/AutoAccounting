package net.ankio.auto.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import net.ankio.auto.databinding.CustomNavigationRailItemBinding
import net.ankio.auto.ui.models.RailMenuItem

/** 横向应用选择条，只创建可见区域需要的按钮。 */
class CustomNavigationRail @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {
    init {
        layoutManager = LinearLayoutManager(context, HORIZONTAL, false)
        itemAnimator = null
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN &&
            (canScrollHorizontally(-1) || canScrollHorizontally(1))) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.onInterceptTouchEvent(event)
    }

    internal fun showApps(items: List<RailMenuItem>, current: String, onSelect: (String) -> Unit) {
        val index = items.indexOfFirst { it.packageName == current }.coerceAtLeast(0)
        adapter = Apps(items, index, onSelect)
        if (items.isNotEmpty()) {
            scrollToPosition(index)
            onSelect(items[index].packageName)
        }
    }

    private class Button(val row: CustomNavigationRailItemBinding) : ViewHolder(row.root)

    private inner class Apps(
        val items: List<RailMenuItem>,
        var selected: Int,
        val onSelect: (String) -> Unit,
    ) : Adapter<Button>() {
        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Button {
            val row = CustomNavigationRailItemBinding.inflate(LayoutInflater.from(context), parent, false)
            val holder = Button(row)
            row.root.setOnClickListener {
                val index = holder.bindingAdapterPosition
                if (index == NO_POSITION || index == selected) return@setOnClickListener
                val previous = selected
                selected = index
                notifyItemChanged(previous)
                notifyItemChanged(index)
                smoothScrollToPosition(index)
                onSelect(items[index].packageName)
            }
            return holder
        }

        override fun onBindViewHolder(holder: Button, position: Int) {
            val app = items[position]
            holder.row.iconView.setImageDrawable(app.icon)
            holder.row.textView.text = app.name
            holder.row.root.isSelected = position == selected
        }
    }
}
