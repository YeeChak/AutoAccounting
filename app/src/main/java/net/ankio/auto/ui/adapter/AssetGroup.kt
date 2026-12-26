package net.ankio.auto.ui.adapter

import net.ankio.auto.R
import org.ezbook.server.constant.AssetsType

internal enum class AssetGroup(val title: Int) {
    SAVINGS(R.string.asset_group_savings),
    CREDIT(R.string.asset_group_credit),
    CASH(R.string.asset_group_cash),
    WALLET(R.string.asset_group_wallet),
    INVESTMENT(R.string.asset_group_investment),
    RECEIVABLE(R.string.asset_group_receivable),
    NORMAL(R.string.type_normal),
    BORROWER(R.string.type_borrower),
    CREDITOR(R.string.type_creditor);

    companion object {
        private val walletBalances = setOf("微信零钱", "支付宝余额")

        fun resolve(type: AssetsType, ezCategory: Int?, name: String = ""): AssetGroup {
            if (type == AssetsType.NORMAL && (ezCategory == 4 || ezCategory == null) &&
                name.trim() in walletBalances
            ) return SAVINGS
            return fromCategory(type, ezCategory)
        }

        private fun fromCategory(type: AssetsType, ezCategory: Int?): AssetGroup = when (ezCategory) {
            1 -> CASH
            2, 8, 9 -> SAVINGS
            3, 5 -> CREDIT
            4 -> WALLET
            6 -> RECEIVABLE
            7 -> INVESTMENT
            else -> when (type) {
                AssetsType.NORMAL -> NORMAL
                AssetsType.CREDIT -> CREDIT
                AssetsType.BORROWER -> BORROWER
                AssetsType.CREDITOR -> CREDITOR
            }
        }
    }
}
