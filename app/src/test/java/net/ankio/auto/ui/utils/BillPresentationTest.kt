package net.ankio.auto.ui.utils

import net.ankio.auto.R
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class BillPresentationTest {
    @Test
    fun showTheSpecificNameFirstWithoutChangingCustomNames() {
        assertEquals("午餐" to "食品餐饮", BillPresentation.categoryParts("食品餐饮 - 午餐"))
        assertEquals("公共交通" to "出行交通", BillPresentation.categoryParts("出行交通 - 公共交通"))
        assertEquals("日常消费" to "未细分", BillPresentation.categoryParts("日常消费 - 未细分"))
        assertEquals(null, BillPresentation.categoryParts("Wi-Fi"))
        assertEquals(null, BillPresentation.categoryParts("早餐 - 午餐 - 晚餐"))
        assertEquals(null, BillPresentation.categoryParts("午餐"))
    }

    @Test fun showsPrincipalAndPreservesPrecision() {
        val transfer = BillInfoModel(money = 1200.0, fee = -0.1, type = BillType.Transfer)
        assertEquals("¥1,200.00", BillPresentation.amount(transfer, Locale.CHINA))
        assertEquals("¥1,200.00", BillPresentation.amount(transfer.copy(fee = 0.0), Locale.CHINA))
        assertEquals("¥0.025", BillPresentation.amount(transfer.copy(money = 0.025), Locale.CHINA))
    }

    @Test fun formatsCurrencyCodeAndRespectsLocale() {
        val bill = BillInfoModel(currency = "USD", money = 9.5)
        assertEquals("USD\u00A09.50", BillPresentation.amount(bill, Locale.US))
        assertEquals("USD\u00A09,50", BillPresentation.amount(bill, Locale.GERMANY))
    }

    @Test fun listPricesAlignDecimalsWithoutHidingSmallAmounts() {
        val numbers = BillPresentation.listNumbers(Locale.CHINA)
        assertEquals("1,200.00", numbers.format(1200.0))
        assertEquals("26.50", numbers.format(26.5))
        assertEquals("0.025", numbers.format(0.025))
        assertEquals("0.000000012", numbers.format(0.000000012))
        assertEquals("1.200,40", BillPresentation.listNumbers(Locale.GERMANY).format(1200.4))
    }

    @Test fun usesTheSameMainTypeForAllReceiptSurfaces() {
        assertEquals(R.string.float_income, BillPresentation.typeLabel(BillType.IncomeRefund))
        assertEquals(R.string.float_expend, BillPresentation.typeLabel(BillType.ExpendLending))
        assertEquals(R.string.float_transfer, BillPresentation.typeLabel(BillType.Transfer))
    }

    @Test fun malformedCurrencyNeverLeaksRawDataIntoThePopup() {
        val bill = BillInfoModel(currency = "{invalid", money = 2.0)
        assertEquals("2.00", BillPresentation.amount(bill, Locale.US))
    }
}
