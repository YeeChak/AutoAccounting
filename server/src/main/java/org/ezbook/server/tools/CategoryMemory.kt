package org.ezbook.server.tools

private val prefixedAmount = Regex("[¥$€£￥]\\s*\\d+(?:\\.\\d+)?")
private val moneyWithUnit = Regex("\\d+(?:\\.\\d+)?\\s*[元円块]")
private val longCode = Regex("[A-Za-z]{6,}")
private val separators = Regex("[\\s\\-_/]+")

// Keep previous rule inputs unchanged. Learning and evaluation must use the same text.
fun sanitizeCategoryMetaForRule(input: String): String = input.replace(prefixedAmount, "")
    .replace(moneyWithUnit, "").replace(longCode, "").replace(separators, " ").trim()

fun categoryMemoryKey(input: String): String {
    val key = sanitizeCategoryMetaForRule(input).ifBlank { input.trim().takeIf { raw ->
        raw.any { it.isLetter() } && raw.none { it.isDigit() }
    }.orEmpty() }
    return key.takeIf { text -> text.any { it.isLetter() } }.orEmpty()
}
