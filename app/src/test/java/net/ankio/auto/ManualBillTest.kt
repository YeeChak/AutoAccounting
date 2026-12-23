package net.ankio.auto

import net.ankio.auto.utils.isManual
import net.ankio.auto.utils.isValidManualAmount
import net.ankio.auto.utils.newManualBill
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.junit.Assert.*
import org.junit.Test

class ManualBillTest {
    @Test fun startsAsIndependentExpenseInSelectedBook() {
        val bill = newManualBill("日常", 123456789L)
        assertEquals("日常", bill.bookName)
        assertEquals(123456789L, bill.time)
        assertEquals(BillType.Expend, bill.type)
        assertEquals(0L, bill.id)
        assertEquals(-1L, bill.groupId)
        assertFalse(bill.auto)
        assertFalse(bill.money.isValidManualAmount())
    }

    @Test fun manualSourceSurvivesEditingAndDoesNotMatchOrdinaryBills() {
        val bill = newManualBill(" ")
        assertEquals(BillInfoModel().bookName, bill.bookName)
        assertTrue(bill.copy(id = 17, type = BillType.Income).isManual)
        assertFalse(BillInfoModel().isManual)
    }

    @Test fun onlyPositiveAmountsRepresentableInCentsAreAccepted() {
        listOf(0.01, 0.29, 12.3, 100.0).forEach { assertTrue(it.isValidManualAmount()) }
        listOf(0.0, -1.0, 0.001, 1.234, Double.NaN, Double.POSITIVE_INFINITY)
            .forEach { assertFalse(it.isValidManualAmount()) }
    }
}
