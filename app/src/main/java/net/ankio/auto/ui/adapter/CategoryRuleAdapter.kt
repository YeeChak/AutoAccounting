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


package net.ankio.auto.ui.adapter

import android.view.View
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterRuleBinding
import net.ankio.auto.http.api.CategoryRuleAPI
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.dialog.BottomSheetDialogBuilder
import net.ankio.auto.ui.theme.DynamicColors
import org.ezbook.server.db.model.CategoryRuleModel

/** Keep a private row pool because the listeners belong to this adapter. */
class CategoryRuleAdapter(
    val activity: FragmentActivity,
    val onClickEdit: (CategoryRuleModel, Int) -> Unit = { _, _ -> }
) : BaseAdapter<AdapterRuleBinding, CategoryRuleModel>(prepareFirstRows = true) {

    /**
     * 批量选择模式标志
     */
    var isSelectionMode = false
        set(value) {
            field = value
            if (!value) {
                selectedIds.clear()
            }
            notifySelectionStateChanged()
        }

    /**
     * 选中的规则ID集合
     */
    val selectedIds = mutableSetOf<Long>()

    /**
     * 选择状态变化回调
     */
    var onSelectionChanged: ((Int) -> Unit)? = null


    override fun onInitViewHolder(holder: BaseViewHolder<AdapterRuleBinding, CategoryRuleModel>) {
        val binding = holder.binding

        // 设置卡片背景色
        binding.groupCard.setCardBackgroundColor(DynamicColors.SurfaceColor1)

        // 卡片点击事件：批量模式下用于选择，普通模式无操作
        binding.groupCard.setOnClickListener {
            if (isSelectionMode) {
                val item = holder.item ?: return@setOnClickListener
                toggleSelection(item.id)
                updateSelectionUI(binding, item.id)
            }
        }

        // 编辑规则点击事件
        binding.editRule.setOnClickListener {
            if (!isSelectionMode) {
                val item = holder.item!!
                val position = indexOf(item)
                onClickEdit(item, position)
            }
        }

        // 删除规则点击事件 - 恢复原有的删除功能
        binding.deleteData.setOnClickListener {
            if (!isSelectionMode) {
                val item = holder.item!!

                BaseSheetDialog.create<BottomSheetDialogBuilder>(activity)
                    .setTitle(activity.getString(R.string.delete_data))
                    .setMessage(activity.getString(R.string.delete_msg))
                    .setPositiveButton(activity.getString(R.string.sure_msg)) { _, _ ->
                        launchInAdapter {
                            withContext(Dispatchers.IO) {
                                CategoryRuleAPI.remove(item.id)
                            }
                            removeItem(item)
                        }
                    }
                    .setNegativeButton(activity.getString(R.string.cancel_msg)) { _, _ -> }
                    .show()
            }
        }

        // 复选框点击事件
        binding.selectionCheckbox.setOnClickListener {
            val item = holder.item ?: return@setOnClickListener
            toggleSelection(item.id)
        }
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterRuleBinding, CategoryRuleModel>,
        data: CategoryRuleModel,
        position: Int
    ) {
        val binding = holder.binding

        // 显示自动创建标识
        binding.autoCreate.visibility = if (data.creator == "user") {
            View.GONE
        } else {
            View.VISIBLE
        }

        // 批量选择模式UI控制
        if (isSelectionMode) {
            binding.selectionCheckbox.visibility = View.VISIBLE
            binding.selectionCheckbox.isChecked = selectedIds.contains(data.id)
            binding.editRule.visibility = View.GONE
            binding.deleteData.visibility = View.GONE
            // 选中状态的背景高亮
            binding.groupCard.alpha = if (selectedIds.contains(data.id)) 0.85f else 1.0f
        } else {
            binding.selectionCheckbox.visibility = View.GONE
            binding.editRule.visibility = View.VISIBLE
            binding.deleteData.visibility = View.VISIBLE
            binding.groupCard.alpha = 1.0f
        }

        // The editor builds a view for each character. A read-only row needs one text layout.
        with(binding.rulePreview) {
            if (tag == data.element) return
            val preview = CategoryRulePreview.parse(data.element)
            val highlight = DynamicColors.Primary
            text = if (preview == null) context.getString(R.string.unknown) else buildSpannedString {
                append(context.getString(R.string.if_condition_true))
                for (condition in preview.conditions) {
                    when (condition.join) {
                        CategoryRulePreview.Join.AND -> append(context.getString(R.string.and))
                        CategoryRulePreview.Join.OR -> append(context.getString(R.string.or))
                        null -> Unit
                    }
                    color(highlight) { append(" ").append(condition.text).append(" ") }
                }
                append(context.getString(R.string.condition_result_book))
                color(highlight) { append(" ").append(preview.book) }
                append(context.getString(R.string.condition_result_category))
                color(highlight) { append(" ").append(preview.category) }
                append(context.getString(R.string.condition_result_remark))
                color(highlight) {
                    append(" ").append(preview.remark.ifEmpty { context.getString(R.string.remark_empty) })
                }
            }
            tag = data.element
        }
    }

    override fun areItemsSame(oldItem: CategoryRuleModel, newItem: CategoryRuleModel): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsSame(oldItem: CategoryRuleModel, newItem: CategoryRuleModel): Boolean {
        return oldItem == newItem
    }

    /**
     * 切换选中状态
     */
    private fun toggleSelection(id: Long) {
        if (selectedIds.contains(id)) {
            selectedIds.remove(id)
        } else {
            selectedIds.add(id)
        }
        onSelectionChanged?.invoke(selectedIds.size)
    }

    /**
     * 更新选中状态UI
     */
    private fun updateSelectionUI(binding: AdapterRuleBinding, id: Long) {
        binding.selectionCheckbox.isChecked = selectedIds.contains(id)
        binding.groupCard.alpha = if (selectedIds.contains(id)) 0.85f else 1.0f
    }

    /**
     * 全选/取消全选
     */
    fun toggleSelectAll() {
        if (selectedIds.size == itemCount) {
            selectedIds.clear()
        } else {
            selectedIds.clear()
            selectedIds.addAll(getItems().map { it.id })
        }
        notifySelectionStateChanged()
        onSelectionChanged?.invoke(selectedIds.size)
    }

    private fun notifySelectionStateChanged() {
        if (itemCount > 0) {
            notifyItemRangeChanged(0, itemCount)
        }
    }

    /**
     * 移除选中的项目
     */
    fun removeSelectedItems() {
        val itemsToRemove = getItems().filter { selectedIds.contains(it.id) }
        itemsToRemove.forEach { removeItem(it) }
        selectedIds.clear()
        onSelectionChanged?.invoke(0)
    }
}

