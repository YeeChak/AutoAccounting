package net.ankio.auto.adapter.ezbookkeeping

import java.math.BigDecimal
import java.util.TimeZone
import java.util.UUID

internal data class EzBalance(val account: EzCachedAccount, val raw: Long, val liability: Boolean, val cycle: EzCreditCycle? = null) {
    val displayed get() = if (liability) Math.negateExact(raw) else raw

    fun delta(input: String): Long {
        require(input.matches(Regex("-?[0-9]+([.][0-9]{1,2})?")))
        val target = BigDecimal(input).movePointRight(2).longValueExact()
        val change = Math.subtractExact(if (liability) Math.negateExact(target) else target, raw)
        require(change in -999999999999999L..999999999999999L)
        return change
    }

    fun request(delta: Long, category: EzCachedCategory?, note: String): EzTransactionCreateRequest {
        require(delta != 0L)
        val type = when {
            category == null -> 1
            delta > 0 -> TX_TYPE_INCOME
            else -> TX_TYPE_EXPENSE
        }
        require(category == null || category.type == type - 1)
        val now = System.currentTimeMillis()
        return EzTransactionCreateRequest(
            type, category?.id ?: "0", now / 1000, TimeZone.getDefault().getOffset(now) / 60000,
            account.id, if (category == null) delta else Math.abs(delta),
            comment = note, clientSessionId = UUID.randomUUID().toString(), expectedBalance = raw.toString(),
        )
    }

    companion object {
        fun from(accounts: List<EzAccount>): List<EzBalance> {
            val byId = accounts.flatMap { listOf(it) + it.subAccounts.orEmpty() }.associateBy { it.id }
            return EzBookkeepingMapper.flattenAccounts(accounts).map {
                val source = byId.getValue(it.id)
                EzBalance(it, requireNotNull(source.balance).toLong(), source.isLiability, source.creditCycle)
            }
        }
    }
}

// Keep currencies together only in the summary. The account list follows the local picker.
internal fun List<EzBalance>.inLocalOrder(ids: List<String>): List<EzBalance> {
    val ranks = ids.withIndex().associate { it.value to it.index }
    return sortedBy {
        ranks[it.account.id] ?: if (ranks.isEmpty() && it.account.rawName == "微信零钱") -1 else Int.MAX_VALUE
    }
}
