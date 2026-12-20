package net.ankio.auto.ui.dialog.components

import net.ankio.auto.utils.BillTool
import org.ezbook.server.constant.BillType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptSubtypeTest {
    private fun visible(main: BillType, reimbursement: Boolean, debt: Boolean) =
        ReceiptSubtype.entries.filter { it.isAvailable(main, reimbursement, debt) }.map { it.type }

    @Test
    fun basicExpensesAndTransfersNeedNoChoicesButRefundRemainsAvailable() {
        assertTrue(visible(BillType.Expend, false, false).isEmpty())
        assertEquals(listOf(BillType.IncomeRefund), visible(BillType.Income, false, false))
        assertTrue(visible(BillType.Transfer, true, true).isEmpty())
    }

    @Test
    fun reimbursementAndDebtTogglesAreIndependent() {
        assertEquals(listOf(BillType.ExpendReimbursement), visible(BillType.Expend, true, false))
        assertEquals(listOf(BillType.ExpendLending, BillType.ExpendRepayment), visible(BillType.Expend, false, true))
        assertEquals(
            listOf(BillType.IncomeReimbursement, BillType.IncomeRepayment, BillType.IncomeLending, BillType.IncomeRefund),
            visible(BillType.Income, true, true)
        )
    }

    @Test
    fun everySubtypeBelongsToExactlyOneMainType() {
        val options = ReceiptSubtype.entries
        assertEquals(options.size, options.distinctBy { it.id }.size)
        assertEquals(BillType.entries.filter { BillTool.getType(it) != it }.toSet(), options.map { it.type }.toSet())
        for (option in options) {
            val main = BillTool.getType(option.type)
            assertTrue(option.isAvailable(main, reimbursement = true, debt = true))
            val other = if (main == BillType.Expend) BillType.Income else BillType.Expend
            assertTrue(!option.isAvailable(other, reimbursement = true, debt = true))
        }
    }
}
