/*
 * Copyright (C) 2024 ankio(ankio@ankio.net)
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

package net.ankio.auto.ui.adapter

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.isVisible
import androidx.core.view.isEmpty
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterOrderBinding
import net.ankio.auto.databinding.AdapterOrderItemBinding
import net.ankio.auto.ui.models.BillRow
import net.ankio.auto.utils.PrefManager
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.components.IconView
import net.ankio.auto.ui.utils.BillPresentation
import net.ankio.auto.ui.utils.TagUtils
import net.ankio.auto.http.api.AssetsAPI
import net.ankio.auto.ui.utils.CategoryArtwork
import net.ankio.auto.ui.utils.previewCategory
import net.ankio.auto.ui.utils.setAccountIcon
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.DateUtils
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel

internal fun BillType.showsDestination() = when (this) {
    BillType.Transfer, BillType.ExpendLending, BillType.IncomeLending,
    BillType.ExpendRepayment, BillType.IncomeRepayment -> true
    BillType.Expend, BillType.Income, BillType.IncomeRefund,
    BillType.ExpendReimbursement, BillType.IncomeReimbursement -> false
}

class BillItemAdapter(
    private val grouped: Boolean = true
) : BaseAdapter<AdapterOrderBinding, BillRow>(if (grouped) R.layout.adapter_order else 0) {
    private val icons = BillIconCache()
    private val categoryArtwork = CategoryArtwork()
    private val numbers = BillPresentation.listNumbers()

    fun updateBill(bill: BillInfoModel) {
        // An edit dialog can outlive a search or refresh. Never modify a different row.
        val position = getItems().indexOfFirst { it.bill.id == bill.id }
        val row = index(position) ?: return
        updateItem(position, row.copy(bill = bill))
    }

    private var onItemClickListener: ((BillInfoModel) -> Unit)? = null
    private var onItemLongClickListener: ((BillInfoModel) -> Unit)? = null
    private var onMoreClickListener: ((BillInfoModel) -> Unit)? = null

    fun setOnItemClickListener(listener: (BillInfoModel) -> Unit) {
        onItemClickListener = listener
    }

    fun setOnItemLongClickListener(listener: (BillInfoModel) -> Unit) {
        onItemLongClickListener = listener
    }

    fun setOnMoreClickListener(listener: (BillInfoModel) -> Unit) {
        onMoreClickListener = listener
    }

    override fun onInitViewHolder(holder: BaseViewHolder<AdapterOrderBinding, BillRow>) {
        val binding = holder.binding.bill
        // A recycled row may now belong to a different instance of this adapter.
        binding.root.setOnClickListener {
            val adapter = holder.bindingAdapter as? BillItemAdapter ?: return@setOnClickListener
            val item = holder.item?.bill ?: return@setOnClickListener
            adapter.onItemClickListener?.invoke(item)
        }
        binding.moreBills.setOnClickListener {
            val adapter = holder.bindingAdapter as? BillItemAdapter ?: return@setOnClickListener
            holder.item?.let { adapter.onMoreClickListener?.invoke(it.bill) }
        }
        binding.root.setOnLongClickListener {
            val adapter = holder.bindingAdapter as? BillItemAdapter ?: return@setOnLongClickListener false
            val item = holder.item?.bill ?: return@setOnLongClickListener false
            adapter.onItemLongClickListener?.invoke(item)
            true
        }
        if (grouped) {
            val root = holder.binding.root
            val space = root.resources.getDimensionPixelSize(R.dimen.padding)
            val params = root.layoutParams as ViewGroup.MarginLayoutParams
            params.leftMargin = space
            params.rightMargin = space
            root.background = GradientDrawable().apply {
                setColor(root.context.getColor(R.color.aa_surface))
            }
        }
    }

    private fun bindDay(binding: AdapterOrderBinding, row: BillRow) {
        val root = binding.root
        val first = row.heading != null
        binding.title.isVisible = first
        binding.title.text = row.heading?.let { date ->
            val base = PrefManager.baseCurrency
            val context = root.context
            val incomeColor = context.getColor(BillTool.getColor(BillType.Income))
            val expenseColor = context.getColor(BillTool.getColor(BillType.Expend))
            buildSpannedString {
                append(date)
                for ((currency, totals) in row.totals) {
                    append(if (row.totals.size > 1) "\n" else "    ")
                    if (currency != base || row.totals.size > 1) append(currency).append("  ")
                    append(context.getString(R.string.float_income)).append('\u00A0')
                    color(incomeColor) { append(numbers.format(totals.income)) }
                    append('　').append(context.getString(R.string.float_expend)).append('\u00A0')
                    color(expenseColor) { append(numbers.format(totals.expense)) }
                }
            }
        }
        val space = root.resources.getDimensionPixelSize(R.dimen.padding)
        binding.divider.isVisible = !row.last
        (root.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = if (row.last) space else 0
        val radius = root.resources.getDimension(R.dimen.radius)
        val top = if (first) radius else 0f
        val bottom = if (row.last) radius else 0f
        (root.background as GradientDrawable).cornerRadii =
            floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterOrderBinding, BillRow>,
        data: BillRow,
        position: Int
    ) {
        if (grouped) bindDay(holder.binding, data)
        bindBill(holder, data.bill)
    }

    private fun bindBill(holder: BaseViewHolder<AdapterOrderBinding, BillRow>, data: BillInfoModel) {
        val binding = holder.binding.bill

        val context = holder.context
        binding.remark.isVisible = data.remark.isNotEmpty()
        binding.remark.text = data.remark

        // 标签渲染：单独封装，避免在主逻辑里塞细节
        renderTags(binding, data)

        val preview = binding.categoryIcon.previewCategory(data)
        if (data.type != BillType.Transfer && data.cateName.isNotBlank()) {
            launchInAdapter { categoryArtwork.bind(binding.categoryIcon, data, preview) }
        }

        fun loadAssetIcon(view: IconView, name: String) {
            view.setText(name)
            val image = view.imageView()
            image.setAccountIcon(name)
            if (name.isBlank()) return
            launchInAdapter {
                val icon = icons.get("asset:$name") { AssetsAPI.getByName(name)?.icon }
                if (holder.item?.bill === data && !icon.isNullOrBlank()) {
                    image.setAccountIcon(name, icon)
                }
            }
        }

        when (data.type) {
            BillType.Expend, BillType.Income -> {
                binding.category.text = if (data.cateName.isBlank()) context.getString(R.string.bill_uncategorized)
                else BillPresentation.categoryTitle(context, data.cateName)
            }
            BillType.ExpendReimbursement, BillType.IncomeReimbursement -> {
                binding.category.text = context.getString(R.string.income_reimbursement_info, data.cateName)
            }
            BillType.ExpendLending -> binding.category.text = context.getString(R.string.expend_lending)
            BillType.ExpendRepayment -> binding.category.text = context.getString(R.string.expend_repayment_info)
            BillType.IncomeLending -> binding.category.text = context.getString(R.string.income_lending)
            BillType.IncomeRepayment -> binding.category.text = context.getString(R.string.income_repayment_info)
            BillType.Transfer -> binding.category.setText(R.string.float_transfer)
            BillType.IncomeRefund ->
                binding.category.text = context.getString(R.string.income_refund_info, data.cateName)
        }

        val showAssets = PrefManager.featureAssetManage
        val showDestination = showAssets && data.type.showsDestination()
        binding.accountLine.isVisible = showAssets || data.remark.isNotEmpty()
        binding.payTools1.isVisible = showAssets
        binding.destination.isVisible = showDestination
        if (showAssets) loadAssetIcon(binding.payTools1, data.accountNameFrom)
        if (showDestination) loadAssetIcon(binding.payTools2, data.accountNameTo)

        // 本位币不显示货币单位，仅非本位币时追加币种代码
        val currencyUnit = data.currencyCode().takeIf { it != PrefManager.baseCurrency }
        BillTool.setTextViewPrice(data.money, data.type, binding.money, numbers, currencyUnit)

        // 多币种换算显示
        val conversionText = BillTool.getConversionText(data)
        if (conversionText != null) {
            binding.convertedAmount.text = conversionText
            binding.convertedAmount.visibility = View.VISIBLE
        } else {
            binding.convertedAmount.visibility = View.GONE
        }

        binding.date.text = DateUtils.stampToDate(data.time, "HH:mm:ss")

        binding.bookName.text = data.bookName
        val defaultBookName = context.getString(R.string.setting_default_book)
        val shouldShowBook = data.bookName.isNotEmpty() && data.bookName != defaultBookName

        // 手续费/优惠（仅设置文本和样式，visibility在后面统一控制）
        val shouldShowFee = data.fee != 0.0
        if (shouldShowFee) {
            val charge = data.fee < 0
            val label = if (charge) R.string.bill_fee_label else R.string.bill_discount_label
            val amount = BillTool.formatAmount(kotlin.math.abs(data.fee))
            binding.fee.text = context.getString(label, amount)
            val background = if (charge) R.color.aa_warm_bg else R.color.aa_good_bg
            binding.fee.backgroundTintList = ColorStateList.valueOf(context.getColor(background))
            binding.fee.setTextColor(context.getColor(if (charge) R.color.aa_warm else R.color.aa_good))
        }

        // 账单标记：仅在设置开启且账单命中时显示
        val shouldShowFlagNotCount =
            PrefManager.billFlagNotCount && data.hasFlag(BillInfoModel.FLAG_NOT_COUNT)
        val shouldShowFlagNotBudget =
            PrefManager.billFlagNotBudget && data.hasFlag(BillInfoModel.FLAG_NOT_BUDGET)

        val statusIcon: Int
        val statusCaption: Int
        val statusColor: Int
        when (data.state) {
            BillState.Synced -> {
                statusIcon = R.drawable.aa_synced
                statusCaption = R.string.item_synced
                statusColor = R.color.aa_good
            }
            BillState.Wait2Edit -> {
                statusIcon = R.drawable.aa_edit
                statusCaption = R.string.item_wait_edit
                statusColor = R.color.aa_accent
            }
            BillState.Edited -> {
                statusIcon = R.drawable.aa_time
                statusCaption = R.string.item_wait_sync
                statusColor = R.color.aa_warm
            }
        }
        binding.sync.setImageResource(statusIcon)
        binding.sync.contentDescription = context.getString(statusCaption)
        binding.sync.imageTintList = ColorStateList.valueOf(context.getColor(statusColor))

        binding.date.visibility = View.VISIBLE
        binding.bookName.visibility = if (shouldShowBook) View.VISIBLE else View.GONE
        binding.fee.visibility = if (shouldShowFee) View.VISIBLE else View.GONE
        binding.flagNotCount.visibility = if (shouldShowFlagNotCount) View.VISIBLE else View.GONE
        binding.flagNotBudget.visibility = if (shouldShowFlagNotBudget) View.VISIBLE else View.GONE
        binding.autoRecord.visibility = if (data.auto) View.VISIBLE else View.GONE
        binding.sync.visibility = View.VISIBLE
        binding.moreBills.isVisible = PrefManager.autoGroup

    }

    /**
     * 渲染标签列表到 ChipGroup
     *
     * 规则：
     * - 空标签：隐藏整行并清空内容
     * - 有标签：按名称创建静态 Chip
     *
     * @param binding 账单条目绑定
     * @param data 账单数据
     */
    private fun renderTags(binding: AdapterOrderItemBinding, data: BillInfoModel) {
        val tagNames = data.getTagList()
        // 统一使用标签工具渲染，保持与基础信息组件一致的风格
        binding.flexContainer.isVisible = tagNames.isNotEmpty()
        if (tagNames.isEmpty() && binding.flexContainer.isEmpty()) return
        TagUtils.renderTagLabels(binding.flexContainer, tagNames, textSizeSp = 11f)
    }

    override fun areItemsSame(oldItem: BillRow, newItem: BillRow) = oldItem.bill.id == newItem.bill.id

    override fun areContentsSame(oldItem: BillRow, newItem: BillRow) = oldItem == newItem

}
