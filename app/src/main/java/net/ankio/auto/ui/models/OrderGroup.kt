/*
 * Copyright (C) 2024 ankio(ankio@ankio.net)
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

package net.ankio.auto.ui.models

import org.ezbook.server.db.model.BillInfoModel
import net.ankio.auto.ui.adapter.showsDestination
import net.ankio.auto.utils.BillTool
import org.ezbook.server.constant.BillType
import java.math.BigDecimal

data class OrderGroup(
    val date: String,
    val bills: List<BillInfoModel>
)

/** A day still looks like one card, but only its visible bills need views. */
data class BillRow(
    val bill: BillInfoModel,
    val heading: String? = null,
    val last: Boolean = false,
    val totals: Map<String, DayTotals> = emptyMap(),
)

data class DayTotals(val income: BigDecimal = BigDecimal.ZERO, val expense: BigDecimal = BigDecimal.ZERO)

// 与 BillInfoDao.getDailyTrend 一致，按原币种分别汇总。
private fun List<BillInfoModel>.dayTotals(): Map<String, DayTotals> = buildMap {
    for (bill in this@dayTotals) {
        if (bill.groupId != -1L || bill.hasFlag(BillInfoModel.FLAG_NOT_COUNT)) continue
        val currency = bill.currencyCode().uppercase()
        val total = get(currency) ?: DayTotals()
        val amount = bill.money.toBigDecimal()
        put(currency, when (bill.type) {
            BillType.Income -> total.copy(income = total.income + amount)
            BillType.Expend -> total.copy(expense = total.expense + amount)
            BillType.IncomeRefund -> total.copy(expense = total.expense - amount)
            else -> continue
        })
    }
    if (isEmpty() && this@dayTotals.isNotEmpty()) put(this@dayTotals.first().currencyCode(), DayTotals())
}

internal fun List<OrderGroup>.accountNames(): Set<String> = buildSet {
    for (group in this@accountNames) for (bill in group.bills) {
        if (bill.accountNameFrom.isNotBlank()) add(bill.accountNameFrom)
        if (bill.type.showsDestination() && bill.accountNameTo.isNotBlank()) add(bill.accountNameTo)
    }
}

internal fun List<OrderGroup>.billRows(account: String? = null, type: BillType? = null): List<BillRow> = buildList {
    for (group in this@billRows) {
        val bills = if (account == null && type == null) group.bills else group.bills.filter { bill ->
            (type == null || BillTool.getType(bill.type) == type) &&
                (account == null || bill.accountNameFrom == account ||
                    (bill.type.showsDestination() && bill.accountNameTo == account))
        }
        bills.forEachIndexed { index, bill ->
            add(BillRow(
                bill, group.date.takeIf { index == 0 }, index == bills.lastIndex,
                if (index == 0) bills.dayTotals() else emptyMap(),
            ))
        }
    }
}
