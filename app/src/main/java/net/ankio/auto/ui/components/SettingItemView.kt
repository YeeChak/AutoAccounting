package net.ankio.auto.ui.components

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.annotation.DrawableRes
import androidx.core.content.res.use
import com.google.android.material.color.MaterialColors
import com.google.android.material.elevation.SurfaceColors
import net.ankio.auto.R
import net.ankio.auto.databinding.ViewSettingItemBinding

class SettingItemView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val binding: ViewSettingItemBinding =
        ViewSettingItemBinding.inflate(LayoutInflater.from(context), this, true)

    init {


        // 获取自定义属性
        context.obtainStyledAttributes(attrs, R.styleable.SettingItemView).use {
                // 设置图标
                val iconRes = it.getResourceId(R.styleable.SettingItemView_settingIcon, 0)
                if (iconRes != 0) {
                    binding.settingIcon.setImageResource(iconRes)
                }

                // 设置标题
                binding.settingTitle.text = it.getString(R.styleable.SettingItemView_settingTitle)

                // 设置描述
                binding.settingDesc.text = it.getString(R.styleable.SettingItemView_settingDesc)

        }
        val surface = GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.radius)
            setColor(SurfaceColors.SURFACE_1.getColor(context))
        }
        val highlight = MaterialColors.getColor(this, android.R.attr.colorControlHighlight)
        binding.root.background = RippleDrawable(ColorStateList.valueOf(highlight), surface, null)
    }

    // 点击区域与圆角涟漪保持一致，不包含行间距。
    override fun setOnClickListener(l: OnClickListener?) {
        binding.root.setOnClickListener(l)
    }

    fun setTitle(title: String) {
        binding.settingTitle.text = title
    }

    fun setDesc(desc: String) {
        binding.settingDesc.text = desc
    }

    fun setIcon(@DrawableRes iconRes: Int) {
        binding.settingIcon.setImageResource(iconRes)
    }

}
