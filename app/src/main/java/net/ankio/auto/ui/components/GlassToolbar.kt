package net.ankio.auto.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.widget.ActionMenuView
import com.google.android.material.appbar.MaterialToolbar
import net.ankio.auto.R

/** One shared surface, with the toolbar retaining control of focus, overflow and search. */
class GlassToolbar(context: Context, attrs: AttributeSet?) : MaterialToolbar(context, attrs) {
    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        if (child is ActionMenuView) child.setBackgroundResource(R.drawable.aa_bar_actions)
    }
}
