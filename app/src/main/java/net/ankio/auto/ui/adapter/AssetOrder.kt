package net.ankio.auto.ui.adapter

import com.google.gson.Gson
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingSyncManager
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.db.model.AssetsModel
import org.ezbook.server.constant.AssetsType

internal fun List<AssetsModel>.filteredAccounts(types: Collection<AssetsType>?): List<AssetsModel> =
    if (types == null) this else filter { it.type in types }

/** 顺序和置顶独立保存，取消置顶后回到原来的位置。 */
internal data class AssetOrder(
    val order: List<String> = emptyList(),
    val pinned: List<String> = emptyList(),
) {
    fun reconcile(keys: List<String>, first: String?): AssetOrder {
        val available = keys.toMutableSet()
        val retained = order.filter { available.remove(it) }
        val next = retained + available
        val initial = if (order.isEmpty() && first != null && first in available) {
            listOf(first) + (next - first)
        } else next
        return AssetOrder(initial, pinned.distinct().filter { it in initial })
    }

    fun toggle(key: String): AssetOrder = copy(
        pinned = if (key in pinned) pinned - key else listOf(key) + pinned
    )

    fun displayed(): List<String> = pinned + (order - pinned.toSet())

    // 拖动筛选后的列表时，只替换可见项所占的位置。
    fun reorder(visible: List<String>): AssetOrder {
        val pins = pinned.toSet()
        fun merge(base: List<String>, moving: List<String>): List<String> {
            val shown = moving.toSet()
            val slots = moving.iterator()
            return base.map { if (it in shown) slots.next() else it }
        }
        return AssetOrder(merge(order, visible.filterNot { it in pins }), merge(pinned, visible.filter { it in pins }))
    }
}

/** 每次加载完整资产列表时建立 ID 映射，不在 RecyclerView 绑定时解析 JSON。 */
internal class LocalAssetOrder {
    private val gson = Gson()
    private var scope = ""
    private var keys = emptyMap<Long, String>()
    private var state = AssetOrder()

    fun load(all: List<AssetsModel>, persist: Boolean = true): List<AssetsModel> {
        if (all.isEmpty()) return emptyList()
        val app = PrefManager.bookApp
        scope = if (app == EzBookkeepingAdapter.PKG) {
            EzBookkeepingSyncManager.accountOrderScope() ?: app
        } else app
        keys = all.associate { asset ->
            val remote = EzBookkeepingSyncManager.assetKey(asset)
            asset.id to if (remote.isNullOrBlank()) "local:${asset.id}" else "ez:$remote"
        }
        val previous = runCatching {
            gson.fromJson(PrefManager.assetOrder(scope), AssetOrder::class.java)
        }.getOrNull() ?: AssetOrder()
        val initial = all.sortedWith(compareBy<AssetsModel> { it.type.ordinal }.thenBy { it.sort })
        val wallet = all.singleOrNull { it.name.trim() == "微信零钱" }
        state = previous.reconcile(initial.map { keys.getValue(it.id) }, wallet?.let { keys[it.id] })
        if (persist && previous != state) save()
        return sorted(all)
    }

    fun sorted(items: List<AssetsModel>): List<AssetsModel> {
        val rank = state.displayed().withIndex().associate { it.value to it.index }
        return items.sortedBy { rank[keys[it.id]] ?: Int.MAX_VALUE }
    }

    fun pinned(asset: AssetsModel) = keys[asset.id] in state.pinned

    fun toggle(asset: AssetsModel) {
        state = state.toggle(keys[asset.id] ?: return)
        save()
    }

    fun reorder(items: List<AssetsModel>) {
        state = state.reorder(items.map { keys.getValue(it.id) })
        save()
    }

    private fun save() = PrefManager.saveAssetOrder(scope, gson.toJson(state))
}
