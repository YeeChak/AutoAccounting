package net.ankio.auto.ui.theme

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import androidx.annotation.ColorRes
import androidx.core.graphics.ColorUtils
import net.ankio.auto.R

/** Stable meaning across screens and languages. Colours come from the current day/night theme. */
enum class TileTone(
    @param:ColorRes val ink: Int,
    @param:ColorRes val surface: Int,
    @param:ColorRes private val pigment: Int,
) {
    Blue(R.color.aa_accent, R.color.aa_tint, R.color.aa_tile_blue),
    Green(R.color.aa_good, R.color.aa_good_bg, R.color.aa_tile_green),
    Amber(R.color.aa_warm, R.color.aa_warm_bg, R.color.aa_tile_amber),
    Violet(R.color.aa_violet, R.color.aa_violet_bg, R.color.aa_tile_violet),
    Rose(R.color.aa_rose, R.color.aa_rose_bg, R.color.aa_tile_rose),
    Quiet(R.color.aa_secondary, R.color.aa_quiet, R.color.aa_tile_quiet);

    internal fun badge(context: Context): GradientDrawable {
        val color = context.getColor(pigment)
        val depth = intArrayOf(
            ColorUtils.blendARGB(color, Color.WHITE, 0.32f),
            color,
            ColorUtils.blendARGB(color, Color.BLACK, 0.10f)
        )
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, depth).apply {
            val density = context.resources.displayMetrics.density
            cornerRadius = 11f * density
            setStroke((density + 0.5f).toInt(), 0x26ffffff)
        }
    }

    internal fun applyBadge(view: ImageView) {
        view.imageTintList = ColorStateList.valueOf(Color.WHITE)
        view.backgroundTintList = null
        view.background = badge(view.context)
    }

    fun applyTo(view: ImageView) {
        view.imageTintList = ColorStateList.valueOf(view.context.getColor(ink))
        view.backgroundTintList = ColorStateList.valueOf(view.context.getColor(surface))
    }
}
