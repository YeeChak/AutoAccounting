package net.ankio.auto.ui.theme

import android.content.res.ColorStateList
import android.widget.ImageView
import androidx.annotation.ColorRes
import net.ankio.auto.R

/** Stable meaning across screens and languages. Colours come from the current day/night theme. */
enum class TileTone(@param:ColorRes val ink: Int, @param:ColorRes val surface: Int) {
    Blue(R.color.aa_accent, R.color.aa_tint),
    Green(R.color.aa_good, R.color.aa_good_bg),
    Amber(R.color.aa_warm, R.color.aa_warm_bg),
    Violet(R.color.aa_violet, R.color.aa_violet_bg),
    Rose(R.color.aa_rose, R.color.aa_rose_bg),
    Quiet(R.color.aa_secondary, R.color.aa_quiet);

    fun applyTo(view: ImageView) {
        view.imageTintList = ColorStateList.valueOf(view.context.getColor(ink))
        view.backgroundTintList = ColorStateList.valueOf(view.context.getColor(surface))
    }
}
