package org.ezbook.server.ai.providers

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.ezbook.server.ai.AiEndpoint
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.tools.runCatchingExceptCancel
import java.io.IOException

/** One immutable configuration per call, including tests made from an unsaved form. */
class ProtocolProvider(
    private val endpoint: AiEndpoint,
    private val apiKey: String
) : BaseAIProvider() {
    private val protocol = endpoint.protocol

    private fun builder(url: String): Request.Builder {
        require(apiKey.isNotBlank()) { "Missing API key" }
        return Request.Builder().url(url).addUserAgent().apply {
            when (protocol) {
                AiProtocol.MESSAGES -> {
                    header("x-api-key", apiKey)
                    header("anthropic-version", "2023-06-01")
                }
                AiProtocol.GEMINI -> header("x-goog-api-key", apiKey)
                else -> header("Authorization", "Bearer $apiKey")
            }
        }
    }

    private fun inferenceUrl(stream: Boolean): String {
        if (protocol != AiProtocol.GEMINI) return endpoint.url()
        val model = endpoint.model.removePrefix("models/")
        val operation = if (stream) "streamGenerateContent" else "generateContent"
        return endpoint.baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("models").addPathSegment("$model:$operation")
            .apply { if (stream) addQueryParameter("alt", "sse") }.build().toString()
    }

    override suspend fun getAvailableModels(): List<String> = withContext(Dispatchers.IO) {
        val request = builder(endpoint.url("models")).get().build()
        client.newCall(request).execute().use { response ->
            val root = parse(response.checkedSource().readUtf8())
            val ids = if (protocol == AiProtocol.GEMINI) root.objects("models").mapNotNull { it.text("name") }
            else root.objects("data").mapNotNull { it.text("id") }
            ids.filter { it.isNotBlank() }.distinct()
        }
    }

    override suspend fun request(
        system: String, user: String, image: String, onChunk: ((String) -> Unit)?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatchingExceptCancel {
            require(endpoint.model.isNotBlank()) { "Missing AI model" }
            val stream = onChunk != null
            val payload = protocol.payload(endpoint.model, system, user, image, stream)
            val request = builder(inferenceUrl(stream))
                .apply { if (stream) header("Accept", "text/event-stream") }
                .post(gson.toJson(payload).toRequestBody("application/json".toMediaType()))
                .build()
            recognitionClient(if (stream) "" else image).newCall(request).execute().use { response ->
                val source = response.checkedSource()
                if (onChunk == null) {
                    protocol.reply(parse(source.readUtf8())).removeThink().ifBlank { error("Empty AI reply") }
                } else {
                    readStream(source, onChunk)
                    ""
                }
            }
        }
    }

    // Do not include response bodies, credentials or user prompts in errors.
    private fun Response.checkedSource(): BufferedSource {
        if (!isSuccessful) throw IOException("AI HTTP $code")
        return body?.source() ?: error("Empty AI response")
    }

    private fun parse(body: String): JsonObject {
        val value = try {
            JsonParser.parseString(body)
        } catch (_: JsonParseException) {
            error("Invalid AI response")
        }
        if (!value.isJsonObject) error("Invalid AI response")
        return value.asJsonObject
    }

    private fun readStream(source: BufferedSource, onChunk: (String) -> Unit) {
        var eventName = ""
        var emitted = false
        while (true) {
            val line = source.readUtf8Line() ?: break
            when {
                line.isEmpty() -> eventName = ""
                line.startsWith("event:") -> eventName = line.substringAfter(':').trim()
                line.startsWith("data:") -> {
                    val data = line.substringAfter(':').trim()
                    if (data == "[DONE]") break
                    if (data.isEmpty()) continue
                    val event = parse(data)
                    val text = protocol.delta(event, eventName)
                    if (!text.isNullOrEmpty()) {
                        onChunk(text)
                        emitted = true
                    }
                    val type = event.text("type") ?: eventName
                    if (type == "message_stop" || type == "response.completed") break
                }
            }
        }
        check(emitted) { "Empty AI stream" }
    }
}
