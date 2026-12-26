package net.ankio.auto.ui.adapter

import org.ezbook.server.constant.AssetsType
import org.junit.Assert.assertEquals
import org.junit.Test

class AssetGroupTest {
    @Test fun onlySpendableWalletBalancesUseTheSavingsLabel() {
        assertEquals(AssetGroup.SAVINGS, AssetGroup.resolve(AssetsType.NORMAL, 4, "微信零钱"))
        assertEquals(AssetGroup.SAVINGS, AssetGroup.resolve(AssetsType.NORMAL, 4, "支付宝余额"))
        assertEquals(AssetGroup.WALLET, AssetGroup.resolve(AssetsType.NORMAL, 4, "校园卡"))
        assertEquals(AssetGroup.INVESTMENT, AssetGroup.resolve(AssetsType.NORMAL, 7, "支付宝余额宝"))
        assertEquals(AssetGroup.CREDIT, AssetGroup.resolve(AssetsType.CREDIT, 3, "信用卡"))
    }

    @Test fun categoriesAndLocalFallbacks() {
        assertEquals(
            listOf(AssetGroup.CASH, AssetGroup.SAVINGS, AssetGroup.CREDIT, AssetGroup.WALLET,
                AssetGroup.CREDIT, AssetGroup.RECEIVABLE, AssetGroup.INVESTMENT,
                AssetGroup.SAVINGS, AssetGroup.SAVINGS),
            (1..9).map { AssetGroup.resolve(AssetsType.NORMAL, it) }
        )
        assertEquals(AssetGroup.NORMAL, AssetGroup.resolve(AssetsType.NORMAL, null))
        assertEquals(AssetGroup.CREDIT, AssetGroup.resolve(AssetsType.CREDIT, 99))
        assertEquals(AssetGroup.BORROWER, AssetGroup.resolve(AssetsType.BORROWER, null))
        assertEquals(AssetGroup.CREDITOR, AssetGroup.resolve(AssetsType.CREDITOR, null))
    }
}
