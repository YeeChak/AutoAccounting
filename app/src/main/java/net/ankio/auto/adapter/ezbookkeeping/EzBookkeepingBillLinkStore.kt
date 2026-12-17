package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import net.ankio.auto.utils.PrefManager

internal class BillLinks(json: String = "") {
    private data class Link(val scope: String, val billId: Long, val remoteId: String)
    private val links = linkedMapOf<Long, Link>()

    init {
        runCatching {
            gson.fromJson(json, Array<Link>::class.java)?.forEach {
                put(it.scope, it.billId, it.remoteId)
            }
        }.onFailure { clear() }
    }

    fun put(scope: String, billId: Long, remoteId: String) {
        if (billId <= 0 || remoteId.isBlank() || scope.isBlank()) return
        links.remove(billId)
        links[billId] = Link(scope, billId, remoteId)
        if (links.size > 2000) links.remove(links.keys.first())
    }

    fun get(scope: String, billId: Long): String? =
        links[billId]?.takeIf { it.scope == scope }?.remoteId

    fun remove(scope: String, billId: Long) {
        if (get(scope, billId) != null) links.remove(billId)
    }

    fun clear() = links.clear()
    fun toJson(): String = gson.toJson(links.values)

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
    fun put(config: EzBookkeepingConfig, billId: Long, remoteId: String) {
        load().put(EzBookkeepingMetadataStore.identity(config), billId, remoteId)
        save(cached.toJson())
    }

    @Synchronized
    fun get(config: EzBookkeepingConfig, billId: Long): String? =
        load().get(EzBookkeepingMetadataStore.identity(config), billId)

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
