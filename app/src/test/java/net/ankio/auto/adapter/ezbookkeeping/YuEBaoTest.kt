package net.ankio.auto.adapter.ezbookkeeping

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class YuEBaoTest {
    @Test fun labelsAndCommas() {
        val scan = YuEBaoScan.parse("余额宝 总金额（元） 5,003.26 昨日收益(元) +0.20 累计收益 19.60")!!
        assertEquals(500326L, scan.balance)
        assertEquals(20L, scan.yesterday)
    }

    @Test fun alipaySummaryNodesKeepLabelsPairedWithAmounts() {
        val scan = YuEBaoScan.parse("昨日收益+0.20元 总金额5,003.26元 余额宝")!!
        assertEquals(500326L, scan.balance)
        assertEquals(20L, scan.yesterday)
    }

    @Test fun maskedAndAmbiguousAmountsRequireReview() {
        val scan = YuEBaoScan.parse("余额宝 总金额 **** 昨日收益 0.1234%")!!
        assertNull(scan.balance)
        assertNull(scan.yesterday)
        assertNull(YuEBaoScan.parse("余额宝 总金额 1.00 总金额 2.00 昨日收益 1.00")!!.balance)
    }

    @Test fun leavePaymentAndOtherFundScreensAlone() {
        assertNull(YuEBaoScan.parse("支付成功 余额宝 总金额 5.00 昨日收益 0.20"))
        assertNull(YuEBaoScan.parse("其他产品 总金额 5.00 昨日收益 0.20"))
        assertNull(YuEBaoScan.parse("余额宝 收益明细 昨日收益 0.20"))
    }

    @Test fun duplicateRequiresSameDateAccountAndIncome() {
        val day = LocalDate.of(2026, 1, 1)
        val row = EzTransactionItem("1", TX_TYPE_INCOME, sourceAccountId = "2", comment = yieldNote(day))
        assertTrue(listOf(row).hasYield("2", day))
        assertFalse(listOf(row).hasYield("3", day))
        assertFalse(listOf(row).hasYield("2", day.minusDays(1)))
        assertFalse(listOf(row.copy(type = TX_TYPE_EXPENSE)).hasYield("2", day))
    }
}
