package net.ankio.auto.ui.components

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.ColorInt
import androidx.core.view.isVisible
import net.ankio.auto.R
import net.ankio.auto.databinding.ComponentCategoryIconMoreBinding
import net.ankio.auto.ui.theme.TileTone
import net.ankio.auto.ui.utils.CategoryArt
import net.ankio.auto.ui.utils.showCategory

/** A category glyph with a separate selection or disclosure badge. */
class CategoryIconMoreView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    private val binding = ComponentCategoryIconMoreBinding.inflate(LayoutInflater.from(context), this)
    private var tone: TileTone? = null

    internal fun bindIcon(art: CategoryArt) {
        binding.itemImageIcon.showCategory(art, tint = false)
        if (tone != art.symbol.tone) {
            tone = art.symbol.tone
            art.symbol.tone.applyBadge(binding.itemImageIcon)
        }
    }

    internal fun bindAdd() {
        tone = null
        val image = binding.itemImageIcon
        image.background = context.getDrawable(R.drawable.aa_icon_tile)
        TileTone.Blue.applyTo(image)
        image.setImageResource(R.drawable.float_add)
    }

    internal fun showSelection(selected: Boolean, expandable: Boolean) {
        binding.ivMore.isVisible = selected || expandable
        if (selected || expandable) {
            binding.ivMore.setImageResource(if (selected) R.drawable.aa_tick else R.drawable.aa_down)
        }
    }

    fun getIconView(): ImageView = binding.itemImageIcon

    /** Statistics use the same colour for the glyph and chart legend. */
    fun setColor(@ColorInt background: Int, @ColorInt foreground: Int) {
        val image = binding.itemImageIcon
        image.backgroundTintList = ColorStateList.valueOf(background)
        image.imageTintList = ColorStateList.valueOf(foreground)
    }
}


