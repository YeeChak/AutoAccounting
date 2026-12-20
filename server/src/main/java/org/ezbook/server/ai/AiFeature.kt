package org.ezbook.server.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.ezbook.server.constant.Setting

/** Bookkeeping keeps the original four settings. Every other use can inherit them or opt out. */
enum class AiFeature(val profileKey: String?) {
    BOOKKEEPING(null),
    ANALYSIS(Setting.AI_PROFILE_ANALYSIS),
    VISION(Setting.AI_PROFILE_VISION),
    CATEGORY(Setting.AI_PROFILE_CATEGORY),
    ASSET(Setting.AI_PROFILE_ASSET),
    RULE(Setting.AI_PROFILE_RULE);

    val readKeys: List<String> = AiConnection.keys + listOfNotNull(profileKey)

    companion object {
        val profileKeys = entries.mapNotNull { it.profileKey }.toSet()

        fun recognition(image: String) = if (image.isBlank()) BOOKKEEPING else VISION

        fun forRequest(params: Map<String, String>) = when {
            !params["image"].isNullOrBlank() -> VISION
            params["purpose"] == "rule" -> RULE
            else -> BOOKKEEPING
        }
    }
}

/**
 * The address, protocol, model and credential of an independent feature travel as one setting.
 * Only an absent or explicitly cleared profile inherits. A damaged profile must never send
 * financial data to a different service.
 */
object AiProfiles {
    fun encode(connection: AiConnection): String {
        require(connection.apiKey.isNotBlank() && connection.endpoint.model.isNotBlank())
        return JsonObject().apply {
            addProperty("provider", connection.endpoint.protocol.id)
            addProperty("apiUri", connection.endpoint.baseUrl)
            addProperty("model", connection.endpoint.model)
            addProperty("apiKey", connection.apiKey)
        }.toString()
    }

    fun decode(value: String?): AiConnection? {
        if (value.isNullOrEmpty()) return null
        try {
            val obj = JsonParser.parseString(value).asJsonObject
            fun field(name: String): String {
                val item = requireNotNull(obj.get(name)).asJsonPrimitive
                require(item.isString && item.asString.isNotBlank())
                return item.asString
            }
            val protocol = requireNotNull(AiProtocol.find(field("provider")))
            val endpoint = AiEndpoint.resolve(protocol.id, field("apiUri"), field("model"))
            return AiConnection(endpoint, field("apiKey"))
        } catch (_: Exception) {
            // Parser exceptions may contain part of the input, including a key or a URL.
            throw IllegalArgumentException("Invalid AI profile")
        }
    }

    fun changes(feature: AiFeature, connection: AiConnection?): Map<String, String> {
        val key = feature.profileKey
        if (key != null) return mapOf(key to (connection?.let(::encode) ?: ""))
        requireNotNull(connection)
        return mapOf(
            Setting.API_PROVIDER to connection.endpoint.protocol.id,
            Setting.API_URI to connection.endpoint.baseUrl,
            Setting.API_MODEL to connection.endpoint.model,
            Setting.API_KEY to connection.apiKey
        )
    }

    fun validUpdate(values: Map<String, String>): Boolean {
        if (values.keys == AiConnection.keys.toSet()) return true
        if (values.isEmpty() || !AiFeature.profileKeys.containsAll(values.keys)) return false
        return runCatching { values.values.forEach(::decode) }.isSuccess
    }
}
