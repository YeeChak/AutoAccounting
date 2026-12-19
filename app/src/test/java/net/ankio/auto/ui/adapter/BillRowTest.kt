package net.ankio.auto.ui.adapter

import net.ankio.auto.ui.models.OrderGroup
import net.ankio.auto.ui.models.billRows
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.junit.Assert.*
import org.junit.Test

class BillRowTest {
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
