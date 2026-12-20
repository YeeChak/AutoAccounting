package net.ankio.auto.ui.dialog

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterCategoryListBinding
import net.ankio.auto.databinding.DialogCategoryIconBinding
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.utils.CategoryArt
import net.ankio.auto.ui.utils.CategoryIcon
import net.ankio.auto.ui.utils.LocalCategoryIcons
import net.ankio.auto.ui.utils.ToastUtils
import org.ezbook.server.db.model.CategoryModel

/** Only changes this device's presentation. No edit or metadata sync request. */
internal class CategoryIconDialog(context: Context) : BaseSheetDialog<DialogCategoryIconBinding>(context) {
    override val contentPaddingRes = R.dimen.padding

    fun setCategory(item: CategoryModel, parent: String?, changed: () -> Unit) = apply {
        val local = LocalCategoryIcons()
        val saved = local.choice(item)
        val active = saved ?: if (item.icon.isNullOrBlank()) CategoryIcon.forName(item.name, parent) else null

        fun choose(icon: CategoryIcon?) {
            if (icon != saved) {
                if (!local.save(item, icon)) {
                    ToastUtils.error(context.getString(R.string.save_failed))
                    return
                }
                changed()
            }
            dismiss()
        }

        binding.pickerHeader.apply {
            pickerTitle.maxLines = 2
            pickerTitle.ellipsize = android.text.TextUtils.TruncateAt.END
            pickerTitle.text = context.getString(R.string.aa_category_icon_title, item.name.orEmpty())
            pickerClose.setOnClickListener { dismiss() }
        }
        binding.resetIcon.apply {
            isVisible = saved != null
            setOnClickListener { choose(null) }
        }
        val grid = binding.icons
        val config = grid.resources.configuration
        val cell = 56f * config.fontScale.coerceAtLeast(1f)
        val columns = ((config.screenWidthDp - 72) / cell).toInt().coerceIn(2, 6)
        grid.layoutManager = GridLayoutManager(context, columns)
        grid.adapter = CategoryIconAdapter(active, ::choose)
        grid.itemAnimator = null
        if (saved != null) grid.scrollToPosition(saved.ordinal)
    }
}

internal class CategoryIconAdapter(
    private val active: CategoryIcon?,
    private val choose: (CategoryIcon) -> Unit,
) : RecyclerView.Adapter<CategoryIconAdapter.Holder>() {
    class Holder(val binding: AdapterCategoryListBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemCount() = CategoryIcon.entries.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(AdapterCategoryListBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.binding) {
        val symbol = CategoryIcon.entries[position]
        val selected = symbol == active
        itemText.setText(symbol.label)
        categoryIconMore.bindIcon(CategoryArt(symbol))
        categoryIconMore.showSelection(selected, false)
        icon.isSelected = selected
        icon.isActivated = selected
        icon.setOnClickListener { choose(symbol) }
    }
}
