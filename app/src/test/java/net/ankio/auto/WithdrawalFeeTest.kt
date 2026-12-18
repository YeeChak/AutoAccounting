package net.ankio.auto

import org.ezbook.server.tools.normalizeWithdrawalFee
import org.ezbook.server.tools.withTransferFeeConvention
import org.junit.Assert.assertEquals
import org.junit.Test

class WithdrawalFeeTest {
    @Test fun supplementsOnlyTemplatesMissingTheFeeConvention() {
        val original = "校园卡充值按转账，默认 fee=0"
        val prompt = withTransferFeeConvention(original)
        assertEquals(original, prompt.substringBefore('\n'))
        assertEquals(true, prompt.contains("fee=-0.10"))
        assertEquals(prompt, withTransferFeeConvention(prompt))
        assertEquals("自定义格式", withTransferFeeConvention("自定义格式"))
    }

    @Test fun withdrawalChargeIsNegative() {
        val text = "微信零钱提现到储蓄卡\n手续费：￥0.10"
        assertEquals(-0.1, normalizeWithdrawalFee(text, 0.1), 0.0)
        assertEquals(-0.1, normalizeWithdrawalFee(text, -0.1), 0.0)
        assertEquals(-0.1, normalizeWithdrawalFee("提现 服务费\n0.1元", 0.1), 0.0)
    }

    @Test fun leavesDiscountsAndAmbiguousAmountsUnchanged() {
        for (text in listOf("提现手续费优惠0.1", "提现手续费0.1 已减免", "提现手续费0.1%",
            "提现手续费0.11", "提现手续费0.1 服务费0.2", "转账手续费0.1", "")) {
            assertEquals(text, 0.1, normalizeWithdrawalFee(text, 0.1), 0.0)
        }
    }
}
