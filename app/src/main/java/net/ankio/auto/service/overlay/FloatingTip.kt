/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package net.ankio.auto.service.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.CountDownTimer
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import androidx.core.widget.ImageViewCompat
import android.widget.ProgressBar
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import net.ankio.auto.R
import net.ankio.auto.ui.utils.BillPresentation
import net.ankio.auto.App
import net.ankio.auto.databinding.FloatTipBinding
import net.ankio.auto.databinding.FloatTipLeftBinding
import net.ankio.auto.databinding.FloatTipTopBinding
import net.ankio.auto.http.api.BookNameAPI
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.components.IconView
import net.ankio.auto.ui.utils.setAssetIconByName
import net.ankio.auto.ui.utils.setCategoryIcon
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.db.model.BillInfoModel

/**
 * 浮动提示视图控制器
 *
 * 职责：
 * - 负责浮窗的构建、展示、交互与销毁
 * - 对外暴露事件回调：点击、长按、超时
 *
 * 设计：
 * - 保持最少状态：仅持有视图绑定、窗口参数与计时器
 * - 不关心业务决策，由上层通过回调处理
 */
class FloatingTip(
    private val context: Context,
    private val windowManager: WindowManager
) {
    /** 浮窗视图绑定（右侧），按需延迟创建 */
    private val rightBinding: FloatTipBinding by lazy {
        FloatTipBinding.inflate(LayoutInflater.from(context))
    }

    /** 浮窗视图绑定（左侧），按需延迟创建（独立布局） */
    private val leftBinding: FloatTipLeftBinding by lazy {
        FloatTipLeftBinding.inflate(LayoutInflater.from(context))
    }

    /** 浮窗视图绑定（顶部），按需延迟创建（通知样式布局） */
    private val topBinding: FloatTipTopBinding by lazy {
        FloatTipTopBinding.inflate(LayoutInflater.from(context))
    }

    /** 简单适配器：统一访问左右绑定的公共视图元素 */
    private data class BindingAdapter(
        val root: View,
        val logo: View,
        val moneyView: android.widget.TextView,
        val timeView: android.widget.TextView? = null,           // 倒计时文字（仅顶部布局）
        val countdownProgress: ProgressBar? = null, // 倒计时环进度（仅左右布局）
        val categoryView: android.widget.TextView? = null,       // 分类名称（仅顶部布局）
        val remarkView: android.widget.TextView? = null,         // 备注（仅顶部布局）
        val assetView: IconView? = null,                         // 资产视图（仅顶部布局）
    )

    /**
     * 获取当前应使用的绑定适配器
     * 根据位置配置返回对应的绑定（左侧、右侧或顶部）
     */
    private fun currentBinding(position: String): BindingAdapter {
        return when (position) {
            "right" -> BindingAdapter(
                root = rightBinding.root,
                logo = rightBinding.logo,
                moneyView = rightBinding.money,
                countdownProgress = rightBinding.countdownProgress,
            )

            "top" -> BindingAdapter(
                root = topBinding.root,
                logo = topBinding.logo,
                moneyView = topBinding.money,
                timeView = topBinding.time,
                categoryView = topBinding.category,
                remarkView = topBinding.remark,
                assetView = topBinding.asset,
            )

            else -> BindingAdapter(
                root = leftBinding.root,
                logo = leftBinding.logo,
                moneyView = leftBinding.money,
                countdownProgress = leftBinding.countdownProgress,
            )
        }
    }

    /** 计时器：控制超时自动触发 */
    private var countDownTimer: CountDownTimer? = null

    private var active: BindingAdapter? = null
    private var icons: Job? = null

    /**
     * 浮窗事件类型
     */
    sealed interface Event {
        data object Click : Event
        data object LongClick : Event
        data object Timeout : Event
    }

    /**
     * 浮窗是否正在显示（任一布局已附加到窗口）
     */
    fun isVisible(): Boolean = active?.root?.isAttachedToWindow == true

    /**
     * 更新浮窗展示内容（用于重复账单合并时刷新显示）
     *
     * @param bill 更新后的账单信息
     */
    fun updateContent(bill: BillInfoModel) {
        if (!isVisible()) return
        Logger.d("更新浮动提示内容: ${bill.id}")
        active?.let { bindBillData(it, bill) }
    }

    /**
     * 将账单数据绑定到视图
     */
    private fun bindBillData(b: BindingAdapter, bill: BillInfoModel) {
        icons?.cancel()
        val iconJob = SupervisorJob()
        icons = iconJob
        val color = ContextCompat.getColor(context, BillTool.getColor(BillTool.getType(bill.type)))
        b.moneyView.text = BillPresentation.amount(bill)
        b.moneyView.setTextColor(color)
        val label = context.getString(BillPresentation.typeLabel(bill.type))
        val category = bill.cateName.ifBlank { context.getString(R.string.bill_uncategorized) }
        b.categoryView?.text = context.getString(R.string.bill_amount_label, label, category)
        b.remarkView?.text = bill.remark
        b.remarkView?.visibility = if (bill.remark.isNotEmpty()) View.VISIBLE else View.GONE

        b.assetView?.let { assetView ->
            if (PrefManager.featureAssetManage && bill.accountNameFrom.isNotEmpty()) {
                assetView.visibility = View.VISIBLE
                assetView.setText(bill.accountNameFrom)
                App.launch(iconJob) {
                    assetView.imageView().setAssetIconByName(bill.accountNameFrom)
                }
            } else {
                assetView.visibility = View.GONE
            }
        }

        // 分类图标：左右布局按账单类型着色，顶部布局使用 XML 中的 colorOnPrimary
        val logoImageView = (b.logo as? ViewGroup)?.getChildAt(0) as? ImageView
        if (logoImageView != null) {
            logoImageView.setImageResource(R.drawable.aa_receipt)
            if (bill.cateName.isBlank()) return
            if (b.categoryView == null) {
                // 左右布局：按支出/收入类型着色
                ImageViewCompat.setImageTintList(
                    logoImageView,
                    android.content.res.ColorStateList.valueOf(color)
                )
            }
            App.launch(iconJob) {
                val book = BookNameAPI.getBook(bill.bookName)
                logoImageView.setCategoryIcon(
                    name = bill.cateName,
                    bookId = book.remoteId,
                    type = bill.type.name
                )
            }
        }
    }

    /**
     * 展示浮窗
     *
     * @param bill 账单信息
     * @param onEvent 事件回调（点击、长按、超时）
     */
    fun show(
        bill: BillInfoModel,
        onEvent: (Event) -> Unit
    ) {
        Logger.d("为账单显示浮动提示: ${bill.id}")

        dismiss()
        val position = PrefManager.floatGravityPosition
        val b = currentBinding(position)
        active = b

        // 1) 填充展示数据
        bindBillData(b, bill)
        val totalMillis = PrefManager.floatTimeoutOff * 1000L
        // 顶部：显示倒计时文字；左右：红线环从满到空
        var displayedSeconds = totalMillis / 1000
        b.timeView?.text = String.format("%ss", displayedSeconds)
        b.countdownProgress?.apply {
            max = 100
            progress = 100
        }

        // 2) 准备计时器
        countDownTimer?.cancel()
        val interval = if (b.countdownProgress == null) 1_000L else 100L
        countDownTimer = object : CountDownTimer(totalMillis, interval) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = (millisUntilFinished + 999) / 1000
                if (seconds != displayedSeconds) {
                    b.timeView?.text = String.format("%ss", seconds)
                    displayedSeconds = seconds
                }
                // 红线环：剩余时间占比，从 100 逐渐减到 0
                b.countdownProgress?.progress = (millisUntilFinished * 100 / totalMillis).toInt()
            }

            override fun onFinish() {
                if (active !== b) return
                dismiss()
                onEvent(Event.Timeout)
            }
        }

        // 3) 交互事件
        b.root.setOnClickListener {
            if (active !== b) return@setOnClickListener
            dismiss()
            onEvent(Event.Click)
        }
        b.root.setOnLongClickListener {
            if (active !== b) return@setOnLongClickListener true
            dismiss()
            onEvent(Event.LongClick)
            true
        }

        // 4) 添加到窗口并显示
        val top = position == "top"
        val density = context.resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            if (top) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = when (position) {
                "right" -> Gravity.CENTER_VERTICAL or Gravity.END
                "top" -> Gravity.CENTER_HORIZONTAL or Gravity.TOP
                else -> Gravity.CENTER_VERTICAL or Gravity.START
            }
            y = if (top) 0 else (-30 * density).toInt()
        }

        try {
            // Only the contents move. Relayout of a system window per frame is expensive.
            val view = b.root
            val shift = 14f * density
            view.translationX = when (position) {
                "right" -> shift
                "top" -> 0f
                else -> -shift
            }
            view.translationY = if (top) -shift else 0f
            view.alpha = 0f
            windowManager.addView(view, params)
            view.doOnPreDraw {
                if (active !== b) return@doOnPreDraw
                view.animate().translationX(0f).translationY(0f).alpha(1f)
                    .setDuration(180L).setInterpolator(DecelerateInterpolator()).start()
                countDownTimer?.start()
            }
        } catch (e: Exception) {
            Logger.e("添加提示窗口失败", e)
            dismiss()
            onEvent(Event.Timeout)
        }
    }

    fun dismiss() {
        val shown = active ?: return
        active = null
        countDownTimer?.cancel()
        countDownTimer = null
        icons?.cancel()
        icons = null
        shown.root.animate().cancel()
        runCatching {
            if (shown.root.parent != null) windowManager.removeViewImmediate(shown.root)
        }.onFailure { Logger.w("移除提示窗口失败: ${it.message}") }
    }

    fun destroy() = dismiss()
}


