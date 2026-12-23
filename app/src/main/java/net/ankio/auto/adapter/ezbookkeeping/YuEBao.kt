package net.ankio.auto.adapter.ezbookkeeping

import java.math.BigDecimal
import java.time.LocalDate

internal data class YuEBaoScan(
    val balance: Long?,
    val yesterday: Long?,
    val date: LocalDate = LocalDate.now(),
) {
    companion object {
        private val total = Regex("""(?:总金额|总资产|余额宝余额|余额宝金额|持有金额)""")
        private val daily = Regex("""昨日收益|昨天收益""")
        private val amount = Regex("""^(?:[（(]元[）)]|元)?[:：]?[¥￥]?\+?((?:\d{1,3}(?:,\d{3})+|\d+)\.\d{2})(?![\d.%％,])""")

        // Only accept amounts next to explicit labels. Never use the first number on screen.
        fun parse(text: String): YuEBaoScan? {
            val page = text.replace(Regex("""\s+"""), "").replace('，', ',')
            if ("余额宝" !in page || !daily.containsMatchIn(page) || !total.containsMatchIn(page)) return null
            if (listOf("支付成功", "交易成功", "付款成功", "账单详情").any { it in page }) return null
            fun read(label: Regex): Long? {
                val end = label.findAll(page).singleOrNull()?.range?.last ?: return null
                val value = amount.find(page.substring(end + 1))?.groupValues?.get(1) ?: return null
                return runCatching { BigDecimal(value.replace(",", "")).movePointRight(2).longValueExact() }
                    .getOrNull()?.takeIf { it <= 999999999999999L }
            }
            return YuEBaoScan(read(total), read(daily))
        }
    }
}

internal val EzBalance.isYuEBao: Boolean
    get() = !liability && account.currency == "CNY" &&
        (account.rawName.contains("余额宝") || account.parentName?.contains("余额宝") == true)

internal fun yieldNote(day: LocalDate) = "余额宝收益 · $day"

internal fun List<EzTransactionItem>.hasYield(accountId: String, day: LocalDate): Boolean =
    any { it.type == TX_TYPE_INCOME && it.sourceAccountId == accountId && it.comment == yieldNote(day) }
