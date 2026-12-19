package org.ezbook.server.tools

/** Only resolve explicit evidence. A payment app alone does not identify the funding account. */
object AccountClues {
    private val numbers = Regex("[0-9]{4,}")
    private val bankNames = listOf(
        listOf("工商银行", "工行", "ICBC"), listOf("建设银行", "建行", "CCB"),
        listOf("农业银行", "农行", "ABC"), listOf("中国银行", "中行", "BOC"),
        listOf("招商银行", "招行", "CMB"), listOf("交通银行", "交行"),
        listOf("邮政储蓄银行", "邮储银行", "邮储"), listOf("民生银行", "民生"),
        listOf("浦发银行", "浦东发展银行", "浦发"), listOf("中信银行", "中信"),
        listOf("平安银行"), listOf("兴业银行"), listOf("光大银行"),
    )
    private val otherBank = Regex("[\\u4e00-\\u9fa5]{2,10}银行")
    private fun bank(text: String): String? {
        val matches = bankNames.filter { group -> group.any { text.contains(it, ignoreCase = true) } }
        return when (matches.size) {
            0 -> otherBank.find(text)?.value
            1 -> matches.single().first()
            else -> ""
        }
    }

    private fun compact(text: String) = text.filterNot { it.isWhitespace() }
        .map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")

    private fun wallet(text: String) = when (text) {
        "微信零钱", "微信支付零钱", "微信支付-零钱", "微信-零钱" -> "微信零钱"
        "支付宝余额", "支付宝-余额", "支付宝账户余额" -> "支付宝余额"
        else -> null
    }

    fun match(raw: String, names: List<String>): String? {
        val text = compact(raw)
        wallet(text)?.let { key -> return names.singleOrNull { wallet(compact(it)) == key } }
        val number = numbers.findAll(text).singleOrNull()?.value ?: return null
        val issuer = bank(text)
        if (issuer == "") return null
        return names.singleOrNull { name ->
            val candidate = compact(name)
            val card = numbers.findAll(candidate).singleOrNull()?.value ?: return@singleOrNull false
            if (card != number && !(number.length == 4 && card.length in 12..19 && card.endsWith(number)) &&
                !(card.length == 4 && number.length in 12..19 && number.endsWith(card))) return@singleOrNull false
            val other = bank(candidate)
            other != "" && (issuer == null || other == null || issuer == other)
        }
    }

    fun hasNumber(raw: String) = numbers.containsMatchIn(compact(raw))

    internal fun sameFundingSource(left: String, right: String): Boolean {
        val a = compact(left)
        val b = compact(right)
        wallet(a)?.let { return it == wallet(b) }
        val issuer = bank(a)?.takeIf { it.isNotEmpty() } ?: return false
        if (issuer != bank(b)) return false
        if (("信用卡" in a && "储蓄卡" in b) || ("储蓄卡" in a && "信用卡" in b)) return false
        val number = numbers.findAll(a).singleOrNull()?.value ?: return false
        return number == numbers.findAll(b).singleOrNull()?.value
    }

    fun candidates(raw: String, names: List<String>): List<String> {
        val text = compact(raw)
        if (text.isBlank() || text.endsWith("支付") || text in setOf("微信", "支付宝", "银行卡", "储蓄卡", "信用卡") ||
            hasNumber(text) || bank(text) == ""
        ) return emptyList()
        val issuer = bank(text)
        return names.filter { name ->
            when {
                issuer != null -> bank(compact(name)) == issuer
                "微信" in text -> "微信" in name
                "支付宝" in text -> "支付宝" in name
                else -> true
            }
        }.distinct().let { matches ->
            if (issuer != null && matches.size > 1) emptyList() else matches
        }
    }
}
