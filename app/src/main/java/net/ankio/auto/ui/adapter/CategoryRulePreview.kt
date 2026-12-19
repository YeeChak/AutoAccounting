package net.ankio.auto.ui.adapter

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/** Read only the display fields. The last element is the result, never a condition. */
internal data class CategoryRulePreview(
    val conditions: List<Condition>,
    val book: String,
    val category: String,
    val remark: String
) {
    data class Condition(val text: String, val join: Join?)
    enum class Join { AND, OR }

    companion object {
        private fun JsonObject.text(key: String): String? =
            get(key)?.takeIf { it.isJsonPrimitive }?.asString

        fun parse(element: String): CategoryRulePreview? {
            val parts = try {
                JsonParser.parseString(element).takeIf { it.isJsonArray }?.asJsonArray
            } catch (_: JsonParseException) {
                null
            } ?: return null
            val result = parts.lastOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            val conditions = List(parts.size() - 1) { index ->
                val part = parts[index].takeIf { it.isJsonObject }?.asJsonObject ?: return null
                val join = when (part.text("jsPre")?.trim()) {
                    "&&" -> Join.AND
                    "||" -> Join.OR
                    else -> null
                }
                Condition(part.text("text") ?: return null, join)
            }
            return CategoryRulePreview(
                conditions,
                result.text("book") ?: return null,
                result.text("category") ?: return null,
                result.text("remark").orEmpty()
            )
        }
    }
}
