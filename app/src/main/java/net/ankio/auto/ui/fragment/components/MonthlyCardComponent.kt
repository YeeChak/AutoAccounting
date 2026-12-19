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

package net.ankio.auto.ui.fragment.components

import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import net.ankio.auto.BuildConfig
import net.ankio.auto.R
import net.ankio.auto.databinding.CardMonthlyBinding
import net.ankio.auto.http.api.BillAPI
import net.ankio.auto.ui.api.BaseComponent
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.constant.BillType
import java.util.Calendar

class MonthlyCardComponent(binding: CardMonthlyBinding) :
    BaseComponent<CardMonthlyBinding>(binding) {

    private var onNavigateToAiSummary: (() -> Unit)? = null
    private var onNavigateToStatistics: (() -> Unit)? = null

    fun setOnNavigateToAiSummary(callback: () -> Unit) = apply {
        onNavigateToAiSummary = callback
    }

    fun setOnNavigateToStatistics(callback: () -> Unit) = apply {
        onNavigateToStatistics = callback
    }

    private var totals: Pair<Double, Double>? = null
    private var period = 0

    override fun onComponentCreate() {
        super.onComponentCreate()
        binding.root.clipToOutline = true
        binding.incomeExpenseLayout.setOnClickListener {
            PrefManager.homePrivacyMode = !PrefManager.homePrivacyMode
            renderAmounts()
        }
    }

    private fun setupColors() {
        fun arrow(view: android.widget.ImageView, type: BillType) {
            view.setImageResource(BillTool.getIcon(type))
            val color = ContextCompat.getColor(context, BillTool.getColor(type))
            view.setColorFilter(ColorUtils.blendARGB(color, android.graphics.Color.WHITE, 0.55f))
        }
        arrow(binding.ivIncomeIcon, BillType.Income)
        arrow(binding.ivExpenseIcon, BillType.Expend)
    }

    private fun setupBottomButtons() {
        with(binding) {
            btnAiAnalysis.apply {
                visibility = if (PrefManager.aiMonthlySummary) View.VISIBLE else View.GONE
                setOnClickListener { onNavigateToAiSummary?.invoke() }
            }
            btnSync.apply {
                visibility =
                    if (PrefManager.bookApp != BuildConfig.APPLICATION_ID) View.VISIBLE else View.GONE
                setOnClickListener { BillTool.syncBills() }
            }

            btnAnalysis.setOnClickListener {
                //跳转账单综合分析页面
                onNavigateToStatistics?.invoke()
            }
        }
    }


    private fun renderAmounts() = with(binding) {
        val hidden = PrefManager.homePrivacyMode
        visibilityIcon.setImageResource(if (hidden) R.drawable.aa_hide else R.drawable.aa_show)
        visibilityIcon.contentDescription = context.getString(
            if (hidden) R.string.home_show_totals else R.string.home_hide_totals
        )
        fun display(value: Double?) = when {
            hidden -> "••••"
            value == null -> "—"
            else -> BillTool.formatAmount(value)
        }
        tvIncomeAmount.text = display(totals?.first)
        tvExpenseAmount.text = display(totals?.second)
        tvNetAmount.text = display(totals?.let { (income, expense) ->
            val net = income - expense
            if (kotlin.math.abs(net) < 0.005) 0.0 else net
        })
    }

    override fun onComponentResume() {
        super.onComponentResume()
        setupBottomButtons()
        setupColors()
        val calendar = Calendar.getInstance()
        val year = calendar.get(Calendar.YEAR)
        val month = calendar.get(Calendar.MONTH) + 1
        val target = year * 100 + month
        if (period != target) totals = null
        period = target
        binding.monthStamp.text = context.getString(R.string.home_month_stamp, year, month)
        renderAmounts()
        launch {
            val stats = BillAPI.getMonthlyStats(year, month) ?: return@launch
            if (period == target) {
                totals = (stats["income"] ?: 0.0) to (stats["expense"] ?: 0.0)
                renderAmounts()
            }
        }
    }
}
