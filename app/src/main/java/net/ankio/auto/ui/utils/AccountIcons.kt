package net.ankio.auto.ui.utils

import androidx.annotation.DrawableRes
import net.ankio.auto.R

/** Presentation only. Account names, IDs and sync mappings are never inferred from a logo. */
internal object AccountIcons {
    private class Bank(
        @get:DrawableRes val icon: Int,
        val legacyFile: String,
        vararg val names: String,
    )

    private val banks = listOf(
        Bank(R.drawable.aa_account_icbc, "ic_bank_gongshang.png", "工商银行", "工行", "ICBC"),
        Bank(R.drawable.aa_account_abc, "ic_bank_nongye.png", "农业银行", "农行", "ABC"),
        Bank(R.drawable.aa_account_boc, "ic_bank_zhongguo.png", "中国银行", "中行", "BOC"),
        Bank(R.drawable.aa_account_ccb, "ic_bank_jianshe.png", "建设银行", "建行", "CCB"),
        Bank(R.drawable.aa_account_cmb, "ic_bank_zhaoshang.png", "招商银行", "招行", "CMB"),
        Bank(R.drawable.aa_account_bocom, "ic_bank_jiaotong.png", "交通银行", "交行", "BOCOM", "BCM"),
        Bank(R.drawable.aa_account_psbc, "ic_bank_youzheng2.png", "邮政储蓄", "邮储", "PSBC"),
        Bank(R.drawable.aa_account_citic, "bank_zhongxin.png", "中信银行", "中信信用卡", "CITIC"),
        Bank(R.drawable.aa_account_spdb, "ic_bank_pufa.png", "浦发银行", "浦东发展银行", "浦发", "SPDB"),
        Bank(R.drawable.aa_account_qlb, "ic_bank_qilu.png", "齐鲁银行", "QLB"),
    )

    @DrawableRes
    fun forName(name: String): Int {
        if (name.isBlank()) return R.drawable.default_asset
        val label = name.trim().uppercase()
        // A payment channel may prefix the actual bank. Two different banks are ambiguous.
        var bankIcon = 0
        for (bank in banks) {
            if (bank.names.none { label.hasAlias(it) }) continue
            if (bankIcon != 0) return R.drawable.aa_account_card
            bankIcon = bank.icon
        }
        if (bankIcon != 0) return bankIcon
        return when {
            "校园卡" in label || "校园一卡通" in label || "学生卡" in label -> R.drawable.aa_account_campus
            "微信" in label || "零钱通" in label || label.hasAlias("WECHAT") ||
                label.hasAlias("WECHATPAY") -> R.drawable.aa_account_wechat
            "支付宝" in label || "余额宝" in label || label.hasAlias("ALIPAY") -> R.drawable.aa_account_alipay
            "银行" in label || "借记卡" in label || "储蓄卡" in label || "信用卡" in label -> R.drawable.aa_account_card
            label == "现金" || label == "CASH" -> R.drawable.aa_account_cash
            else -> R.drawable.default_asset
        }
    }

    private fun String.hasAlias(alias: String): Boolean {
        val index = indexOf(alias)
        if (index < 0) return false
        if (alias.first() in 'A'..'Z') {
            // CMB must not match a different bank code such as CMBC.
            return getOrNull(index - 1) !in 'A'..'Z' && getOrNull(index + alias.length) !in 'A'..'Z'
        }
        return alias.length > 2 || index == 0 || !this[index - 1].isLetter()
    }

    /** Only substitute built-in picker URLs that have a bundled equivalent. */
    @DrawableRes
    fun bundled(icon: String): Int? {
        if (!icon.startsWith(LEGACY_BASE)) return null
        return when (val file = icon.removePrefix(LEGACY_BASE)) {
            "assetv2/asset_icon_weixin.png" -> R.drawable.aa_account_wechat
            "assetv2/asset_icon_alipay2.png" -> R.drawable.aa_account_alipay
            "assetv2/asset_icon_cash.png" -> R.drawable.aa_account_cash
            "assetv2/asset_icon_card.png" -> R.drawable.aa_account_card
            else -> banks.firstOrNull { it.legacyFile == file }?.icon
        }
    }

    private const val LEGACY_BASE = "http://res3.qianjiapp.com/"
}
