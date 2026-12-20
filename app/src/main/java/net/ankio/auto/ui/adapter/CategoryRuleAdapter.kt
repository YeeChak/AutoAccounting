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
import androidx.core.view.isVisible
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
            updateSelectionUI(binding, item.id)
        }
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterRuleBinding, CategoryRuleModel>,
        data: CategoryRuleModel,
        position: Int
    ) {
        val binding = holder.binding
        binding.autoCreate.isVisible = data.creator != "user"
        binding.categoryMark.isVisible = !isSelectionMode
        binding.selectionCheckbox.isVisible = isSelectionMode
        binding.editRule.isVisible = !isSelectionMode
        binding.deleteData.isVisible = !isSelectionMode
        updateSelectionUI(binding, data.id)

        if (binding.rulePreview.tag == data.element) return
        val context = binding.root.context
        val preview = CategoryRulePreview.parse(data.element)
        val category = preview?.category?.takeIf { it.isNotBlank() } ?: context.getString(R.string.unknown)
        binding.ruleCategory.text = category
        binding.ruleBook.text = preview?.book
        binding.ruleBook.isVisible = !preview?.book.isNullOrBlank()
        binding.editRule.contentDescription = context.getString(R.string.rule_action_edit, category)
        binding.deleteData.contentDescription = context.getString(R.string.rule_action_remove, category)
        binding.selectionCheckbox.contentDescription = context.getString(R.string.rule_choose_category, category)
        binding.ruleNote.isVisible = !preview?.remark.isNullOrBlank()
        if (binding.ruleNote.isVisible) {
            binding.ruleNote.text = context.getString(R.string.rule_note, preview?.remark)
        }
        binding.rulePreview.isVisible = preview != null
        binding.rulePreview.text = when {
            preview == null -> null
            preview.conditions.isEmpty() -> context.getString(R.string.rule_conditions_any)
            else -> buildSpannedString {
                val operator = context.getColor(R.color.aa_accent)
                color(operator) { append(context.getString(R.string.rule_match_prefix)) }
                for ((index, condition) in preview.conditions.withIndex()) {
                    val join = when (condition.join) {
                        CategoryRulePreview.Join.AND -> R.string.and
                        CategoryRulePreview.Join.OR -> R.string.or
                        null -> null
                    }
                    if (index > 0 && join != null) color(operator) { append(" ").append(context.getString(join)) }
                    append(" ").append(condition.text)
                }
            }
        }
        binding.rulePreview.tag = data.element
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
        val selected = isSelectionMode && selectedIds.contains(id)
        binding.selectionCheckbox.isChecked = selected
        binding.groupCard.setCardBackgroundColor(binding.root.context.getColor(
            if (selected) R.color.aa_tint else R.color.aa_surface
        ))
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

