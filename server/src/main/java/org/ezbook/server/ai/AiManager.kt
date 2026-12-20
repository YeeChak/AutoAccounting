/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package org.ezbook.server.ai

import org.ezbook.server.ai.providers.ProtocolProvider
import org.ezbook.server.constant.Setting
import org.ezbook.server.db.Db
import org.ezbook.server.tools.runCatchingExceptCancel

/** A model refresh or connection test never writes to the live recognition settings. */
class AiManager private constructor() {
    fun getProviderNames() = AiProtocol.entries.map { it.id }

    fun getProviderInfo(name: String): Map<String, String> {
        val preset = when (AiProtocol.find(name)) {
            AiProtocol.CHAT, AiProtocol.RESPONSES -> AiPreset.OPENAI
            AiProtocol.MESSAGES -> AiPreset.ANTHROPIC
            AiProtocol.GEMINI -> AiPreset.GEMINI
            null -> null
        }
        val legacy = if (preset == null) runCatching { AiEndpoint.resolve(name, "", "") }.getOrNull() else null
        return mapOf(
            "apiUri" to (legacy?.baseUrl ?: preset?.base.orEmpty()),
            "apiModel" to (legacy?.model ?: preset?.model.orEmpty()),
            "createKeyUri" to (legacy?.preset ?: preset)?.keyPage.orEmpty()
        )
    }

    internal suspend fun connection(
        feature: AiFeature,
        params: Map<String, String> = emptyMap()
    ): AiConnection {
        if (params.containsKey("apiKey")) return AiConnection.draft(params)
        val settings = Db.get().settingDao().loadKeys(feature.readKeys).associate { it.key to it.value }
        return AiConnection.saved(settings, params, feature)
    }

    suspend fun getAvailableModels(params: Map<String, String>) =
        connection(AiFeature.BOOKKEEPING, params).client().getAvailableModels()

    suspend fun request(
        system: String,
        user: String,
        params: Map<String, String> = emptyMap(),
        image: String = "",
        feature: AiFeature = AiFeature.BOOKKEEPING,
        onChunk: ((String) -> Unit)? = null
    ): Result<String> = runCatchingExceptCancel {
        connection(feature, params).client().request(system, user, image, onChunk).getOrThrow()
    }

    companion object {
        private val instance = AiManager()
        fun getInstance() = instance
    }
}

/** The key never participates in toString, preset lookup or model suggestions. */
class AiConnection(
    val endpoint: AiEndpoint,
    val apiKey: String,
    private val legacyName: String? = null
) {
    /** Label the bill with the service that actually handled the request. */
    fun sourceName(): String {
        return legacyName ?: when (endpoint.preset) {
            AiPreset.QWEN -> "千问AI平台"
            AiPreset.BAILIAN -> "阿里云百炼"
            AiPreset.OPENAI -> "OpenAI"
            AiPreset.ANTHROPIC -> "Anthropic"
            AiPreset.DEEPSEEK -> "DeepSeek"
            AiPreset.GEMINI -> "Gemini"
            AiPreset.CUSTOM -> "自定义 AI"
        }
    }

    fun client() = ProtocolProvider(endpoint, apiKey)

    companion object {
        val keys = listOf(Setting.API_PROVIDER, Setting.API_URI, Setting.API_MODEL, Setting.API_KEY)

        fun draft(params: Map<String, String>): AiConnection {
            val endpoint = AiEndpoint.resolve(
                params["provider"].orEmpty(), params["apiUri"].orEmpty(), params["model"].orEmpty()
            )
            return AiConnection(endpoint, params["apiKey"].orEmpty())
        }

        fun saved(
            settings: Map<String, String>,
            params: Map<String, String>,
            feature: AiFeature = AiFeature.BOOKKEEPING
        ): AiConnection {
            // A stored credential can only be used against the already configured service.
            require(params["apiUri"].isNullOrBlank() && params["model"].isNullOrBlank()) {
                "Custom settings require an API key"
            }
            feature.profileKey?.let { key ->
                val custom = AiProfiles.decode(settings[key])
                if (custom != null) {
                    require(params["provider"].isNullOrBlank()) { "Custom settings require an API key" }
                    return custom
                }
            }
            val saved = AiEndpoint.resolve(
                settings[Setting.API_PROVIDER].orEmpty(), settings[Setting.API_URI].orEmpty(),
                settings[Setting.API_MODEL].orEmpty()
            )
            val requested = params["provider"].orEmpty()
            val endpoint = if (requested.isEmpty() || requested == settings[Setting.API_PROVIDER]) saved else {
                val protocol = requireNotNull(AiProtocol.find(requested)) { "Unknown protocol" }
                require(saved.preset.supports(protocol)) { "Unsupported protocol" }
                saved.switchTo(protocol)
            }
            val legacyName = settings[Setting.API_PROVIDER]?.takeIf { it.isNotBlank() && AiProtocol.find(it) == null }
            return AiConnection(endpoint, settings[Setting.API_KEY].orEmpty(), legacyName)
        }
    }
}

// Network exceptions can contain URLs, header values or raw provider data.
internal fun Throwable.publicAiMessage(): String =
    message?.takeIf { it.matches(Regex("AI HTTP [0-9]{3}")) }
        ?: if (this is java.io.InterruptedIOException) "AI request timed out" else "AI request failed"
