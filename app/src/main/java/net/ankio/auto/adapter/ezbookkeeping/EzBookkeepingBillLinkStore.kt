package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import net.ankio.auto.utils.PrefManager

internal data class RemoteLink(
    val scope: String, val billId: Long, val remoteId: String,
    val feeId: String? = null, val planKey: String? = null,
)

internal class BillLinks(json: String = "") {
    private val links = linkedMapOf<Long, RemoteLink>()
    // Only reuse JSON produced by this Gson instance. Restored input may use
    // different whitespace, escaping, field order or duplicate bill IDs.
    private var snapshot: String? = null

    init {
        runCatching {
            gson.fromJson(json, Array<RemoteLink>::class.java)?.forEach { put(it) }
        }.onFailure { clear() }
    }

    fun put(scope: String, billId: Long, remoteId: String) = put(RemoteLink(scope, billId, remoteId))

    fun put(link: RemoteLink) {
        val (scope, billId, remoteId) = link
        if (billId <= 0 || remoteId.isBlank() || scope.isBlank()) return
        val previous = links.remove(billId)
        links[billId] = link
        val evicted = if (links.size > 2000) links.remove(links.keys.first()) else null
        // A new bill appends one element and at capacity drops the first.
        // Edits (including fee confirmation) rebuild from the ordered map.
        snapshot = if (previous != null) null else snapshot?.let { array ->
            val start = if (evicted == null) 1 else 2 + gson.toJson(evicted).length
            val entry = gson.toJson(link)
            buildString(array.length + entry.length + 1) {
                append('[')
                if (start < array.lastIndex) append(array, start, array.lastIndex).append(',')
                append(entry).append(']')
            }
        }
    }

    fun find(scope: String, billId: Long) = links[billId]?.takeIf { it.scope == scope }
    fun get(scope: String, billId: Long): String? = find(scope, billId)?.remoteId

    fun remove(scope: String, billId: Long) {
        if (get(scope, billId) != null) {
            links.remove(billId)
            snapshot = null
        }
    }

    fun clear() {
        links.clear()
        snapshot = null
    }

    fun toJson(): String = snapshot ?: gson.toJson(links.values).also { snapshot = it }

    private companion object {
        val gson = Gson()
    }
}

internal object EzBookkeepingBillLinkStore {
    private var cachedJson = ""
    private var cached = BillLinks()

    private fun load(): BillLinks {
        val json = PrefManager.ezBookkeepingBillLinks
        if (json != cachedJson) {
            cached = BillLinks(json)
            cachedJson = json
        }
        return cached
    }

    private fun save(json: String) {
        PrefManager.ezBookkeepingBillLinks = json
        cachedJson = json
    }

    @Synchronized
    fun put(link: RemoteLink) {
        load().put(link)
        save(cached.toJson())
    }

    @Synchronized
    fun get(config: EzBookkeepingConfig, billId: Long): RemoteLink? =
        load().find(EzBookkeepingMetadataStore.identity(config), billId)

    @Synchronized
    fun remove(config: EzBookkeepingConfig, billId: Long) {
        val scope = EzBookkeepingMetadataStore.identity(config)
        if (load().get(scope, billId) == null) return
        cached.remove(scope, billId)
        save(cached.toJson())
    }

    @Synchronized
    fun clear() {
        cached.clear()
        save("")
    }
}
