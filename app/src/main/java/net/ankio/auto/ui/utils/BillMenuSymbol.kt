package net.ankio.auto.ui.utils

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import net.ankio.auto.R
import net.ankio.auto.ui.theme.TileTone
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.constant.BillType

internal fun billMenuSymbol(
    type: BillType,
    expenseRed: Boolean = PrefManager.isExpenseRed,
    incomeUp: Boolean = PrefManager.isIncomeUp,
): MenuSymbol {
    if (type == BillType.Transfer) return MenuSymbol(R.drawable.aa_transfer)
    val income = type == BillType.Income
    return MenuSymbol(
        if (income == incomeUp) R.drawable.aa_move_up else R.drawable.aa_move_down,
        if (income == expenseRed) TileTone.Green else TileTone.Rose
    )
}

/** High contrast on the blue amount panels while keeping the user's direction and color. */
internal fun Context.billIndicator(type: BillType, sizeDp: Int): Drawable? {
    val symbol = billMenuSymbol(type)
    val size = (resources.displayMetrics.density * sizeDp + 0.5f).toInt()
    return AppCompatResources.getDrawable(this, symbol.icon)?.mutate()?.apply {
        setBounds(0, 0, size, size)
        setTint(ColorUtils.blendARGB(getColor(symbol.tone.ink), Color.WHITE, 0.72f))
    }
}
