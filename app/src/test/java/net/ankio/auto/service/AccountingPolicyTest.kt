package net.ankio.auto.service

import java.util.concurrent.Executors
import java.util.concurrent.Callable
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.tools.AccountClues
import org.ezbook.server.tools.DuplicateDetector
import org.ezbook.server.tools.MD5HashTable
import org.ezbook.server.tools.TransferRecognizer
import org.junit.Assert.*
import org.junit.Test

class AccountingPolicyTest {
    private val names = listOf("工商银行储蓄卡 1234", "建设银行 1234", "微信零钱", "支付宝余额")
    private val bill = BillInfoModel(id = 1, money = 20.0, type = BillType.Expend, shopName = "Store",
        accountNameFrom = "wallet", channel = "notice", time = 9000)

    @Test fun issuerAliasesAndWalletNamesRequireUniqueEvidence() {
        assertEquals(names[0], AccountClues.match("微信支付-工行(１２３４)", names))
        assertEquals(names[1], AccountClues.match("CCB 尾号 1234", names))
        assertEquals(names[2], AccountClues.match("微信支付-零钱", names))
        assertEquals(names[3], AccountClues.match("支付宝账户余额", names))
        assertNull(AccountClues.match("1234", names))
        assertNull(AccountClues.match("农行 1234", names))
        assertNull(AccountClues.match("工行 1234 5678", names))
        assertNull(AccountClues.match("工行 1234", listOf("工商银行 123456")))
        assertNull(AccountClues.match("微信支付", names))
    }

    @Test fun noAiGuessForGenericChannelsOrAmbiguousCards() {
        for (key in listOf("", "微信", "支付宝支付", "银行卡", "1234")) {
            assertTrue(AccountClues.candidates(key, names).isEmpty())
        }
        assertEquals(listOf(names[0]), AccountClues.candidates("工行储蓄卡", names))
        assertTrue(AccountClues.candidates("工行储蓄卡", names + "工行 5678").isEmpty())
    }

    @Test fun identicalAmountAndTimeDoNotOverrideContradictions() {
        val other = bill.copy(id = 2, channel = "ocr")
        assertTrue(DuplicateDetector.isDuplicate(bill, other))
        assertFalse(DuplicateDetector.isDuplicate(bill, other.copy(shopName = "Different")))
        assertFalse(DuplicateDetector.isDuplicate(bill, other.copy(accountNameFrom = "bank")))
        assertFalse(DuplicateDetector.isDuplicate(bill.copy(shopName = ""), other.copy(shopName = "")))
        assertFalse(DuplicateDetector.isDuplicate(bill, other.copy(currency = "USD")))
    }

    @Test fun crossChannelNeedsCorroboration() {
        val other = bill.copy(time = 10000, channel = "ocr")
        assertTrue(DuplicateDetector.isDuplicate(bill, other))
        assertFalse(DuplicateDetector.isDuplicate(bill, other.copy(channel = "notice")))
        assertFalse(DuplicateDetector.isDuplicate(bill, other.copy(accountNameFrom = "")))
        val first = bill.copy(channel = "NOTICE", ruleName = "AI 生成", shopItem = "Tea")
        val second = first.copy(channel = "OCR", time = 10000)
        assertTrue(DuplicateDetector.isDuplicate(first, second))
        assertFalse(DuplicateDetector.isDuplicate(first, second.copy(shopItem = "Cake")))
        assertFalse(DuplicateDetector.isDuplicate(first, second.copy(shopItem = "")))
    }

    @Test fun transferDoesNotRewriteSyncedOrConflictingBills() {
        val income = bill.copy(id = 2, type = BillType.Income, accountNameFrom = "card")
        assertTrue(TransferRecognizer.canCombine(bill, income))
        assertFalse(TransferRecognizer.canCombine(bill, income.copy(state = BillState.Synced)))
        assertFalse(TransferRecognizer.canCombine(bill, income.copy(accountNameFrom = "wallet")))
        assertFalse(TransferRecognizer.canCombine(bill, income.copy(type = BillType.Transfer,
            accountNameFrom = "other", accountNameTo = "card")))
    }

    @Test fun concurrentClaimsAdmitOnlyOneAndDoNotExtendExpiry() {
        var time = 100L
        val table = MD5HashTable(1000L) { time }
        val pool = Executors.newFixedThreadPool(6)
        try {
            val tasks = List(32) { Callable { table.claim("app:notice:body") } }
            assertEquals(1, pool.invokeAll(tasks).count { it.get() })
        } finally { pool.shutdownNow() }
        time += 900
        assertFalse(table.claim("app:notice:body"))
        assertTrue(table.claim("other:notice:body"))
        time += 101
        assertTrue(table.claim("app:notice:body"))
    }
}
