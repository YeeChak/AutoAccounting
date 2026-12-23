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

import net.ankio.auto.databinding.ComponentActionButtonsBinding
import net.ankio.auto.ui.api.BaseComponent
import net.ankio.auto.utils.PrefManager
import net.ankio.auto.utils.isManual
import androidx.core.view.isVisible
import org.ezbook.server.db.model.BillInfoModel
import com.google.gson.Gson
import net.ankio.auto.App
import net.ankio.auto.http.api.CategoryRuleAPI
import net.ankio.auto.storage.Logger
import org.ezbook.server.db.model.CategoryRuleModel
import net.ankio.auto.ui.utils.ToastUtils
import net.ankio.auto.http.api.AssetsMapAPI
import org.ezbook.server.db.model.AssetsMapModel
import org.ezbook.server.constant.BillType
import org.ezbook.server.tools.runCatchingExceptCancel

/**
 * 操作按钮组件 - 专用于账单编辑对话框
 *
 * 职责：
 * - 提供取消和确认操作按钮
 * - 处理按钮点击事件
 *
 * 使用方式：
 * ```kotlin
 * val actionButtons = binding.actionButtons.bindAs(::ActionButtonsComponent)
 * actionButtons.setBillInfo(billInfoModel)
 * actionButtons.setOnCancelClickListener {
 *     // 处理取消逻辑
 * }
 * actionButtons.setOnConfirmClickListener {
 *     // 处理确认逻辑
 * }
 * ```
 */
class ActionButtonsComponent(
    binding: ComponentActionButtonsBinding
) : BaseComponent<ComponentActionButtonsBinding>(binding) {

    private var onCancelClickListener: (() -> Unit)? = null
    private var onConfirmClickListener: ((() -> Unit) -> Unit)? = null
    internal var beforeConfirm: () -> Boolean = { true }

    internal fun showDeferLabel() {
        binding.cancelButton.setText(net.ankio.auto.R.string.ezb_defer_bill)
    }

    private lateinit var billInfoModel: BillInfoModel

    /** 对话框打开时的分类名，用于检测用户是否手动修改了分类 */
    private var initialCateName: String = ""
    private var originalAccounts: Pair<String, String>? = null

    override fun onComponentCreate() {
        super.onComponentCreate()
        setupCheckboxes()
        setupClickListeners()
    }

    /**
     * 设置账单信息
     */
    fun setBillInfo(billInfoModel: BillInfoModel) {
        if (!::billInfoModel.isInitialized || this.billInfoModel.id != billInfoModel.id) {
            originalAccounts = billInfoModel.accountNameFrom to billInfoModel.accountNameTo
            initialCateName = billInfoModel.cateName
        }
        this.billInfoModel = billInfoModel
        refresh()
    }

    /**
     * 刷新显示
     */
    fun refresh() {
        binding.rememberOptions.isVisible = !billInfoModel.isManual
    }

    /**
     * 初始化复选框状态并监听变更，双向同步 PrefManager
     */
    private fun setupCheckboxes() {
        // 初始状态与 PrefManager 同步
        binding.checkboxRememberCategory.isChecked = PrefManager.rememberCategory
        binding.checkboxRememberAsset.isChecked = PrefManager.autoAssetMapping

        // 用户切换时写回设置
        binding.checkboxRememberCategory.setOnCheckedChangeListener { _, isChecked ->
            PrefManager.rememberCategory = isChecked
        }
        binding.checkboxRememberAsset.setOnCheckedChangeListener { _, isChecked ->
            PrefManager.autoAssetMapping = isChecked
        }
    }

    /**
     * 设置取消按钮点击监听器
     *
     * @param listener 取消点击回调
     */
    fun setOnCancelClickListener(listener: () -> Unit) {
        onCancelClickListener = listener
    }

    /**
     * 设置确认按钮点击监听器
     *
     * @param listener 确认点击回调
     */
    fun setOnConfirmClickListener(listener: (() -> Unit) -> Unit) {
        onConfirmClickListener = listener
    }


    /**
     * 设置点击事件监听器
     */
    private fun setupClickListeners() {
        binding.cancelButton.setOnClickListener {
            onCancelClickListener?.invoke()
        }

        binding.confirmButton.setOnClickListener { confirm() }
    }

    // 只有点过保存后弹出的账户选择器才会继续这次保存。
    internal fun confirm() {
        if (!beforeConfirm()) return
        if (billInfoModel.isManual) {
            onConfirmClickListener?.invoke {}
            return
        }
        val bill = billInfoModel.copy()
        val category = binding.checkboxRememberCategory.isChecked &&
            initialCateName != bill.cateName && !bill.needReCategory()
        val assets = binding.checkboxRememberAsset.isChecked
        val original = originalAccounts
        onConfirmClickListener?.invoke {
            if (assets) rememberAssetMap(bill, original)
            if (category) rememberCategoryAuto(bill)
        }
    }

    /**
     * 记住资产映射
     *
     * 用 rawAccountNameFrom/To（映射前的原始名）作为查询 key，
     * 与当前 accountNameFrom/To 比较：不同则说明发生了映射或用户修改，
     * 尝试更新映射表；mapName 已一致时自动跳过，不会重复写入。
     */
    private fun rememberAssetMap(billInfoModel: BillInfoModel, originalAccounts: Pair<String, String>?) {

        // 构建 (原始名, 当前资产名) 对，raw == current 说明无需映射，直接过滤
        val pairs: List<Pair<String, String>> = when (billInfoModel.type) {
            BillType.Expend, BillType.Income, BillType.ExpendReimbursement,
            BillType.IncomeRefund, BillType.IncomeReimbursement -> listOf(
                billInfoModel.rawAccountNameFrom to billInfoModel.accountNameFrom
            )

            BillType.Transfer -> listOf(
                billInfoModel.rawAccountNameFrom to billInfoModel.accountNameFrom,
                billInfoModel.rawAccountNameTo to billInfoModel.accountNameTo
            )

            BillType.ExpendLending, BillType.ExpendRepayment -> listOf(
                billInfoModel.rawAccountNameFrom to billInfoModel.accountNameFrom
            )

            BillType.IncomeLending, BillType.IncomeRepayment -> listOf(
                billInfoModel.rawAccountNameTo to billInfoModel.accountNameTo
            )
        }
            .filter { (raw, curr) -> raw.isNotBlank() && curr.isNotBlank() && raw != curr }

        val changes = pairs.filter { (raw, selected) ->
            val original = if (raw == billInfoModel.rawAccountNameFrom) originalAccounts?.first else originalAccounts?.second
            selected != original && raw.trim() !in setOf("微信支付", "支付宝支付", "银行卡", "微信", "支付宝") &&
                pairs.none { it.first == raw && it.second != selected }
        }
        if (changes.isEmpty()) return

        App.launchIO {
            changes.forEach { (rawName, newName) ->
                val model = AssetsMapAPI.getByName(rawName) ?: AssetsMapModel().apply { name = rawName }
                if (model.regex) return@forEach
                if (model.mapName != newName) {
                    model.mapName = newName
                    runCatchingExceptCancel {
                        AssetsMapAPI.put(model)
                    }.onFailure { e ->
                        Logger.d("更新资产映射失败: ${e.message}")
                    }
                }
            }
        }
    }

    /**
     * 自动记住分类
     * 规则：
     * - 使用 shopItem 与 shopName 作为匹配条件（包含匹配）
     * - 两者都为空则不保存
     * - 去重逻辑在服务端执行：同键规则将被替换
     */
    private fun rememberCategoryAuto(billInfoModel: BillInfoModel) {
        // Saving may complete after the editor has released its binding.
        val app = net.ankio.auto.autoApp
        val shopItem = org.ezbook.server.tools.categoryMemoryKey(billInfoModel.shopItem)
        val shopName = org.ezbook.server.tools.categoryMemoryKey(billInfoModel.shopName)
        if (shopItem.isEmpty() && shopName.isEmpty()) return

        // 构建待保存的规则模型（自动生成）
        val model = CategoryRuleModel().apply {
            creator = "system"
            enabled = true
            sort = 0
        }

        // 生成 element 列表（与编辑组件保持同一结构）
        val elements = mutableListOf<MutableMap<String, Any>>()
        val typeCondition = "type === '${billInfoModel.type.name}'"
        val label = when (billInfoModel.type) {
            BillType.Expend -> app.getString(net.ankio.auto.R.string.type_for_pay)
            BillType.Income -> app.getString(net.ankio.auto.R.string.type_for_income)
            BillType.Transfer -> app.getString(net.ankio.auto.R.string.float_transfer)
            else -> billInfoModel.type.name
        }
        elements.add(mutableMapOf("type" to "type", "js" to typeCondition,
            "text" to app.getString(net.ankio.auto.R.string.type_pay, label)))
        if (shopName.isNotEmpty()) {
            elements.add(
                mutableMapOf(
                    "type" to "shopName",
                    "js" to "shopName.indexOf(\"${escapeForJs(shopName)}\")!==-1",
                    "text" to "商家包含【$shopName】",
                    "select" to 0,
                    "content" to shopName
                )
            )
        }
        if (shopItem.isNotEmpty()) {
            elements.add(
                mutableMapOf(
                    "type" to "shopItem",
                    "js" to "shopItem.indexOf(\"${escapeForJs(shopItem)}\")!==-1",
                    "text" to "商品包含【$shopItem】",
                    "select" to 0,
                    "content" to shopItem
                )
            )
        }
        elements.add(
            mutableMapOf(
                "book" to billInfoModel.bookName,
                "category" to billInfoModel.cateName,
                "id" to "-1"
            )
        )
        model.element = Gson().toJson(elements)

        // 生成 js 条件表达式
        val cond = buildString {
            var first = true
            if (shopName.isNotEmpty()) {
                append("shopName.indexOf(\"${escapeForJs(shopName)}\")!==-1")
                first = false
            }
            if (shopItem.isNotEmpty()) {
                if (!first) append(" && ")
                append("shopItem.indexOf(\"${escapeForJs(shopItem)}\")!==-1")
            }
        }
        val gson = Gson()
        val result = gson.toJson(mapOf("book" to billInfoModel.bookName, "category" to billInfoModel.cateName))
        model.js = "if($typeCondition && $cond){ return $result }"

        // 直接保存，由服务端去重
        App.launchIO {
            try {
                if (CategoryRuleAPI.put(model) <= 0L) return@launchIO
                Logger.i("已自动记住分类: ${billInfoModel.cateName}")
                // 成功提示
                ToastUtils.info(
                    app.getString(
                        net.ankio.auto.R.string.remember_category_success,
                        billInfoModel.cateName
                    )
                )
            } catch (e: Exception) {
                Logger.d("记住分类失败: ${e.message}")
            }
        }
    }

    private fun escapeForJs(input: String): String = Gson().toJson(input).drop(1).dropLast(1)

}
