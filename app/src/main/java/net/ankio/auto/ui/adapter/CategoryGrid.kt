package net.ankio.auto.ui.adapter

import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.CategoryModel

/** 一次加载的两级分类。展开行始终由原始一级分类位置计算，不使用插入面板后的适配器位置。 */
internal class CategoryGrid(
    rows: List<CategoryModel>,
    book: String,
    type: BillType,
    addLabel: String?,
    fallbackLabel: String,
) {
    val parents: List<CategoryModel>
    private val children: Map<String, List<CategoryModel>>

    init {
        val groups = rows.filter { it.remoteBookId == book && it.type == type }
            .groupBy { it.remoteParentId }
        fun item(parent: String, label: String, add: Boolean) = CategoryModel().also {
            it.name = label
            it.remoteBookId = book
            it.remoteParentId = parent
            it.type = type
            if (add) {
                it.remoteId = "-9998"
                it.icon = "add"
            }
        }
        parents = buildList {
            addAll(groups["-1"].orEmpty())
            if (isEmpty()) add(item("-1", fallbackLabel, false))
            if (addLabel != null) add(item("-1", addLabel, true))
        }
        children = buildMap {
            for (parent in parents) {
                if (parent.isAddBtn() || parent.remoteId.isBlank()) continue
                val items = groups[parent.remoteId].orEmpty()
                if (addLabel != null) put(parent.remoteId, items + item(parent.remoteId, addLabel, true))
                else if (items.isNotEmpty()) put(parent.remoteId, items)
            }
        }
    }

    fun childrenOf(id: String) = children[id].orEmpty()

    fun rows(expanded: CategoryModel?, columns: Int): List<CategoryModel> {
        if (expanded == null || childrenOf(expanded.remoteId).isEmpty()) return parents
        val index = parents.indexOf(expanded)
        if (index == -1) return parents
        val afterRow = ((index / columns + 1) * columns).coerceAtMost(parents.size)
        return parents.toMutableList().apply {
            add(afterRow, CategoryModel().also {
                it.remoteId = "-9999"
                it.remoteParentId = expanded.remoteId
                it.remoteBookId = expanded.remoteBookId
                it.type = expanded.type
            })
        }
    }
}
