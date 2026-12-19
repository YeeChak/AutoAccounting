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
import android.view.View
import androidx.constraintlayout.widget.ConstraintLayout
import com.google.android.material.color.MaterialColors
import net.ankio.auto.R
import net.ankio.auto.databinding.AdapterOrderItemBinding
import net.ankio.auto.utils.PrefManager
import net.ankio.auto.ui.api.BaseAdapter
import net.ankio.auto.ui.api.BaseViewHolder
import net.ankio.auto.ui.components.IconView
import net.ankio.auto.ui.utils.PaletteManager
import net.ankio.auto.ui.utils.TagUtils
import net.ankio.auto.http.api.AssetsAPI
import net.ankio.auto.http.api.CategoryAPI
import net.ankio.auto.ui.utils.load
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.DateUtils
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel

class BillItemAdapter(
    private val showMore: Boolean = true
) : BaseAdapter<AdapterOrderItemBinding, BillInfoModel>() {
    private val icons = BillIconCache()
    internal fun bindGroup(bills: List<BillInfoModel>) {
        icons.clear()
        updateItems(bills)
    }

    private var onItemClickListener: ((BillInfoModel, Int) -> Unit)? = null
    private var onItemLongClickListener: ((BillInfoModel, Int) -> Unit)? = null
    private var onMoreClickListener: ((BillInfoModel) -> Unit)? = null

    fun setOnItemClickListener(listener: (BillInfoModel, Int) -> Unit) {
        onItemClickListener = listener
    }

    fun setOnItemLongClickListener(listener: (BillInfoModel, Int) -> Unit) {
        onItemLongClickListener = listener
    }

    fun setOnMoreClickListener(listener: (BillInfoModel) -> Unit) {
        onMoreClickListener = listener
    }

    override fun onInitViewHolder(holder: BaseViewHolder<AdapterOrderItemBinding, BillInfoModel>) {
        val binding = holder.binding

        binding.root.setOnClickListener {
            val item = holder.item!!
            val position = indexOf(item)
            onItemClickListener?.invoke(item, position)
        }

        binding.moreBills.setOnClickListener {
            val item = holder.item!!
            onMoreClickListener?.invoke(item)
        }

        binding.root.setOnLongClickListener {
            val item = holder.item!!
            val position = indexOf(item)
            onItemLongClickListener?.invoke(item, position)
            true
        }
    }

    override fun onBindViewHolder(
        holder: BaseViewHolder<AdapterOrderItemBinding, BillInfoModel>,
        data: BillInfoModel,
        position: Int
    ) {
        val binding = holder.binding


        val context = holder.context
        if (data.remark.isEmpty()) {
            binding.remark.visibility = View.GONE
        } else {
            binding.remark.visibility = View.VISIBLE
            binding.remark.text = data.remark
        }

        // 标签渲染：单独封装，避免在主逻辑里塞细节
        renderTags(binding, data)


        val showAssets = PrefManager.featureAssetManage
        fun loadCategoryIcon(name: String) {
            binding.category.setText(name)
            val image = binding.category.imageView()
            val category = name.substringAfter("-").substringBefore("-").trim()
            if (category.isBlank()) return
            launchInAdapter {
                val icon = icons.get("category:$category") { CategoryAPI.getByName(category)?.icon }
                if (holder.item === data) image.load(icon, R.drawable.default_cate)
            }
        }

        fun loadAssetIcon(view: IconView, name: String) {
            view.setText(name)
            if (!showAssets) return
            val image = view.imageView()
            image.load(null, R.drawable.default_asset)
            if (name.isBlank()) return
            launchInAdapter {
                val icon = icons.get("asset:$name") { AssetsAPI.getByName(name)?.icon }
                if (holder.item === data) image.load(icon, R.drawable.default_asset)
            }
        }

        binding.category.imageView().load(null, R.drawable.default_cate)
        val visibility = if (showAssets) View.VISIBLE else View.GONE
        binding.payTools1.visibility = visibility
        binding.payTools2.visibility = visibility
        binding.iconHeader.visibility = visibility

        fun updateAccountLineConstraints(showArrowAndAccount2: Boolean) {
            val params = binding.payTools1.layoutParams as ConstraintLayout.LayoutParams
            val start = if (showArrowAndAccount2) R.id.icon_header else -1
            val end = if (showArrowAndAccount2) -1 else 0
            if (params.endToStart == start && params.endToEnd == end) return
            params.endToStart = start
            params.endToEnd = end
            binding.payTools1.layoutParams = params
        }

        fun notShowAccount() {
            binding.payTools2.visibility = View.GONE
            binding.iconHeader.visibility = View.GONE
            updateAccountLineConstraints(showArrowAndAccount2 = false)
        }

        when (data.type) {
            BillType.Expend -> {
                loadCategoryIcon(data.cateName)
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                notShowAccount()
            }

            BillType.ExpendReimbursement -> {
                loadCategoryIcon(data.cateName)
                binding.category.setText(
                    context.getString(
                        R.string.income_reimbursement_info,
                        data.cateName
                    )
                )
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                notShowAccount()
            }
            BillType.ExpendLending -> {
                binding.category.setText(context.getString(R.string.expend_lending))
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                loadAssetIcon(binding.payTools2, data.accountNameTo)
                updateAccountLineConstraints(showArrowAndAccount2 = true)
            }

            BillType.ExpendRepayment -> {
                binding.category.setText(context.getString(R.string.expend_repayment_info))
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                loadAssetIcon(binding.payTools2, data.accountNameTo)
                updateAccountLineConstraints(showArrowAndAccount2 = true)
            }

            BillType.Income -> {
                loadCategoryIcon(data.cateName)
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                notShowAccount()
            }
            BillType.IncomeLending -> {
                binding.category.setText(context.getString(R.string.income_lending))
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                loadAssetIcon(binding.payTools2, data.accountNameTo)
                updateAccountLineConstraints(showArrowAndAccount2 = true)
            }

            BillType.IncomeRepayment -> {
                binding.category.setText(context.getString(R.string.income_repayment_info))
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                loadAssetIcon(binding.payTools2, data.accountNameTo)
                updateAccountLineConstraints(showArrowAndAccount2 = true)
            }

            BillType.IncomeReimbursement -> {
                loadCategoryIcon(data.cateName)
                binding.category.setText(
                    context.getString(
                        R.string.income_reimbursement_info,
                        data.cateName
                    )
                )
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                notShowAccount()
            }
            BillType.Transfer -> {
                binding.category.setText(context.getText(R.string.float_transfer))
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                loadAssetIcon(binding.payTools2, data.accountNameTo)
                updateAccountLineConstraints(showArrowAndAccount2 = true)
            }

            BillType.IncomeRefund -> {
                binding.category.setText(
                    context.getString(
                        R.string.income_refund_info,
                        data.cateName
                    )
                )
                loadAssetIcon(binding.payTools1, data.accountNameFrom)
                notShowAccount()
            }
        }


        // 本位币不显示货币单位，仅非本位币时追加币种代码
        val currencyUnit = data.currencyCode().takeIf { it != PrefManager.baseCurrency }
        BillTool.setTextViewPrice(data.money, data.type, binding.money, currencyUnit)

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
            if (data.fee < 0) {
                // 手续费：警告信息（红色）
                val feeAmount = BillTool.formatAmount(kotlin.math.abs(data.fee))
                binding.fee.text = context.getString(R.string.bill_fee_label, feeAmount)
                val bgColor = MaterialColors.getColor(
                    binding.fee,
                    com.google.android.material.R.attr.colorErrorContainer
                )
                val textColor = MaterialColors.getColor(
                    binding.fee,
                    com.google.android.material.R.attr.colorOnErrorContainer
                )
                binding.fee.backgroundTintList = ColorStateList.valueOf(bgColor)
                binding.fee.setTextColor(textColor)
            } else {
                // 优惠：正面信息（紫色/橙色系）
                val discountAmount = BillTool.formatAmount(data.fee)
                binding.fee.text = context.getString(R.string.bill_discount_label, discountAmount)
                val bgColor = MaterialColors.getColor(
                    binding.fee,
                    com.google.android.material.R.attr.colorTertiaryContainer
                )
                val textColor = MaterialColors.getColor(
                    binding.fee,
                    com.google.android.material.R.attr.colorOnTertiaryContainer
                )
                binding.fee.backgroundTintList = ColorStateList.valueOf(bgColor)
                binding.fee.setTextColor(textColor)
            }
        }

        // 账单标记：仅在设置开启且账单命中时显示
        val shouldShowFlagNotCount =
            PrefManager.billFlagNotCount && data.hasFlag(BillInfoModel.FLAG_NOT_COUNT)
        val shouldShowFlagNotBudget =
            PrefManager.billFlagNotBudget && data.hasFlag(BillInfoModel.FLAG_NOT_BUDGET)


        when (data.state) {
            BillState.Synced -> {
                binding.sync.setImageResource(R.drawable.ic_sync)
            }

            BillState.Wait2Edit -> {
                binding.sync.setImageResource(R.drawable.icon_edit)
            }

            else -> {
                binding.sync.setImageResource(R.drawable.ic_no_sync)
            }
        }


        binding.date.visibility = View.VISIBLE
        binding.bookName.visibility = if (shouldShowBook) View.VISIBLE else View.GONE
        binding.fee.visibility = if (shouldShowFee) View.VISIBLE else View.GONE
        binding.flagNotCount.visibility = if (shouldShowFlagNotCount) View.VISIBLE else View.GONE
        binding.flagNotBudget.visibility = if (shouldShowFlagNotBudget) View.VISIBLE else View.GONE
        binding.autoRecord.visibility = if (data.auto) View.VISIBLE else View.GONE
        binding.sync.visibility = View.VISIBLE
        if (PrefManager.autoGroup) {
            binding.moreBills.visibility = View.VISIBLE
        } else {
            binding.moreBills.visibility = View.GONE
        }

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
        TagUtils.renderTagLabels(binding.flexContainer, tagNames, textSizeSp = 9f)
    }


    override fun areItemsSame(oldItem: BillInfoModel, newItem: BillInfoModel): Boolean {
        return oldItem.id == newItem.id
    }

    override fun areContentsSame(oldItem: BillInfoModel, newItem: BillInfoModel): Boolean {
        return oldItem == newItem
    }

}
