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

    fun checkpoint(): String = toJson().also { snapshot = null }

    private companion object {
        val gson = Gson()
    }
}

/**
 * The old array remains the checkpoint. Replay at most 32 ordered puts.
 * Writing the checkpoint first is crash-safe: replaying the same tail is idempotent.
 * Flush before deletions so a stale tail cannot resurrect a deleted link.
 */
internal class LinkHistory(
    base: String, tail: String,
    private val writeBase: (String) -> Unit,
    private val writeTail: (String) -> Unit,
) {
    private val links = BillLinks(base)
    private val pending = mutableListOf<RemoteLink>()

    init {
        if (tail.isNotBlank()) {
            val changes = checkNotNull(gson.fromJson(tail, Array<RemoteLink>::class.java))
            check(changes.size <= LIMIT)
            for (link in changes) {
                check(link.billId > 0 && link.remoteId.isNotBlank() && link.scope.isNotBlank())
                links.put(link)
                pending.add(link)
            }
        }
    }

    fun find(scope: String, id: Long) = links.find(scope, id)

    fun put(link: RemoteLink) {
        require(link.billId > 0 && link.remoteId.isNotBlank() && link.scope.isNotBlank())
        if (pending.size >= LIMIT) flush()
        writeTail(gson.toJson(pending + link))
        pending.add(link)
        links.put(link)
    }

    fun flush() {
        if (pending.isEmpty()) return
        writeBase(links.checkpoint())
        writeTail("")
        pending.clear()
    }

    fun remove(scope: String, id: Long) {
        if (links.find(scope, id) == null) return
        flush()
        links.remove(scope, id)
        writeBase(links.checkpoint())
    }

    private companion object {
        const val LIMIT = 32
        val gson = Gson()
    }
}

internal object EzBookkeepingBillLinkStore {
    private var cached: LinkHistory? = null

    private fun load() = cached ?: LinkHistory(
        PrefManager.ezBookkeepingBillLinks, PrefManager.ezBookkeepingLinkTail,
        { PrefManager.ezBookkeepingBillLinks = it }, { PrefManager.ezBookkeepingLinkTail = it },
    ).also { cached = it }

    @Synchronized
    fun put(link: RemoteLink) = load().put(link)

    @Synchronized
    fun get(config: EzBookkeepingConfig, billId: Long): RemoteLink? =
        load().find(EzBookkeepingMetadataStore.identity(config), billId)

    @Synchronized
    fun remove(config: EzBookkeepingConfig, billId: Long) {
        try {
            load().remove(EzBookkeepingMetadataStore.identity(config), billId)
        } finally {
            cached = null
        }
    }

    @Synchronized
    fun flush() = load().flush()

    @Synchronized
    fun invalidate() { cached = null }

    @Synchronized
    fun clear() {
        cached = null
        PrefManager.ezBookkeepingLinkTail = ""
        PrefManager.ezBookkeepingBillLinks = ""
    }
}
