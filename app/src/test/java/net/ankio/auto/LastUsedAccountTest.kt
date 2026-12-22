package net.ankio.auto

import kotlinx.coroutines.runBlocking
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.tools.fillMissingAccount
import org.junit.Assert.assertEquals
import org.junit.Test

class LastUsedAccountTest {
    @Test fun prefersLastLunchWithoutLearningAMapping() = runBlocking {
        val bill = BillInfoModel(type = BillType.Expend, cateName = "午餐")
        bill.fillMissingAccount({ true }) { if (it == "午餐") "微信" else "银行卡" }
        assertEquals("微信", bill.accountNameFrom)
        assertEquals("", bill.rawAccountNameFrom)
    }

    @Test fun fallsBackToRecentAccountAndLeavesEmptyWithoutHistory() = runBlocking {
        val bill = BillInfoModel(type = BillType.Income, cateName = "工资")
        bill.fillMissingAccount({ false }) { error("未启用账户时不查询") }
        bill.fillMissingAccount({ true }) { null }
        assertEquals("", bill.accountNameFrom)
        bill.fillMissingAccount({ true }) { if (it == null) "银行卡" else null }
        assertEquals("银行卡", bill.accountNameFrom)
    }

    @Test fun skipsRecognizedAccountsAndSpecialTransactions() = runBlocking {
        val bill = BillInfoModel(type = BillType.Expend)
        listOf(
            bill.copy(accountNameFrom = "支付宝"),
            bill.copy(rawAccountNameFrom = "尾号1234"),
            bill.copy(type = BillType.Income, accountNameTo = "微信"),
            bill.copy(type = BillType.Transfer),
            bill.copy(type = BillType.IncomeRefund),
            bill.copy(type = BillType.ExpendRepayment)
        ).forEach { it.fillMissingAccount { error("不应查询历史账户") } }
    }
}
