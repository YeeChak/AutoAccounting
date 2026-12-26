/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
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

import android.view.MotionEvent
import android.view.View
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.isVisible
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterAssetListBinding
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingSyncManager
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.utils.setAssetIcon
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.db.model.AssetsModel

/**
 * 资产选择器适配器
 * 提供资产列表的显示和交互功能
 *
 * 设计原则：
 * 1. 扁平列表：无分组头，类型直接显示在item上
 * 2. 信息丰富：显示图标、名称、类型、货币
 * 3. 简洁实现：无复杂状态管理
 */
class AssetSelectorAdapter(private val showCategory: Boolean = false) : BaseAdapter<AdapterAssetListBinding, AssetsModel>() {

    internal var currentName = ""
    private val order = LocalAssetOrder()
    private var touchHelper: ItemTouchHelper? = null

    private var groups = emptyMap<Long, AssetGroup>()

    fun showAccounts(all: List<AssetsModel>, types: Collection<org.ezbook.server.constant.AssetsType>?) {
        val sorted = order.load(all)
        if (showCategory) {
            val categories = if (PrefManager.bookApp == EzBookkeepingAdapter.PKG) {
                EzBookkeepingSyncManager.metadata()?.accounts.orEmpty().associate { it.id to it.category }
            } else emptyMap()
            groups = all.associate { asset ->
                val category = EzBookkeepingSyncManager.assetKey(asset)?.let(categories::get)
                asset.id to AssetGroup.resolve(asset.type, category, asset.name)
            }
        }
        replaceItems(sorted.filteredAccounts(types))
    }

    internal fun filterAccounts(all: List<AssetsModel>, types: Collection<org.ezbook.server.constant.AssetsType>?) {
        // 重新应用当前置顶和拖动顺序，不重新加载元数据或覆盖隐藏账户的位置。
        replaceItems(order.sorted(all.filteredAccounts(types)))
    }

    fun isPinned(asset: AssetsModel) = order.pinned(asset)

    fun togglePin(asset: AssetsModel, list: RecyclerView) {
        if (indexOf(asset) < 0) return
        order.toggle(asset)
        replaceItems(order.sorted(getItems()))
        val position = indexOf(asset)
        notifyItemChanged(position)
        list.scrollToPosition(position)
    }

    // 图标选择器也复用此适配器，只有实际账户列表启用拖动。
    fun enableOrdering(list: RecyclerView) {
        val swipe = if (onDeleteClick != null) ItemTouchHelper.LEFT else 0
        val callback = object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, swipe) {
            private var moved = false

            override fun isLongPressDragEnabled() = false

            override fun onMove(
                recyclerView: RecyclerView, source: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder,
            ): Boolean {
                val from = source.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from !in 0 until size() || to !in 0 until size() || from == to) return false
                val items = getItems()
                if (isPinned(items[from]) != isPinned(items[to])) return false
                if (!swapItems(from, to)) return false
                moved = true
                return true
            }

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_IDLE && moved) {
                    moved = false
                    order.reorder(getItems())
                }
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                val asset = getItems().getOrNull(position) ?: return
                notifyItemChanged(position)
                triggerDelete(asset)
            }
        }
        touchHelper = ItemTouchHelper(callback).also { it.attachToRecyclerView(list) }
    }

    private var onItemClick: ((AssetsModel, View) -> Unit)? = null
    private var onItemLongClick: ((AssetsModel, View) -> Unit)? = null
    private var onDeleteClick: ((AssetsModel) -> Unit)? = null
    private var showCurrency: Boolean = PrefManager.featureMultiCurrency
    private var typeNameMapper: ((org.ezbook.server.constant.AssetsType) -> String)? = null

    /**
     * 设置点击监听器
     */
    fun setOnItemClickListener(listener: (AssetsModel, View) -> Unit) = apply {
        this.onItemClick = listener
    }

    /**
     * 设置长按监听器
     */
    fun setOnItemLongClickListener(listener: (AssetsModel, View) -> Unit) = apply {
        this.onItemLongClick = listener
    }

    /**
     * 设置删除监听器（用于滑动删除）
     */
    fun setOnDeleteClickListener(listener: (AssetsModel) -> Unit) = apply {
        this.onDeleteClick = listener
    }

    /**
     * 设置是否显示货币标签
     */
    fun setShowCurrency(show: Boolean) = apply {
        this.showCurrency = show
    }

    /**
     * 设置类型名称映射函数
     */
    fun setTypeNameMapper(mapper: (org.ezbook.server.constant.AssetsType) -> String) = apply {
        this.typeNameMapper = mapper
    }

    /**
     * 初始化视图持有者
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onInitViewHolder(holder: BaseViewHolder<AdapterAssetListBinding, AssetsModel>) {
        val binding = holder.binding
        binding.dragHandle.isVisible = touchHelper != null
        binding.dragHandle.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && holder.bindingAdapterPosition != RecyclerView.NO_POSITION) {
                touchHelper?.startDrag(holder)
            }
            true
        }

        // 设置点击事件
        binding.root.setOnClickListener {
            holder.item?.let { item ->
                onItemClick?.invoke(item, it)
            }
        }

        // 设置长按事件
        binding.root.setOnLongClickListener {
            holder.item?.let { item ->
                onItemLongClick?.invoke(item, it)
            }
            true
        }
    }

    /**
     * 绑定数据到视图
     * 显示资产图标、名称、类型、货币
     *
     * @param holder 视图持有者
     * @param data 资产数据模型
     * @param position 位置索引
     */
    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterAssetListBinding, AssetsModel>,
        data: AssetsModel,
        position: Int
    ) {
        val binding = holder.binding

        // 设置资产图标
        binding.ivAssetIcon.setAssetIcon(data)

        // 设置资产名称
        val current = currentName.isNotBlank() && data.name == currentName
        binding.root.isActivated = current
        binding.currentAccount.isVisible = current
        binding.tvAssetName.text = data.name
        binding.assetDetails.text = buildSpannedString {
            if (isPinned(data)) {
                color(holder.context.getColor(R.color.aa_accent)) {
                    append(holder.context.getString(R.string.asset_pinned))
                }
                append("  ")
            }
            val category = groups[data.id]
            append(category?.let { holder.context.getString(it.title) }
                ?: typeNameMapper?.invoke(data.type) ?: data.type.name)
            if (showCurrency) append("  ").append(data.currency.name)
        }
    }

    /**
     * 判断两个资产项是否为同一项
     * 用于 DiffUtil 计算差异
     */
    override fun areItemsSame(oldItem: AssetsModel, newItem: AssetsModel): Boolean {
        return oldItem === newItem || (oldItem.id > 0 && oldItem.id == newItem.id)
    }

    /**
     * 判断两个资产项的内容是否相同
     * 用于 DiffUtil 计算差异
     */
    override fun areContentsSame(oldItem: AssetsModel, newItem: AssetsModel): Boolean {
        return oldItem == newItem
    }

    /**
     * 触发删除事件（供外部调用，如滑动删除）
     */
    fun triggerDelete(asset: AssetsModel) {
        onDeleteClick?.invoke(asset)
    }
}
