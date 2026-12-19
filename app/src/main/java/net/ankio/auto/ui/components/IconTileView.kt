package net.ankio.auto.ui.components

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.res.use
import net.ankio.auto.R
import net.ankio.auto.ui.theme.TileTone

/** A single focusable shortcut, with one compound drawable instead of nested icon containers. */
class IconTileView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs) {
    init {
        gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
        textSize = 12f
        setTextColor(context.getColor(R.color.aa_ink))
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        compoundDrawablePadding = dp(5)
        setPadding(dp(1), dp(7), dp(1), dp(7))
        isFocusable = true
        background = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            .use { it.getDrawable(0) }
        if (attrs != null) context.obtainStyledAttributes(attrs, R.styleable.IconTileView).use {
            text = it.getString(R.styleable.IconTileView_tileLabel)
            val res = it.getResourceId(R.styleable.IconTileView_tileIcon, 0)
            if (res != 0) setIcon(res, TileTone.Blue)
        }
    }

    fun setIcon(@DrawableRes icon: Int, tone: TileTone) {
        val plate = GradientDrawable().apply {
            cornerRadius = dp(13).toFloat()
            setColor(context.getColor(tone.surface))
        }
        val glyph = AppCompatResources.getDrawable(context, icon)?.mutate() ?: return
        glyph.setTint(context.getColor(tone.ink))
        val size = dp(38)
        val inset = dp(8)
        val image = LayerDrawable(arrayOf(plate, glyph)).apply {
            setLayerInset(1, inset, inset, inset, inset)
            setBounds(0, 0, size, size)
        }
        setCompoundDrawablesRelative(null, image, null, null)
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()
}

