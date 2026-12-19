package net.ankio.auto.export

import java.security.MessageDigest
import java.time.LocalDate

/** In memory only, accessed under BillExporter’s mutex. Eviction means sending again. */
internal class ExportReceipts(private val limit: Int = 2048) {
    private val digest = MessageDigest.getInstance("SHA-256")
    private val confirmed = LinkedHashMap<Long, ByteArray>()
    private var destination: ByteArray? = null

    fun select(day: LocalDate, endpoint: String, token: String) {
        val key = fingerprint("$day\u0000$endpoint\u0000$token")
        if (!key.contentEquals(destination)) {
            confirmed.clear()
            destination = key
        }
    }

    private fun fingerprint(value: String) = digest.digest(value.toByteArray())

    fun send(id: Long, json: String, changesOnly: Boolean, post: () -> Unit) {
        val hash = fingerprint(json)
        if (id > 0 && changesOnly && hash.contentEquals(confirmed[id])) return
        // On failure the receiver may have applied a change. Don't assume the previous version still exists.
        confirmed.remove(id)
        post()
        if (id <= 0) return
        confirmed[id] = hash
        if (confirmed.size > limit) confirmed.remove(confirmed.keys.first())
    }
}
