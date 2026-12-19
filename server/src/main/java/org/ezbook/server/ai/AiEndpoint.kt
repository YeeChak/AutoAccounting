package org.ezbook.server.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Persist the wire format. A preset is just a form shortcut, never a routing decision. */
enum class AiProtocol(val id: String, val path: String) {
    CHAT("OpenAI Chat Completions", "chat/completions"),
    RESPONSES("OpenAI Responses", "responses"),
    MESSAGES("Anthropic Messages", "messages"),
    GEMINI("Gemini", "generateContent");

    companion object {
        fun find(id: String): AiProtocol? = entries.find { it.id == id.trim() }
    }
}

enum class AiPreset(
    val base: String,
    val model: String,
    val keyPage: String,
    val protocol: AiProtocol = AiProtocol.CHAT
) {
    QWEN(
        "https://cn-beijing.maas.qianwenaiapi.com/compatible-mode/v1", "qwen4-35b-a3b",
        "https://platform.qianwenai.com/docs/api-reference/preparation/api-key", AiProtocol.RESPONSES
    ),
    BAILIAN(
        "https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/compatible-mode/v1", "qwen4-35b-a3b",
        "https://help.aliyun.com/zh/model-studio/get-api-key"
    ),
    OPENAI("https://api.openai.com/v1", "", "https://platform.openai.com/api-keys", AiProtocol.RESPONSES),
    ANTHROPIC("https://api.anthropic.com/v1", "", "https://platform.claude.com/settings/keys", AiProtocol.MESSAGES),
    DEEPSEEK("https://api.deepseek.com/v1", "deepseek-flash", "https://platform.deepseek.com/api_keys"),
    GEMINI("https://generativelanguage.googleapis.com/v1beta", "", "https://aistudio.google.com/app/apikey", AiProtocol.GEMINI),
    CUSTOM("", "", "");

    fun supports(format: AiProtocol) = when (this) {
        QWEN, BAILIAN, CUSTOM -> format != AiProtocol.GEMINI
        OPENAI -> format == AiProtocol.CHAT || format == AiProtocol.RESPONSES
        ANTHROPIC -> format == AiProtocol.MESSAGES
        DEEPSEEK -> format == AiProtocol.CHAT || format == AiProtocol.MESSAGES
        GEMINI -> format == AiProtocol.GEMINI
    }

    companion object {
        fun detect(url: String, format: AiProtocol): AiPreset {
            if (format == AiProtocol.GEMINI) return GEMINI
            val host = url.toHttpUrlOrNull()?.host ?: return CUSTOM
            val preset = when {
                host == "maas.qianwenaiapi.com" || host.endsWith(".maas.qianwenaiapi.com") -> QWEN
                host.endsWith(".maas.aliyuncs.com") ||
                    host in setOf("dashscope.aliyuncs.com", "dashscope-intl.aliyuncs.com", "dashscope-us.aliyuncs.com") -> BAILIAN
                host == "api.openai.com" -> OPENAI
                host == "api.anthropic.com" -> ANTHROPIC
                host == "api.deepseek.com" -> DEEPSEEK
                else -> CUSTOM
            }
            return if (preset.supports(format)) preset else CUSTOM
        }
    }
}

data class AiEndpoint(val protocol: AiProtocol, val baseUrl: String, val model: String) {
    val preset: AiPreset get() = AiPreset.detect(baseUrl, protocol)

    /** Only explicit changes of format can swap paths. Keep the exact region, workspace and host. */
    fun switchTo(format: AiProtocol): AiEndpoint {
        if (format == protocol) return this
        val url = baseUrl.toHttpUrlOrNull() ?: return copy(protocol = format)
        val path = when (preset) {
            AiPreset.QWEN, AiPreset.BAILIAN -> when (url.encodedPath) {
                "/compatible-mode/v1", "/apps/anthropic/v1" ->
                    if (format == AiProtocol.MESSAGES) "/apps/anthropic/v1" else "/compatible-mode/v1"
                else -> url.encodedPath
            }
            AiPreset.DEEPSEEK -> if (format == AiProtocol.MESSAGES) "/anthropic/v1" else "/v1"
            else -> url.encodedPath
        }
        return copy(protocol = format, baseUrl = url.newBuilder().encodedPath(path).build().toString())
    }

    fun url(path: String = protocol.path): String {
        val url = requireNotNull(baseUrl.toHttpUrlOrNull()) { "Invalid API base URL" }
        return url.newBuilder().addPathSegments(path).build().toString()
    }

    companion object {
        // Read pre-protocol settings and imported backups without changing model or service.
        private val legacy = mapOf(
            "ChatGPT" to (AiPreset.OPENAI.base to "gpt-3.5-turbo"),
            "DeepSeek" to (AiPreset.DEEPSEEK.base to "deepseek-chat"),
            "通义千问" to ("https://dashscope.aliyuncs.com/compatible-mode/v1" to "qwen-turbo"),
            "Kimi" to ("https://api.moonshot.cn/v1" to "moonshot-v1-8k"),
            "智谱清言" to ("https://open.bigmodel.cn/api/paas/v4" to "glm-4.5"),
            "OpenRouter" to ("https://openrouter.ai/api/v1" to "openai/gpt-3.5-turbo"),
            "硅基流动" to ("https://api.siliconflow.cn/v1" to "Qwen/QwQ-32B"),
            "小米MiMo" to ("https://api.xiaomimimo.com/v1" to "mimo-v2-flash"),
            "Gemini" to (AiPreset.GEMINI.base to "models/gemini-3-flash-preview")
        )
        private val version = Regex("""/v\d+(?:beta\d*|alpha\d*)?$""")

        fun resolve(provider: String, address: String, model: String): AiEndpoint {
            val previous = legacy[provider]
            val protocol = AiProtocol.find(provider) ?: AiProtocol.CHAT
            val raw = address.trim().ifEmpty { previous?.first.orEmpty() }
            val url = raw.toHttpUrlOrNull()
            require(url != null && url.username.isEmpty() && url.password.isEmpty() &&
                url.fragment == null && !raw.contains("{") && !raw.contains("}")) { "Invalid API base URL" }
            var path = url.encodedPath.trimEnd('/')
            for (suffix in listOf("/chat/completions", "/responses", "/messages", "/models")) {
                if (path.endsWith(suffix)) {
                    path = path.removeSuffix(suffix).trimEnd('/')
                    break
                }
            }
            path = when {
                version.containsMatchIn(path) -> path
                protocol == AiProtocol.GEMINI -> "$path/v1beta"
                provider == "智谱清言" -> "$path/paas/v4"
                previous != null || path.isEmpty() || path.endsWith("/compatible-mode") ||
                    path.endsWith("/anthropic") -> "$path/v1"
                else -> path
            }
            return AiEndpoint(
                protocol, url.newBuilder().encodedPath(path).build().toString(),
                model.trim().ifEmpty { previous?.second.orEmpty() }
            )
        }
    }
}
