package net.ankio.auto.ui.utils

import androidx.annotation.StringRes
import net.ankio.auto.R
import net.ankio.auto.utils.BillTool
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import java.text.NumberFormat
import java.util.Locale

/** Shared by the recognition preview, editable receipt and save confirmation. */
internal object BillPresentation {
    @StringRes
    fun typeLabel(type: BillType) = when (BillTool.getType(type)) {
        BillType.Income -> R.string.float_income
        BillType.Transfer -> R.string.float_transfer
        else -> R.string.float_expend
    }

    /** Kept by the adapter on the UI thread. Don't round high-precision ledger entries. */
    fun listNumbers(locale: Locale = Locale.getDefault()): NumberFormat =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 340
        }

    fun amount(bill: BillInfoModel, locale: Locale = Locale.getDefault()): String {
        val code = runCatching { bill.currencyCode().uppercase(Locale.ROOT) }.getOrNull()
        val unit = when {
            code == "CNY" -> "¥"
            code != null && code.length in 3..8 && code.all { it in 'A'..'Z' } -> "$code\u00A0"
            else -> ""
        }
        val number = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 8
        }
        return unit + number.format(bill.money)
    }
}
