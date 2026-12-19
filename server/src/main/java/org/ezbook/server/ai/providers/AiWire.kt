package org.ezbook.server.ai.providers

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.ai.AiProtocol.CHAT
import org.ezbook.server.ai.AiProtocol.GEMINI
import org.ezbook.server.ai.AiProtocol.MESSAGES
import org.ezbook.server.ai.AiProtocol.RESPONSES

/** Keep system prompts and images in the native fields of the selected protocol. */
internal fun AiProtocol.payload(
    model: String, system: String, user: String, image: String, stream: Boolean
): Map<String, Any> = buildMap {
    val picture = image.takeIf { it.isNotBlank() }?.let {
        if (it.startsWith("data:image/")) it else "data:image/jpeg;base64,$it"
    }
    if (this@payload != GEMINI) {
        put("model", model)
        if (stream) put("stream", true)
    }
    when (this@payload) {
        CHAT -> {
            val content: Any = if (picture == null) user else listOf(
                mapOf("type" to "text", "text" to user),
                mapOf("type" to "image_url", "image_url" to mapOf("url" to picture))
            )
            put("messages", listOfNotNull(
                system.takeIf { it.isNotEmpty() }?.let { mapOf("role" to "system", "content" to it) },
                mapOf("role" to "user", "content" to content)
            ))
        }
        RESPONSES -> {
            put("store", false)
            if (system.isNotEmpty()) put("instructions", system)
            val content = listOfNotNull(
                mapOf("type" to "input_text", "text" to user),
                picture?.let { mapOf("type" to "input_image", "image_url" to it) }
            )
            put("input", listOf(mapOf("role" to "user", "content" to content)))
        }
        MESSAGES -> {
            put("max_tokens", 8192)
            if (system.isNotEmpty()) put("system", system)
            val content = listOfNotNull(
                picture?.let {
                    mapOf("type" to "image", "source" to mapOf(
                        "type" to "base64",
                        "media_type" to it.substringAfter("data:").substringBefore(';'),
                        "data" to it.substringAfter("base64,")
                    ))
                },
                mapOf("type" to "text", "text" to user)
            )
            put("messages", listOf(mapOf("role" to "user", "content" to content)))
        }
        GEMINI -> {
            if (system.isNotEmpty()) put("systemInstruction", mapOf("parts" to listOf(mapOf("text" to system))))
            val parts = listOfNotNull(
                mapOf("text" to user),
                picture?.let {
                    mapOf("inlineData" to mapOf(
                        "mimeType" to it.substringAfter("data:").substringBefore(';'),
                        "data" to it.substringAfter("base64,")
                    ))
                }
            )
            put("contents", listOf(mapOf("role" to "user", "parts" to parts)))
        }
    }
}

internal fun JsonObject.text(key: String) = get(key)?.takeIf(JsonElement::isJsonPrimitive)?.asString
private fun JsonObject.child(name: String) = get(name)?.takeIf(JsonElement::isJsonObject)?.asJsonObject
internal fun JsonObject.objects(name: String) = get(name)?.takeIf(JsonElement::isJsonArray)
    ?.asJsonArray?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }.orEmpty()

private fun JsonObject.blocks(type: String) = objects("content")
    .filter { it.text("type") == type }.joinToString("") { it.text("text").orEmpty() }

private fun JsonObject.geminiText() = objects("candidates").firstOrNull()?.child("content")
    ?.objects("parts")?.filterNot { it.text("thought") == "true" }
    ?.joinToString("") { it.text("text").orEmpty() }

/** Return only final model text, never reasoning, tool calls or rejected partial JSON. */
internal fun AiProtocol.reply(root: JsonObject): String {
    check(root.child("error") == null) { "AI request failed" }
    val text = when (this) {
        CHAT -> {
            val choice = root.objects("choices").firstOrNull()
            check(choice?.text("finish_reason") !in listOf("length", "content_filter")) { "Incomplete AI reply" }
            val message = choice?.child("message")
            message?.text("content") ?: message?.blocks("text")
        }
        RESPONSES -> {
            check(root.text("status") in listOf(null, "completed")) { "Incomplete AI reply" }
            root.objects("output").filter { it.text("type") == "message" }
                .joinToString("") { it.blocks("output_text") }
                .ifBlank { root.text("output_text").orEmpty() }
        }
        MESSAGES -> {
            check(root.text("stop_reason") !in listOf("max_tokens", "refusal")) { "Incomplete AI reply" }
            root.blocks("text")
        }
        GEMINI -> root.geminiText()
    }
    return text?.takeIf { it.isNotBlank() } ?: error("Empty AI reply")
}

internal fun AiProtocol.delta(event: JsonObject, eventName: String): String? {
    val type = event.text("type") ?: eventName
    check(type !in listOf("error", "response.failed", "response.incomplete") && event.child("error") == null) {
        "AI stream failed"
    }
    return when (this) {
        CHAT -> event.objects("choices").firstOrNull()?.child("delta")?.text("content")
        RESPONSES -> if (type == "response.output_text.delta") event.text("delta") else null
        MESSAGES -> when (type) {
            "content_block_delta" -> event.child("delta")?.takeIf { it.text("type") == "text_delta" }?.text("text")
            "content_block_start" -> event.child("content_block")?.takeIf { it.text("type") == "text" }?.text("text")
            else -> null
        }
        GEMINI -> event.geminiText()
    }
}
