package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import net.ankio.auto.utils.PrefManager
import java.security.MessageDigest

internal object EzBookkeepingMetadataStore {
    private data class Entry(val identity: String, val snapshot: EzMetadataSnapshot)

    private val gson = Gson()
    private var cachedJson: String? = null
    private var cachedEntry: Entry? = null

    // Scope the index to a server and credential without persisting the credential in JSON.
    fun identity(config: EzBookkeepingConfig): String =
        MessageDigest.getInstance("SHA-256").digest(
            (config.serverUrl + "\u0000" + config.apiToken).toByteArray(Charsets.UTF_8)
        ).let { bytes ->
            val digits = "0123456789abcdef"
            buildString(bytes.size * 2) {
                for (byte in bytes) {
                    append(digits[(byte.toInt() ushr 4) and 15])
                    append(digits[byte.toInt() and 15])
                }
            }
        }

    @Synchronized
    fun load(config: EzBookkeepingConfig): EzMetadataSnapshot? {
        val json = PrefManager.ezBookkeepingMetadataCache
        if (cachedJson != json) {
            cachedEntry = runCatching {
                gson.fromJson(json, Entry::class.java)?.also {
                    requireNotNull(it.snapshot.accounts)
                    requireNotNull(it.snapshot.categories)
                    requireNotNull(it.snapshot.tags)
                }
            }.getOrNull()
            cachedJson = json
        }
        return cachedEntry?.takeIf { it.identity == identity(config) }?.snapshot
    }

    @Synchronized
    fun save(config: EzBookkeepingConfig, snapshot: EzMetadataSnapshot) {
        val entry = Entry(identity(config), snapshot)
        val json = gson.toJson(entry)
        PrefManager.ezBookkeepingMetadataCache = json
        cachedJson = json
        cachedEntry = entry
    }
}
