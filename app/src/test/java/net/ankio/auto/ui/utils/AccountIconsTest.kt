package net.ankio.auto.ui.utils

import net.ankio.auto.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountIconsTest {
    @Test
    fun sameBankAcrossPickerAndDecoratedBillLabels() {
        listOf(
            "中国工商银行", "工商银行储蓄卡（1234）", "工行·信用卡", "ICBC 1234",
            "借记卡 - icbc (CNY) #1234", "微信支付（工商银行储蓄卡）",
        ).forEach { assertEquals(it, R.drawable.aa_account_icbc, AccountIcons.forName(it)) }
    }

    @Test
    fun commonBanksKeepTheirDistinctSymbols() {
        val samples = mapOf(
            "农业银行" to R.drawable.aa_account_abc,
            "中国银行" to R.drawable.aa_account_boc,
            "建行储蓄卡" to R.drawable.aa_account_ccb,
            "招商银行" to R.drawable.aa_account_cmb,
            "交通银行" to R.drawable.aa_account_bocom,
            "中国邮政储蓄银行" to R.drawable.aa_account_psbc,
            "中信银行" to R.drawable.aa_account_citic,
            "上海浦东发展银行" to R.drawable.aa_account_spdb,
            "齐鲁银行" to R.drawable.aa_account_qlb,
        )
        samples.forEach { (name, icon) -> assertEquals(name, icon, AccountIcons.forName(name)) }
    }

    @Test
    fun walletsAndCampusAreSeparateEvenWhenUsedTogether() {
        assertEquals(R.drawable.aa_account_wechat, AccountIcons.forName("微信零钱"))
        assertEquals(R.drawable.aa_account_alipay, AccountIcons.forName("支付宝余额"))
        assertEquals(R.drawable.aa_account_campus, AccountIcons.forName("微信充值校园卡"))
        assertEquals(R.drawable.aa_account_campus, AccountIcons.forName("校园一卡通"))
        assertEquals(R.drawable.aa_account_cash, AccountIcons.forName("现金"))
    }

    @Test
    fun noGuessesFromDigitsFragmentsOrMultipleBanks() {
        listOf("", "1234", "零钱", "CMBC", "ABCDEF", "加工行业备用金").forEach {
            assertEquals(it, R.drawable.default_asset, AccountIcons.forName(it))
        }
        assertEquals(R.drawable.aa_account_card, AccountIcons.forName("储蓄卡（1234）"))
        assertEquals(R.drawable.aa_account_card, AccountIcons.forName("工行 - 招商银行"))
    }

    @Test
    fun onlyBundledPickerIconsAreReplaced() {
        val file = "ic_bank_gongshang.png"
        assertEquals(R.drawable.aa_account_icbc, AccountIcons.bundled("http://res3.qianjiapp.com/$file"))
        assertNull(AccountIcons.bundled("https://example.invalid/$file"))
        assertNull(AccountIcons.bundled("http://res3.qianjiapp.com/other.png"))
        assertNull(AccountIcons.bundled("data:image/png;base64,AA=="))
    }
}
