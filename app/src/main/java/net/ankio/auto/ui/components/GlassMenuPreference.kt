package net.ankio.auto.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.preference.ListPreference
import androidx.preference.PreferenceViewHolder
import net.ankio.auto.R
import net.ankio.auto.ui.utils.ListPopupUtilsGeneric
import java.lang.ref.WeakReference

/** Keep ListPreference's persistence and change listeners, with the same menu as the bill editor. */
class GlassMenuPreference(context: Context, attrs: AttributeSet?) : ListPreference(context, attrs) {
    private var anchor: WeakReference<View>? = null

    init {
        widgetLayoutResource = R.layout.aa_preference_menu
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val row = holder.itemView
        anchor = WeakReference(row.findViewById<View>(android.R.id.empty) ?: row)
    }

    override fun onClick() {
        val host = anchor?.get()?.takeIf { it.isAttachedToWindow && it.isShown }
            ?: return super.onClick()
        val items = preferenceChoices(entries, entryValues) ?: return super.onClick()
        ListPopupUtilsGeneric.create<String>(host.context)
            .setAnchor(host)
            .setList(items)
            .apply { value?.let { setSelectedValue(it) } }
            .setOnItemClick { _, _, choice ->
                if (isEnabled && choice != value && callChangeListener(choice)) value = choice
            }
            .show()
    }
}

// Localized labels may coincide. Fall back to Android's index-based dialog in that case.
internal fun preferenceChoices(
    labels: Array<out CharSequence>?,
    values: Array<out CharSequence>?,
): Map<String, String>? {
    if (labels.isNullOrEmpty() || values == null || labels.size != values.size) return null
    val options = linkedMapOf<String, String>()
    labels.forEachIndexed { i, label ->
        if (options.put(label.toString(), values[i].toString()) != null) return null
    }
    return options
}
