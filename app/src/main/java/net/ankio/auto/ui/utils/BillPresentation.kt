package net.ankio.auto.ui.utils

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.text.scale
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

    /** A display-only hierarchy. The ledger still receives the unmodified category path. */
    fun categoryTitle(context: Context, name: String): CharSequence {
        val (primary, secondary) = categoryParts(name) ?: return name
        val stacked = context.resources.configuration.fontScale >= 1.3f
        return buildSpannedString {
            append(primary)
            color(context.getColor(R.color.aa_secondary)) {
                scale(0.82f) {
                    append(if (stacked) "\n" else "  ·  ")
                    append(secondary)
                }
            }
        }
    }

    internal fun categoryParts(name: String): Pair<String, String>? {
        // Keep hyphenated custom names intact. Only split paths produced by getCateName.
        val delimiter = " - "
        val index = name.indexOf(delimiter)
        if (index <= 0 || name.lastIndexOf(delimiter) != index) return null
        val parent = name.substring(0, index).trim()
        val child = name.substring(index + delimiter.length).trim()
        if (parent.isEmpty() || child.isEmpty()) return null
        return if (CategoryIcon.isGeneric(child)) parent to child else child to parent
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
