package net.ankio.auto.ui.adapter

import kotlinx.coroutines.CompletableDeferred

/** Confined to the adapter's main scope. Concurrent rows await a single local API request. */
internal class IconLookup<T>(private val limit: Int = 64) {
    private val entries = LinkedHashMap<String, CompletableDeferred<T?>>(16, 0.75f, true)

    suspend fun get(key: String, fetch: suspend () -> T?): T? {
        entries[key]?.let { return it.await() }
        val result = CompletableDeferred<T?>()
        entries[key] = result
        if (entries.size > limit) entries.remove(entries.keys.first())
        try {
            val icon = fetch()
            if (icon == null && entries[key] === result) entries.remove(key)
            result.complete(icon)
            return icon
        } finally {
            if (!result.isCompleted) result.cancel()
            if (result.isCancelled && entries[key] === result) entries.remove(key)
        }
    }

    fun clear() = entries.clear()
}

internal typealias BillIconCache = IconLookup<String>
