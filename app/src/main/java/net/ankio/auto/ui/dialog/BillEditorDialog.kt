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

package net.ankio.auto.ui.dialog

import android.view.View
import net.ankio.auto.R
import net.ankio.auto.adapter.ezbookkeeping.UploadReview
import net.ankio.auto.ui.utils.ToastUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import net.ankio.auto.databinding.FloatEditorRefactoredBinding
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.api.BaseSheetDialog
import net.ankio.auto.ui.api.bindAs
import net.ankio.auto.ui.dialog.components.ActionButtonsComponent
import net.ankio.auto.ui.dialog.components.AmountDisplayComponent
import net.ankio.auto.ui.dialog.components.BasicInfoComponent
import net.ankio.auto.ui.dialog.components.BookHeaderComponent
import net.ankio.auto.ui.dialog.components.PaymentInfoComponent
import net.ankio.auto.ui.dialog.components.RuleInfoComponent
import net.ankio.auto.ui.dialog.components.TransactionTypeSelectorComponent
import net.ankio.auto.utils.BillTool
import net.ankio.auto.utils.isManual
import net.ankio.auto.utils.isValidManualAmount
import net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingSyncManager
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel


/**
 * 账单编辑对话框 - 组件协调器模式
 *
 * 职责：
 * - 协调各个UI组件的初始化和数据流
 * - 处理组件间的通信和状态同步
 * - 管理对话框的生命周期和回调
 *
 * 设计原则：
 * 1. 单一职责：只做组件协调，不处理具体UI逻辑
 * 2. 数据流清晰：统一的初始化和刷新机制
 * 3. 无特殊情况：用配置驱动，而非条件分支
 *
 * 使用方式：
 * ```kotlin
 * BillEditorDialog.create(activity)
 *     .setBillInfo(billInfo)
 *     .setOnConfirm { bill -> processBill(bill) }
 *     .setOnCancel { bill -> handleCancel(bill) }
 *     .show()
 * ```
 */
class BillEditorDialog internal constructor(
    context: android.content.Context
) : BaseSheetDialog<FloatEditorRefactoredBinding>(context) {

    private var billInfoModel: BillInfoModel? = null
    private var onResolved: (() -> Unit)? = null

    internal fun showSyncStatus(reload: () -> Unit) = apply { onResolved = reload }

    private fun displaySyncStatus(saved: BillInfoModel) {
        launch {
            val status = EzBookkeepingSyncManager.status(saved) ?: return@launch
            if (!uiReady()) return@launch
            binding.syncStatus.text = status.messages.joinToString("\n") { ctx.getString(it) }
            binding.syncStatus.visibility = View.VISIBLE
            val discountLink = status.discountLink
            if (discountLink != null) {
                binding.reviewSync.visibility = View.VISIBLE
                binding.reviewSync.setText(R.string.ezb_discount_sync)
                binding.reviewSync.setOnClickListener {
                    if (billInfoModel != saved) {
                        ToastUtils.info(R.string.ezb_discount_save_first)
                        return@setOnClickListener
                    }
                    binding.reviewSync.isEnabled = false
                    launch discount@{
                        val result = EzBookkeepingSyncManager.completeDiscount(saved, discountLink)
                        if (!uiReady()) return@discount
                        if (result.getOrNull()?.id != null) {
                            ToastUtils.info(R.string.ezb_status_linked)
                            onResolved?.invoke()
                            dismiss()
                        } else {
                            ToastUtils.error(R.string.ezb_status_review_failed)
                            binding.reviewSync.isEnabled = true
                            displaySyncStatus(saved)
                        }
                    }
                }
                return@launch
            }
            binding.reviewSync.setText(R.string.ezb_status_review)
            binding.reviewSync.visibility = if (status.review == null) View.GONE else View.VISIBLE
            val record = status.review ?: return@launch
            binding.reviewSync.setOnClickListener {
                fun resolveRecord(remoteId: String?) {
                    if (!uiReady() || !binding.reviewSync.isEnabled) return
                    binding.reviewSync.isEnabled = false
                    launch resolve@{
                        val result = EzBookkeepingSyncManager.resolve(saved, UploadReview(record, remoteId))
                        if (!uiReady()) return@resolve
                        if (result.getOrNull()?.id != null) {
                            ToastUtils.info(R.string.ezb_status_linked)
                            onResolved?.invoke()
                            dismiss()
                        } else {
                            ToastUtils.error(R.string.ezb_status_review_failed)
                            binding.reviewSync.isEnabled = true
                            displaySyncStatus(saved)
                        }
                    }
                }

                val dialog = BaseSheetDialog.create<EditorDialogBuilder>(ctx)
                    .setTitleInt(status.messages.first())
                    .setHint(R.string.ezb_status_review_hint)
                    .setInputType(android.text.InputType.TYPE_CLASS_NUMBER)
                    .setMessage("")
                    .setNegativeButton(R.string.cancel_msg) { _, _ -> }
                    .setEditorPositiveButton(R.string.ezb_status_review_action) { input ->
                        val id = input.trim()
                        if (id.matches(Regex("[1-9][0-9]{0,19}"))) resolveRecord(id)
                        else ToastUtils.error(R.string.ezb_status_review_invalid)
                    }
                dialog.addCustomView(com.google.android.material.button.MaterialButton(
                    dialog.context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    setText(R.string.ezb_status_retry_absent)
                    setOnClickListener {
                        if (dialog.getText().isNotBlank()) {
                            ToastUtils.error(R.string.ezb_status_retry_clear)
                        } else {
                            dialog.dismiss()
                            resolveRecord(null)
                        }
                    }
                })
                dialog.show()
            }
        }
    }
    private var onCancelClick: ((billInfoModel: BillInfoModel) -> Unit)? = null
    private var deferOnCancel = false
    private var onConfirmClick: ((billInfoModel: BillInfoModel) -> Unit)? = null

    // 核心状态
    private var currentBillType = BillType.Expend

    // 组件实例 - 避免重复创建，支持直接刷新
    private lateinit var bookHeaderComponent: BookHeaderComponent
    private lateinit var amountDisplayComponent: AmountDisplayComponent
    private lateinit var ruleInfoComponent: RuleInfoComponent
    private lateinit var transactionTypeSelectorComponent: TransactionTypeSelectorComponent
    private lateinit var paymentInfoComponent: PaymentInfoComponent
    private lateinit var basicInfoComponent: BasicInfoComponent
    private lateinit var actionButtonsComponent: ActionButtonsComponent

    /**
     * 设置账单信息
     * @param billInfo 账单信息模型
     * @return 当前对话框实例，支持链式调用
     */
    fun setBillInfo(billInfo: BillInfoModel) = apply {
        this.billInfoModel = billInfo // 直接引用，确保父账单编辑后能同步更新
        this.currentBillType = BillTool.getType(billInfo.type)

        // 统一刷新所有组件
        if (uiReady()) refreshAllComponents()
    }


    /**
     * 链式配置方法 - 参考BookHeaderComponent的简洁设计
     */
    fun setOnCancel(defer: Boolean = false, callback: (billInfoModel: BillInfoModel) -> Unit) = apply {
        deferOnCancel = defer
        this.onCancelClick = callback
    }

    fun setOnConfirm(callback: (billInfoModel: BillInfoModel) -> Unit) = apply {
        this.onConfirmClick = callback
    }

    override fun onViewCreated(view: View?) {
        super.onViewCreated(view)

        // 基础设置
        val parent = view?.parent as? View ?: return
        parent.setPadding(0, 0, 0, 0)

        // 创建组件实例（只创建一次）
        createAllComponents()

        // 初始化组件数据
        refreshAllComponents()
        if (billInfoModel?.let { it.isManual && it.id == 0L } == true) {
            binding.amountDisplay.amountContainer.post {
                if (uiReady()) binding.amountDisplay.amountContainer.performClick()
            }
        }
        if (onResolved != null) billInfoModel?.copy()?.let(::displaySyncStatus)

        // 设置全局刷新监听 - 直接调用各组件的刷新方法
        launch {
            refreshEvent.collect {
                Logger.d("refresh all components")
                refreshAllComponents()
            }
        }
        Logger.d("账单编辑器初始化")
    }

    /**
     * 创建所有组件实例 - 只在对话框创建时执行一次
     */
    private fun createAllComponents() {
        bookHeaderComponent = binding.bookHeader.bindAs(::BookHeaderComponent)
        amountDisplayComponent = binding.amountDisplay.bindAs(::AmountDisplayComponent)
        ruleInfoComponent = binding.ruleInfo.bindAs(::RuleInfoComponent)
        transactionTypeSelectorComponent = binding.transactionTypeSelector.bindAs(::TransactionTypeSelectorComponent)
        paymentInfoComponent = binding.paymentInfo.bindAs(::PaymentInfoComponent)
        basicInfoComponent = binding.basicInfo.bindAs(::BasicInfoComponent)
        actionButtonsComponent = binding.actionButtons.bindAs(::ActionButtonsComponent)

        // 设置操作按钮事件（只需要设置一次）
        setupActionButtonEvents()
    }

    /**
     * 刷新所有组件 - 确保数据一致性
     */
    private fun refreshAllComponents() {
        val billInfo = billInfoModel ?: return
        Logger.d("刷新所有组件，账单ID：${billInfo.id}")
        
        // 更新基础状态
        currentBillType = BillTool.getType(billInfo.type)
        binding.bookHeader.editorTitle.setText(
            when {
                billInfo.isManual && billInfo.id == 0L -> R.string.manual_bill
                billInfo.state == BillState.Wait2Edit -> R.string.bill_review_title
                else -> R.string.bill_edit_title
            }
        )

        // 统一更新所有组件 - 消除组件间的数据不一致
        if (::bookHeaderComponent.isInitialized) bookHeaderComponent.setBillInfo(billInfo)
        if (::amountDisplayComponent.isInitialized) amountDisplayComponent.setBillInfo(billInfo)
        if (::ruleInfoComponent.isInitialized) ruleInfoComponent.setBillInfo(billInfo)
        if (::transactionTypeSelectorComponent.isInitialized) transactionTypeSelectorComponent.setBillInfo(
            billInfo
        )
        if (::paymentInfoComponent.isInitialized) paymentInfoComponent.setBillInfo(billInfo)
        if (::basicInfoComponent.isInitialized) basicInfoComponent.setBillInfo(billInfo)
        if (::actionButtonsComponent.isInitialized) actionButtonsComponent.setBillInfo(billInfo)
    }


    /**
     * 设置操作按钮事件 - 使用组件属性
     */
    private fun setupActionButtonEvents() {
        if (deferOnCancel) actionButtonsComponent.showDeferLabel()
        actionButtonsComponent.beforeConfirm = check@{
            if (billInfoModel?.let { it.isManual && !it.money.isValidManualAmount() } == true) {
                ToastUtils.error(R.string.manual_bill_amount_error)
                binding.amountDisplay.amountContainer.performClick()
                return@check false
            }
            val issue = billInfoModel?.let { EzBookkeepingSyncManager.accountIssue(it) }
            if (issue != null) {
                val pending = billInfoModel
                val view = binding.root
                paymentInfoComponent.promptAccount(issue) {
                    view.post {
                        if (view.isAttachedToWindow && billInfoModel === pending) {
                            actionButtonsComponent.confirm()
                        }
                    }
                }
            }
            issue == null
        }
        actionButtonsComponent.setOnCancelClickListener {
            val billInfo = billInfoModel ?: return@setOnCancelClickListener
            dismiss()
            onCancelClick?.invoke(billInfo)
        }
        actionButtonsComponent.setOnConfirmClickListener { remember ->
            saveBill(remember)
        }
    }


    /**
     * 保存账单 - 简化的保存逻辑
     */
    private fun saveBill(remember: () -> Unit) {
        val billInfo = billInfoModel ?: return
        if (billInfo.isManual && billInfo.id == 0L) {
            val confirm = binding.actionButtons.confirmButton
            if (!confirm.isEnabled) return
            confirm.isEnabled = false
            val draft = billInfo.copy()
            BillTool.saveBill(draft, onSaved = {
                if (uiReady()) dismiss()
                onConfirmClick?.invoke(draft)
            }, onComplete = {
                if (draft.id == 0L) confirm.isEnabled = true
            })
            return
        }
        BillTool.saveBill(billInfo, onSaved = {
            onResolved?.invoke()
            remember()
        })
        onConfirmClick?.invoke(billInfo)
        dismiss()
    }


    /**
     * 软键盘显示时滚动到底部
     */
    override fun onImeVisible() {
        // 提前获取 ScrollView 引用，避免异步执行时 binding 已被置空导致崩溃
        val scroll = runCatching { binding.scrollView }.getOrNull() ?: return
        scroll.post {
            if (scroll.isAttachedToWindow) {
                scroll.fullScroll(View.FOCUS_DOWN)
            }
        }
    }


    companion object {
        // 组件刷新事件流 - 简单直接
        val refreshEvent = MutableSharedFlow<Boolean>(replay = 1)


        fun notifyRefresh() {
            refreshEvent.tryEmit(true)
        }

    }
}
