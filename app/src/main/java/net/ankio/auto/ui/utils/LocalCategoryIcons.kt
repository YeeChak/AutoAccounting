package net.ankio.auto.ui.utils

import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingSyncManager
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.db.model.CategoryModel

/** One instance per screen. Resolve the ezBookkeeping identity once, never per grid cell. */
internal class LocalCategoryIcons {
    private val ezScope by lazy { EzBookkeepingSyncManager.accountOrderScope() }

    private fun key(item: CategoryModel): String? {
        if (item.remoteBookId.isBlank()) return null // Icon picker samples aren't ledger categories.
        val app = if (item.remoteBookId == EzBookkeepingAdapter.BOOK_REMOTE_ID) {
            ezScope ?: return null
        } else PrefManager.bookApp
        return keyOf(app, item)
    }

    fun choice(item: CategoryModel): CategoryIcon? {
        val key = key(item) ?: return null
        val value = PrefManager.categoryIcon(key)
        return if (value.isBlank()) null else CategoryIcon.entries.firstOrNull { it.name == value }
    }

    fun save(item: CategoryModel, icon: CategoryIcon?): Boolean {
        val key = key(item) ?: return false
        PrefManager.saveCategoryIcon(key, icon?.name)
        return true
    }

    companion object {
        fun keyOf(scope: String, item: CategoryModel): String? {
            if (item.isAddBtn() || item.isPanel() || item.remoteBookId.isBlank()) return null
            val id = when {
                item.remoteId.isNotBlank() -> "remote:" + item.remoteId
                item.id > 0 -> "local:" + item.id
                else -> return null
            }
            val book = item.remoteBookId
            return "${scope.length}:$scope:${book.length}:$book:${item.type.name}:$id"
        }
    }
}

/** Explicit local choice, then ledger artwork, with a native vector as the immediate fallback. */
internal data class CategoryArt(val symbol: CategoryIcon, val source: String? = null)

internal fun LocalCategoryIcons.art(
    model: CategoryModel,
    parent: String? = null,
): CategoryArt {
    val chosen = choice(model)
    if (chosen != null) return CategoryArt(chosen)
    return CategoryArt(CategoryIcon.forName(model.name, parent), model.icon?.takeIf { it.isNotBlank() })
}
