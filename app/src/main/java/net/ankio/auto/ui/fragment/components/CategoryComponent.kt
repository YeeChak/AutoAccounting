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

package net.ankio.auto.ui.fragment.components

import android.view.View
import androidx.core.view.doOnLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.ankio.auto.R
import net.ankio.auto.databinding.ComponentCategoryBinding
import net.ankio.auto.http.api.CategoryAPI
import net.ankio.auto.ui.adapter.CategoryGrid
import net.ankio.auto.ui.adapter.CategorySelectorAdapter
import net.ankio.auto.ui.api.BaseComponent
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.CategoryModel

class CategoryComponent(binding: ComponentCategoryBinding) : BaseComponent<ComponentCategoryBinding>(binding) {
    private var onCategorySelected: ((CategoryModel?, CategoryModel?) -> Unit)? = null
    private var onCategoryLongClick: ((CategoryModel, Int, View) -> Unit)? = null
    private var parent: CategoryModel? = null
    private var child: CategoryModel? = null
    private var expanded: CategoryModel? = null
    private var book = ""
    private var type = BillType.Expend
    private var editing = false
    private var loading: Job? = null
    private val adapter = CategorySelectorAdapter()

    fun setOnCategorySelectedListener(callback: (CategoryModel?, CategoryModel?) -> Unit) {
        onCategorySelected = callback
    }

    fun setOnCategoryLongClickListener(callback: (CategoryModel, Int, View) -> Unit) {
        onCategoryLongClick = callback
    }

    fun setBookInfo(bookId: String, billType: BillType, editMode: Boolean = false) {
        if (loading != null && book == bookId && type == billType && editing == editMode) return
        book = bookId
        type = billType
        editing = editMode
        if (loading == null) setupRecyclerView()
        loadData()
    }

    private fun setupRecyclerView() {
        val list = binding.statusPage.contentView!!
        val manager = GridLayoutManager(context, adapter.columns)
        manager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (position in 0 until adapter.itemCount && adapter.index(position)?.isPanel() == true) {
                    manager.spanCount
                } else 1
        }
        list.layoutManager = manager
        (list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        adapter.onItemClick { item, _, hasChildren, _ ->
            if (item.isAddBtn()) {
                onCategorySelected?.invoke(item, null)
                return@onItemClick
            }
            parent = item
            child = null
            val next = item.takeIf { hasChildren && expanded !== item }
            if (next !== expanded) {
                expanded = next
                showRows()
            }
            onCategorySelected?.invoke(item, null)
        }.onItemChildClick { item, _ ->
            // 面板收起或换行的动画尚未结束时，不让旧子项落到另一个父分类下。
            if (expanded == null || item.remoteParentId != parent?.remoteId) return@onItemChildClick
            child = item
            onCategorySelected?.invoke(parent, item)
        }.onItemLongClick { item, pos, view -> onCategoryLongClick?.invoke(item, pos, view) }
        list.adapter = adapter
        list.doOnLayout {
            val metrics = it.resources.displayMetrics
            val cell = 52f * metrics.density * it.resources.configuration.fontScale.coerceAtLeast(1f)
            val columns = ((it.width - it.paddingLeft - it.paddingRight) / cell).toInt().coerceIn(2, 5)
            adapter.columns = columns
            manager.spanCount = columns
        }
    }

    private fun showRows() {
        val grid = adapter.grid ?: return
        adapter.updateItems(grid.rows(expanded, adapter.columns))
    }

    private fun loadData() {
        loading?.cancel()
        binding.statusPage.showLoading()
        loading = componentScope.launch {
            try {
                val rows = CategoryAPI.tree(book, type)
                val add = if (editing) context.getString(R.string.add) else null
                val grid = CategoryGrid(rows, book, type, add, context.getString(R.string.category_fallback_other))
                adapter.grid = grid
                parent = null
                child = null
                expanded = null
                adapter.select(null)
                showRows()
                binding.statusPage.showContent()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                binding.statusPage.showError()
            }
        }
    }

    fun refreshData() {
        if (loading != null && loading?.isActive != true) loadData()
    }

    internal fun refreshIcon(item: CategoryModel) = adapter.refreshIcon(item)

    fun getSelectedCategories() = parent to child
    fun getDataItems(): List<CategoryModel> = adapter.getItems()

    fun clearSelection() {
        parent = null
        child = null
        expanded = null
        adapter.select(null)
        showRows()
    }
}
