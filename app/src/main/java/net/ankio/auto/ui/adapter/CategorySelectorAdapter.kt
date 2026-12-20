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
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterCategoryListBinding
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.utils.LocalCategoryIcons
import net.ankio.auto.ui.utils.art
import com.bumptech.glide.Glide
import org.ezbook.server.db.model.CategoryModel

/** 普通分类、二级分类和图标库共用单元格。只有实际打开的面板需要创建子列表。 */
class CategorySelectorAdapter : BaseAdapter<AdapterCategoryListBinding, CategoryModel>() {
    private var itemClick: ((CategoryModel, Int, Boolean, View) -> Unit)? = null
    private var childClick: ((CategoryModel, Int) -> Unit)? = null
    private var longClick: ((CategoryModel, Int, View) -> Unit)? = null
    private var selected: CategoryModel? = null
    private var parentName: String? = null
    private var localIcons = LocalCategoryIcons()
    internal var grid: CategoryGrid? = null
    internal var columns = 5

    fun onItemClick(handler: (CategoryModel, Int, Boolean, View) -> Unit) = apply { itemClick = handler }
    fun onItemChildClick(handler: (CategoryModel, Int) -> Unit) = apply { childClick = handler }
    fun onItemLongClick(handler: (CategoryModel, Int, View) -> Unit) = apply { longClick = handler }

    internal fun select(item: CategoryModel?) {
        if (selected === item) return
        val previous = selected
        selected = item
        previous?.let { indexOf(it) }?.takeIf { it >= 0 }?.let { notifyItemChanged(it, true) }
        item?.let { indexOf(it) }?.takeIf { it >= 0 }?.let { notifyItemChanged(it, true) }
    }

    internal fun refreshIcon(item: CategoryModel) {
        val index = indexOf(item)
        if (index >= 0) {
            notifyItemChanged(index)
        } else if (item.isChild()) {
            val panel = getItems().indexOfFirst { it.isPanel() && it.remoteParentId == item.remoteParentId }
            if (panel >= 0) notifyItemChanged(panel, item)
        }
    }

    override fun getItemViewType(position: Int) = if (index(position)?.isPanel() == true) 1 else 0

    override fun onInitViewHolder(holder: BaseViewHolder<AdapterCategoryListBinding, CategoryModel>) {
        val binding = holder.binding
        binding.icon.setOnClickListener {
            val item = holder.item ?: return@setOnClickListener
            val position = holder.bindingAdapterPosition
            if (position == RecyclerView.NO_POSITION) return@setOnClickListener
            if (!item.isAddBtn()) select(item)
            val hasChildren = grid?.childrenOf(item.remoteId)?.isNotEmpty() == true
            itemClick?.invoke(item, position, hasChildren, binding.categoryIconMore.getIconView())
        }
        if (longClick != null) binding.icon.setOnLongClickListener {
            val item = holder.item ?: return@setOnLongClickListener false
            val position = holder.bindingAdapterPosition
            if (item.isAddBtn() || position == RecyclerView.NO_POSITION) return@setOnLongClickListener false
            longClick?.invoke(item, position, it)
            true
        }
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterCategoryListBinding, CategoryModel>,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isEmpty() || holder.item !== index(position)) {
            super.onBindViewHolder(holder, position, payloads)
        } else if (holder.item?.isPanel() == true) {
            val children = holder.binding.root.findViewById<RecyclerView>(R.id.category_children)
            val child = children?.adapter as? CategorySelectorAdapter ?: return
            payloads.filterIsInstance<CategoryModel>().forEach(child::refreshIcon)
        } else {
            holder.item?.let { updateSelection(holder.binding, it) }
        }
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterCategoryListBinding, CategoryModel>,
        data: CategoryModel,
        position: Int
    ) {
        val binding = holder.binding
        if (data.isPanel()) {
            binding.icon.isVisible = false
            bindPanel(binding, data)
            return
        }
        binding.itemText.text = data.name
        val icon = binding.categoryIconMore
        if (data.isAddBtn()) {
            icon.getIconView().apply {
                setTag(R.id.aa_category_request, null)
                Glide.with(this).clear(this)
            }
            icon.bindAdd()
        } else {
            icon.bindIcon(localIcons.art(data, parentName))
        }
        updateSelection(binding, data)
    }

    private fun bindPanel(binding: AdapterCategoryListBinding, panel: CategoryModel) {
        val list = binding.root.findViewById<RecyclerView>(R.id.category_children)
            ?: binding.childPanel.inflate() as RecyclerView
        val adapter = list.adapter as? CategorySelectorAdapter ?: CategorySelectorAdapter().also { child ->
            child.onItemClick { item, index, _, _ -> childClick?.invoke(item, index) }
            if (longClick != null) child.onItemLongClick { item, index, view ->
                longClick?.invoke(item, index, view)
            }
            list.itemAnimator = null
            list.layoutManager = GridLayoutManager(list.context, (columns - 1).coerceAtLeast(2))
            list.adapter = child
        }
        adapter.select(null)
        adapter.localIcons = localIcons
        adapter.parentName = grid?.parents?.firstOrNull { it.remoteId == panel.remoteParentId }?.name
        adapter.replaceItems(grid?.childrenOf(panel.remoteParentId).orEmpty())
    }

    private fun updateSelection(binding: AdapterCategoryListBinding, data: CategoryModel) {
        val active = selected === data
        val context = binding.root.context
        binding.icon.isSelected = active
        binding.icon.isActivated = active
        binding.itemText.setTextColor(context.getColor(if (active) R.color.aa_accent else R.color.aa_ink))
        binding.categoryIconMore.showSelection(active, grid?.childrenOf(data.remoteId)?.isNotEmpty() == true)
    }

    override fun areItemsSame(oldItem: CategoryModel, newItem: CategoryModel): Boolean {
        if (oldItem.isPanel() || newItem.isPanel()) return oldItem.isPanel() && newItem.isPanel()
        return oldItem === newItem || (oldItem.id > 0 && oldItem.id == newItem.id)
    }

    override fun areContentsSame(oldItem: CategoryModel, newItem: CategoryModel) = oldItem === newItem
}

