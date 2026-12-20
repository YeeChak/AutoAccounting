package net.ankio.auto.ui.utils

import android.widget.ImageView
import net.ankio.auto.R
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter
import net.ankio.auto.http.api.BookNameAPI
import net.ankio.auto.http.api.CategoryAPI
import net.ankio.auto.ui.adapter.IconLookup
import net.ankio.auto.utils.BillTool
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.db.model.CategoryModel

/** A repeated leaf like “未细分” is only meaningful under the right parent. */
internal class CategoryIndex(rows: List<CategoryModel>) {
    private val byName = rows.groupBy { it.name?.trim() }
    private val parents = rows.filterNot { it.isChild() }.associate { it.remoteId to it.name?.trim() }

    fun find(name: String): CategoryModel? {
        byName[name.trim()]?.singleOrNull()?.let { return it }
        val matches = byName[CategoryIcon.leaf(name)] ?: return null
        val parent = CategoryIcon.parent(name) ?: return matches.singleOrNull()
        return matches.singleOrNull { parents[it.remoteParentId] == parent }
    }
}

/** Screen-local lookups. A screen of many bills shares the same small ezBookkeeping category tree. */
internal class CategoryArtwork {
    private val local = LocalCategoryIcons()
    private val books = IconLookup<String>(4)
    private val indexes = IconLookup<CategoryIndex>(2)
    private val singles = IconLookup<CategoryModel>()

    suspend fun bind(view: ImageView, bill: BillInfoModel, preview: CategoryArt) {
        if (view.getTag(R.id.aa_category_request) !== preview) return
        val name = bill.cateName
        if (name.isBlank()) return
        val type = BillTool.getType(bill.type)
        if (type == BillType.Transfer) return
        val book = bill.bookName
        val bookId = if (book == EzBookkeepingAdapter.BOOK_NAME) {
            EzBookkeepingAdapter.BOOK_REMOTE_ID
        } else {
            books.get(book) { BookNameAPI.getBook(book).remoteId.takeIf { it.isNotBlank() } } ?: return
        }
        val item = if (bookId == EzBookkeepingAdapter.BOOK_REMOTE_ID) {
            indexes.get(type.name) {
                CategoryAPI.tree(bookId, type).takeIf { it.isNotEmpty() }?.let(::CategoryIndex)
            }?.find(name)
        } else {
            val leaf = CategoryIcon.leaf(name)
            singles.get("$bookId:${type.name}:$leaf") {
                CategoryAPI.getByName(leaf, bookId, type.name)
            }
        } ?: return
        if (view.getTag(R.id.aa_category_request) === preview) {
            view.showCategory(local.art(item, CategoryIcon.parent(name)))
        }
    }
}

internal fun ImageView.previewCategory(bill: BillInfoModel): CategoryArt {
    val symbol = if (bill.type == BillType.Transfer) CategoryIcon.Transfer else CategoryIcon.forName(bill.cateName)
    return CategoryArt(symbol).also { showCategory(it) }
}
