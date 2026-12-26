package net.ankio.auto.ui.adapter

import net.ankio.auto.ui.models.OrderGroup
import net.ankio.auto.ui.models.accountNames
import net.ankio.auto.ui.models.billRows
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.junit.Assert.*
import org.junit.Test

class BillRowTest {
    @Test fun totalsFollowVisibleBillsAndStayOnTheFirstRowOfEachDay() {
        val expense = BillInfoModel(type = BillType.Expend, money = 0.3, accountNameFrom = "A")
        val days = listOf(
            OrderGroup("12-20", listOf(
                expense, expense.copy(type = BillType.IncomeRefund, money = 0.1),
                expense.copy(type = BillType.Income, money = 3.0),
                expense.copy(type = BillType.Transfer), expense.copy(type = BillType.ExpendRepayment),
                expense.copy(flag = BillInfoModel.FLAG_NOT_COUNT), expense.copy(groupId = 12),
                expense.copy(currency = "USD"), expense.copy(accountNameFrom = "B"),
            )),
            OrderGroup("12-19", listOf(expense.copy(type = BillType.Transfer))),
        )
        val rows = days.billRows("A")
        val totals = rows.first().totals
        assertEquals("0.2", totals.getValue("CNY").expense.toPlainString())
        assertEquals("3.0", totals.getValue("CNY").income.toPlainString())
        assertEquals("0.3", totals.getValue("USD").expense.toPlainString())
        assertTrue(rows.drop(1).dropLast(1).all { it.totals.isEmpty() })
        assertEquals(0, rows.last().totals.getValue("CNY").expense.signum())
        assertEquals("0.3", days.billRows("A", BillType.Expend).first().totals.getValue("CNY").expense.toPlainString())
    }

    @Test fun accountFilterIncludesBothTransferEndsAndIgnoresHiddenDestinations() {
        val transfer = BillInfoModel(id = 1, type = BillType.Transfer, accountNameFrom = "A", accountNameTo = "B")
        val expense = BillInfoModel(id = 2, type = BillType.Expend, accountNameFrom = "A", accountNameTo = "旧值")
        val days = listOf(OrderGroup("12-19", listOf(transfer, expense, BillInfoModel())))
        assertEquals(setOf("A", "B"), days.accountNames())
        assertEquals(listOf(1L, 2L), days.billRows("A").map { it.bill.id })
        assertEquals(transfer, days.billRows("B").single().bill)
        assertTrue(days.billRows("旧值").isEmpty())
        assertEquals(transfer, days.billRows(type = BillType.Transfer).single().bill)
    }

    @Test fun combinedFiltersGroupSubtypesAndRebuildDayBoundaries() {
        val refund = BillInfoModel(type = BillType.IncomeRefund, accountNameFrom = "A")
        val repayment = BillInfoModel(type = BillType.ExpendRepayment, accountNameFrom = "A")
        val days = listOf(day("12-20", 4), OrderGroup("12-19", listOf(refund, repayment, refund.copy(accountNameFrom = "B"))))
        val row = days.billRows("A", BillType.Expend).single()
        assertSame(repayment, row.bill)
        assertEquals("12-19", row.heading)
        assertTrue(row.last)
        assertSame(refund, days.billRows("A", BillType.Income).single().bill)
        assertTrue(days.billRows("B", BillType.Expend).isEmpty())
    }

    private fun day(date: String, vararg ids: Long) =
        OrderGroup(date, ids.map { BillInfoModel(id = it) })

    @Test fun onlyTwoAccountTransactionsShowTheArrowAndDestination() {
        assertEquals(
            setOf(BillType.Transfer, BillType.ExpendLending, BillType.IncomeLending,
                BillType.ExpendRepayment, BillType.IncomeRepayment),
            BillType.entries.filter { it.showsDestination() }.toSet()
        )
    }

    @Test fun preserveOrderAndOnlyDecorateDayBoundaries() {
        val days = listOf(day("12-19", 4, 3, 2), day("12-18"), day("12-17", 1))
        val rows = days.billRows()
        assertEquals(listOf(4L, 3L, 2L, 1L), rows.map { it.bill.id })
        assertEquals(listOf("12-19", null, null, "12-17"), rows.map { it.heading })
        assertEquals(listOf(false, false, true, true), rows.map { it.last })
        assertSame(days.first().bills.first(), rows.first().bill)
    }

    @Test fun filteringOrDeletingFirstAndLastRowsMovesTheCorners() {
        val original = listOf(day("12-19", 3, 2, 1)).billRows()
        val remaining = listOf(day("12-19", 2)).billRows().single()
        assertEquals(original[1].bill.id, remaining.bill.id)
        assertEquals("12-19", remaining.heading)
        assertTrue(remaining.last)
        assertTrue(listOf(day("12-19")).billRows().isEmpty())
    }
}
