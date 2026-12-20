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

import android.view.LayoutInflater
import android.view.View
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import net.ankio.auto.R
import net.ankio.auto.databinding.ComponentTransactionTypeSelectorBinding
import net.ankio.auto.ui.api.BaseComponent
import net.ankio.auto.ui.dialog.BillEditorDialog
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.PrefManager
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel

/** 顺序与编辑器中的显示顺序一致。选项 ID 在切换类型和重建视图后保持稳定。 */
internal enum class ReceiptSubtype(
    val type: BillType,
    @param:IdRes val id: Int,
    @param:StringRes val text: Int,
) {
    ExpendReimbursement(BillType.ExpendReimbursement, R.id.chip_expend_reimbursement, R.string.expend_reimbursement),
    IncomeReimbursement(BillType.IncomeReimbursement, R.id.chip_income_reimbursement, R.string.income_reimbursement),
    ExpendLending(BillType.ExpendLending, R.id.chip_lend, R.string.lend),
    ExpendRepayment(BillType.ExpendRepayment, R.id.chip_expend_repayment, R.string.expend_repayment),
    IncomeRepayment(BillType.IncomeRepayment, R.id.chip_income_repayment, R.string.income_repayment),
    IncomeLending(BillType.IncomeLending, R.id.chip_borrow, R.string.borrow),
    IncomeRefund(BillType.IncomeRefund, R.id.chip_refund, R.string.refund);

    fun isAvailable(main: BillType, reimbursement: Boolean, debt: Boolean): Boolean = when (this) {
        ExpendReimbursement -> main == BillType.Expend && reimbursement
        IncomeReimbursement -> main == BillType.Income && reimbursement
        ExpendLending, ExpendRepayment -> main == BillType.Expend && debt
        IncomeLending, IncomeRepayment -> main == BillType.Income && debt
        IncomeRefund -> main == BillType.Income
    }
}

class TransactionTypeSelectorComponent(
    binding: ComponentTransactionTypeSelectorBinding
) : BaseComponent<ComponentTransactionTypeSelectorBinding>(binding) {
    private lateinit var bill: BillInfoModel
    private var rendering = false

    override fun onComponentCreate() {
        super.onComponentCreate()
        binding.chipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (rendering || !::bill.isInitialized) return@setOnCheckedStateChangeListener
            val checked = checkedIds.firstOrNull()
            val type = ReceiptSubtype.entries.firstOrNull { it.id == checked }?.type
                ?: BillTool.getType(bill.type)
            if (type != bill.type) {
                bill.type = type
                launch { BillEditorDialog.notifyRefresh() }
            }
        }
    }

    fun setBillInfo(billInfoModel: BillInfoModel) {
        bill = billInfoModel
        refresh()
    }

    /** 仅在首次需要时创建选项。切换主类型或恢复原账单时不触发用户选择回调。 */
    fun refresh() {
        val main = BillTool.getType(bill.type)
        val reimbursement = PrefManager.featureReimbursement
        val debt = PrefManager.featureAssetManage && PrefManager.featureDebt
        val group = binding.chipGroup
        rendering = true
        try {
            var visible = false
            var selected = View.NO_ID
            for (option in ReceiptSubtype.entries) {
                val enabled = option.isAvailable(main, reimbursement, debt)
                group.option(option.id, option.text, enabled) ?: continue
                visible = true
                if (option.type == bill.type) selected = option.id
            }
            binding.root.isVisible = visible
            if (selected == View.NO_ID) group.clearCheck() else group.check(selected)
        } finally {
            rendering = false
        }
    }
}

/** 隐藏项不参与首次布局，在同一次编辑中再次显示时复用。 */
internal fun ChipGroup.option(@IdRes id: Int, @StringRes label: Int, enabled: Boolean): Chip? {
    val existing = findViewById<Chip>(id)
    if (!enabled) {
        existing?.isVisible = false
        return null
    }
    if (existing != null) {
        existing.isVisible = true
        return existing
    }
    val chip = LayoutInflater.from(context).inflate(R.layout.aa_subtype, this, false) as Chip
    chip.id = id
    chip.setText(label)
    addView(chip)
    return chip
}
