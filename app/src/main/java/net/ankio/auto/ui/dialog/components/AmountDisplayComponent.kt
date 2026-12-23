/*
 * Copyright (C) 2023 ankio(ankio@ankio.net)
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

package net.ankio.auto.ui.dialog.components

import android.text.InputType
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import net.ankio.auto.R
import net.ankio.auto.databinding.ComponentAmountDisplayBinding
import net.ankio.auto.ui.api.BaseComponent
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.dialog.BillEditorDialog
import net.ankio.auto.ui.dialog.EditorDialogBuilder

import net.ankio.auto.ui.utils.BillPresentation
import net.ankio.auto.ui.utils.billIndicator
import net.ankio.auto.ui.utils.billMenuSymbol
import net.ankio.auto.ui.utils.ListPopupUtilsGeneric
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import kotlin.math.abs

/**
 * 金额显示组件 - 专用于账单编辑对话框
 *
 * 职责：
 * - 显示交易金额
 * - 提供交易类型选择功能（支出/收入/转账）
 * - 根据交易类型设置相应的颜色和图标
 * - 自动更新账单信息中的类型数据
 *
 * 使用方式：
 * ```kotlin
 * val amountDisplay = binding.amountDisplay.bindAs(::AmountDisplayComponent)
 * amountDisplay.setBillInfo(billInfoModel)
 * // 点击时会自动弹出类型选择列表并更新账单信息
 * ```
 */
class AmountDisplayComponent(
    binding: ComponentAmountDisplayBinding
) : BaseComponent<ComponentAmountDisplayBinding>(binding) {

    private var currentBillType: BillType = BillType.Expend

    private lateinit var billInfoModel: BillInfoModel

    /**
     * 设置账单信息
     */
    fun setBillInfo(billInfoModel: BillInfoModel) {
        val first = !::billInfoModel.isInitialized
        this.billInfoModel = billInfoModel
        refresh()
        if (first) {
            setupClickListeners()
        }
    }

    /**
     * 刷新显示 - 根据当前账单信息更新UI
     */
    fun refresh() {
        if (!::billInfoModel.isInitialized) return

        // 更新金额显示
        binding.amountContainer.text = BillPresentation.amount(billInfoModel)

        // 更新本位币换算显示
        updateConversionDisplay()

        // 更新账单类型
        currentBillType = BillTool.getType(billInfoModel.type)
        updateTypeDisplay()

        // 更新费用显示
        setFeeDisplay(billInfoModel.fee)

        // 更新标志位显示
        updateFlagDisplay()
    }

    /**
     * 更新本位币换算金额显示
     */
    private fun updateConversionDisplay() {
        val text = BillTool.getConversionText(billInfoModel)
        if (text != null) {
            binding.convertedAmount.text = text
            binding.convertedAmount.visibility = View.VISIBLE
        } else {
            binding.convertedAmount.visibility = View.GONE
        }
    }

    /**
     * 设置所有点击监听器
     */
    private fun setupClickListeners() {
        if (!::billInfoModel.isInitialized) return

        // 设置金额编辑点击监听器
        setupAmountEditor()

        // 设置类型选择点击监听器
        setupTypeSelector()

        // 设置费用编辑点击监听器
        setupFeeEditor()
    }

    /**
     * 设置金额编辑器
     */
    private fun setupAmountEditor() {
        binding.amountContainer.setOnClickListener {
            BaseSheetDialog.create<EditorDialogBuilder>(context)
                .setInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                .setTitleInt(R.string.edit_amount)
                .setMessage(if (billInfoModel.money == 0.0) "" else billInfoModel.money.toString())
                .setEditorPositiveButton(R.string.sure_msg) { result ->
                    val newAmount = result.toDoubleOrNull() ?: 0.0
                    if (newAmount != billInfoModel.money) {
                        billInfoModel.money = newAmount
                        refresh()
                    }
                }
                .setNegativeButton(R.string.cancel_msg, null)
                .show()
        }
    }

    /**
     * 设置类型选择器
     */
    private fun setupTypeSelector() {
        // 创建可用的交易类型映射；仅在启用资产管理功能时显示“转账”
        val availableTypes = linkedMapOf(
            context.getString(R.string.float_expend) to BillType.Expend,
            context.getString(R.string.float_income) to BillType.Income
        )
        if (PrefManager.featureAssetManage) {
            availableTypes[context.getString(R.string.float_transfer)] = BillType.Transfer
        }

        // 为type_label设置点击监听器
        binding.typeLabel.setOnClickListener {
            ListPopupUtilsGeneric.create<BillType>(context)
                .setAnchor(binding.typeLabel)
                .setList(availableTypes)
                .setSelectedValue(currentBillType)
                .setSymbol { billMenuSymbol(it) }
                .setOnItemClick { _, _, value ->
                    if (value != currentBillType) {
                        currentBillType = value
                        billInfoModel.type = value
                        updateTypeDisplay()
                        // 发送类型变化事件
                        launch {
                            BillEditorDialog.notifyRefresh()
                        }
                    }
                }
                .show()
        }


    }

    /**
     * 设置费用编辑器
     */
    private fun setupFeeEditor() {
        binding.feeContainer.setOnClickListener {
            BaseSheetDialog.create<EditorDialogBuilder>(context)
                .setInputType(
                    InputType.TYPE_CLASS_NUMBER or
                            InputType.TYPE_NUMBER_FLAG_DECIMAL or
                            InputType.TYPE_NUMBER_FLAG_SIGNED
                )
                .setTitleInt(R.string.edit_fee)
                .setHint(R.string.hint_fee)
                .setMessage(if (billInfoModel.fee == 0.0) "" else billInfoModel.fee.toString())
                .setEditorPositiveButton(R.string.sure_msg) { result ->
                    val newFee = result.toDoubleOrNull() ?: 0.0
                    if (newFee != billInfoModel.fee) {
                        billInfoModel.fee = newFee
                        setFeeDisplay(newFee)
                    }
                }
                .setNegativeButton(R.string.cancel_msg, null)
                .show()
        }
    }

    /**
     * 设置费用显示（仅支出、转账显示）
     *
     * 规则（自动记账）：
     * - fee < 0 表示【手续费】，展示为手续费 abs(fee)
     * - fee > 0 表示【优惠】，展示为优惠 fee
     * - fee = 0 仅显示编辑入口
     *
     * 示例（仅说明含义，组件不计算 total）：
     * - 支出优惠: total = money + fee
     * - 还款手续费: total = money - fee
     * - 还款优惠: total = money + fee
     *
     * @param fee 费用数值
     */
    private fun setFeeDisplay(fee: Double) {
        val showForType = currentBillType == BillType.Expend || currentBillType == BillType.Transfer
        val visible = PrefManager.featureFee && showForType
        binding.feeContainer.isVisible = visible
        if (!visible) return

        val text = when {
            fee == 0.0 -> context.getString(R.string.bill_edit_fee)
            fee < 0 -> context.getString(R.string.handling_fee, abs(fee))
            currentBillType == BillType.Transfer &&
                PrefManager.bookApp == net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter.PKG ->
                context.getString(R.string.ezb_discount_amount, fee, billInfoModel.money - fee)
            else -> context.getString(R.string.discounted, fee)
        }
        binding.feeContainer.text = text
    }

    private fun updateFlagDisplay() {
        val notCount = PrefManager.billFlagNotCount
        val notBudget = PrefManager.billFlagNotBudget
        with(binding.flags) {
            isVisible = notCount || notBudget
            if (!isVisible) return
            option(R.id.no_income_expense_label, R.string.bill_flag_not_count, notCount)?.apply {
                isChecked = billInfoModel.hasFlag(BillInfoModel.FLAG_NOT_COUNT)
                setOnClickListener {
                    if (PrefManager.billFlagNotCount) billInfoModel.setFlag(BillInfoModel.FLAG_NOT_COUNT, isChecked)
                }
            }
            option(R.id.no_budget_label, R.string.bill_flag_not_budget, notBudget)?.apply {
                isChecked = billInfoModel.hasFlag(BillInfoModel.FLAG_NOT_BUDGET)
                setOnClickListener {
                    if (PrefManager.billFlagNotBudget) billInfoModel.setFlag(BillInfoModel.FLAG_NOT_BUDGET, isChecked)
                }
            }
        }
    }

    private fun updateTypeDisplay() {
        val type = if (currentBillType == BillType.Transfer && !PrefManager.featureAssetManage) {
            BillType.Expend
        } else currentBillType
        binding.typeLabel.setText(BillPresentation.typeLabel(type))
        val mark = context.billIndicator(type, 18)
        val density = context.resources.displayMetrics.density
        val down = AppCompatResources.getDrawable(context, R.drawable.aa_down)
        val arrow = (density * 16).toInt()
        down?.setBounds(0, 0, arrow, arrow)
        binding.typeLabel.setCompoundDrawablesRelative(mark, null, down, null)
    }
}
