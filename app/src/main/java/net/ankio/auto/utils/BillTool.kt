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

package net.ankio.auto.utils

import android.net.Uri
import androidx.core.content.ContextCompat
import com.google.android.material.textview.MaterialTextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import net.ankio.auto.App
import net.ankio.auto.BuildConfig
import net.ankio.auto.R
import net.ankio.auto.adapter.AppAdapterManager
import net.ankio.auto.adapter.QianJiAdapter
import net.ankio.auto.autoApp
import net.ankio.auto.constant.WorkMode
import net.ankio.auto.http.api.BillAPI
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.utils.BillPresentation
import net.ankio.auto.ui.utils.ToastUtils
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.models.ResultModel
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds

object BillTool {

    /**
     * 获取页面显示颜色
     */
    fun getColor(type: BillType): Int {
        val isExpenseRed = PrefManager.isExpenseRed

        return when (type) {
            BillType.Expend -> if (isExpenseRed) R.color.aa_rose else R.color.aa_good
            BillType.Income -> if (isExpenseRed) R.color.aa_good else R.color.aa_rose
            BillType.Transfer -> R.color.aa_accent
            else -> R.color.aa_rose
        }
    }

    /**
     * 获取箭头图标
     */
    fun getIcon(type: BillType): Int {
        val isIncomeUp = PrefManager.isIncomeUp

        return when (type) {
            BillType.Income -> if (isIncomeUp) R.drawable.ic_trending_up else R.drawable.ic_trending_down
            BillType.Expend -> if (isIncomeUp) R.drawable.ic_trending_down else R.drawable.ic_trending_up
            BillType.Transfer -> R.drawable.ic_swap_horiz
            else -> R.drawable.ic_trending_down
        }
    }

    /**
     * 获取背景drawable
     */
    fun getBackground(type: BillType): Int {
        val isExpenseRed = PrefManager.isExpenseRed

        return when (type) {
            BillType.Expend -> if (isExpenseRed) R.drawable.bg_danger_icon else R.drawable.bg_success_icon
            BillType.Income -> if (isExpenseRed) R.drawable.bg_success_icon else R.drawable.bg_danger_icon

            else -> R.drawable.bg_danger_icon
        }
    }

    /**
     * 获取账单类型的完整样式信息
     * @return Triple(colorRes, iconRes, backgroundRes)
     */
    fun getStyle(type: BillType): Triple<Int, Int, Int> {
        return Triple(getColor(type), getIcon(type), getBackground(type))
    }

    /**
     * 格式化金额显示
     * 只显示数字，不带货币符号
     */
    fun formatAmount(amount: Double): String {
        return String.format(Locale.getDefault(), "%.2f", amount)
    }

    fun getType(type: BillType): BillType {
        return when (type) {
            BillType.ExpendReimbursement -> BillType.Expend
            BillType.ExpendLending -> BillType.Expend
            BillType.ExpendRepayment -> BillType.Expend
            BillType.IncomeLending -> BillType.Income
            BillType.IncomeRepayment -> BillType.Income
            BillType.IncomeReimbursement -> BillType.Income
            BillType.IncomeRefund -> BillType.Income
            else -> type
        }
    }


    fun setTextViewPrice(
        price: Double,
        type: BillType,
        view: MaterialTextView,
        numbers: NumberFormat,
        currencyUnit: String? = null
    ) {
        val t = getType(type)
        val color = ContextCompat.getColor(view.context, getColor(t))
        view.setTextColor(color)
        // 有货币单位则追加到金额后面，如 "- 100.0 USD"
        val suffix = if (currencyUnit.isNullOrEmpty()) "" else " $currencyUnit"
        val sign = when (t) {
            BillType.Expend, BillType.ExpendReimbursement, BillType.ExpendLending, BillType.ExpendRepayment -> {
                "- "
            }

            BillType.Income, BillType.IncomeLending, BillType.IncomeRepayment, BillType.IncomeReimbursement -> {
                "+ "
            }

            else -> ""
        }
        view.text =
            view.context.getString(R.string.bill_amount_format, sign, numbers.format(price), suffix)
    }

    /**
     * 获取多币种转换提示文本
     *
     * 当启用多币种且账单币种与本位币不同时，返回 "≈ 72.30 CNY" 格式的文本；
     * 否则返回 null。
     *
     * @param bill 账单信息
     * @return 转换文本或 null
     */
    fun getConversionText(bill: BillInfoModel): String? {
        if (!PrefManager.featureMultiCurrency) return null
        val model = bill.currencyModel()
        val baseCurrency = PrefManager.baseCurrency
        if (model.code == baseCurrency || model.code.isEmpty()) return null
        if (model.rate <= 0) return null
        val converted = bill.money * model.rate
        return "≈ ${formatAmount(converted)} $baseCurrency"
    }

    fun getCateName(category1: String, category2: String? = null): String {

        if (category2 === null) {
            return category1
        }
        return "$category1 - $category2"
    }

    private val syncingBills = AtomicBoolean(false)

    fun syncBills() {
        if (!syncingBills.compareAndSet(false, true)) return
        App.launch {
            try {
                syncBillsInOrder()
            } finally {
                syncingBills.set(false)
            }
        }
    }

    private suspend fun syncBillsInOrder() {
        // 开始同步提示
        ToastUtils.info(R.string.sync_starting)

        // 获取所有未同步的账单
        val billsToSync = BillAPI.sync()

        if (billsToSync.isEmpty()) {
            ToastUtils.info(R.string.sync_no_bills)
            return
        }

        val adapter = AppAdapterManager.adapter()
        var syncedCount = 0
        var failedCount = 0

        // 逐个同步账单
        billsToSync.forEach { bill ->
            try {
                val ok = adapter.syncBillSuspend(prepareBillForSync(bill, preserveAccounts = !adapter.isLocalApp()))
                if (adapter is QianJiAdapter && WorkMode.isXposedOrLSPatch()) {
                    waitSynced(bill.id)
                } else {
                    // Keep the original batch pacing for external activity launches.
                    val sleepMs = adapter.sleep().takeUnless { it == 0L && adapter.isLocalApp() } ?: 3000L
                    if (sleepMs > 0) delay(sleepMs.milliseconds)
                }
                if (ok) syncedCount++ else failedCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedCount++
                Logger.e("同步账单失败: ${bill.id}", e)
                // 继续同步其他账单，不因单个失败而中断
            }
        }

        val summary = if (failedCount > 0) {
            autoApp.getString(R.string.ezb_batch_summary, syncedCount, failedCount)
        } else autoApp.resources.getQuantityString(R.plurals.sync_completed, syncedCount, syncedCount)
        ToastUtils.info(summary)
    }

    /**
     * 按功能开关裁剪发往记账软件的账单副本。
     *
     * 本地库中的原始字段保持不变；只影响同步出去的内容：
     * - 关闭手续费/优惠：不传 fee
     * - 关闭资产管理：本地适配器不传账户，且 Transfer 降级为 Expend
     * - 远程账本保留账户及转账类型，以便验证账户并避免错记支出
     */
    fun prepareBillForSync(bill: BillInfoModel, preserveAccounts: Boolean = false): BillInfoModel {
        val syncBill = bill.copy()
        if (!PrefManager.featureFee) {
            syncBill.fee = 0.0
        }
        if (!preserveAccounts && !PrefManager.featureAssetManage) {
            if (syncBill.type == BillType.Transfer) {
                syncBill.type = BillType.Expend
            }
            syncBill.accountNameFrom = ""
            syncBill.accountNameTo = ""
        }
        return syncBill
    }

    /**
     * 等待账单被标记为已同步，超时即放弃。
     *
     * 钱迹写库成功后才回写状态；不等回执就拉起下一笔，
     * 多笔账单会在钱迹内并发处理，Hook 上下文互相覆盖导致串单、漏单。
     */
    private suspend fun waitSynced(id: Long) {
        withTimeoutOrNull(5000L.milliseconds) {
            while (BillAPI.get(id)?.state != BillState.Synced) {
                delay(200L.milliseconds)
            }
        }
    }

    suspend fun syncBill(billInfoModel: BillInfoModel): Boolean {
        val adapter = AppAdapterManager.adapter()
        val ok = adapter.syncBillSuspend(prepareBillForSync(billInfoModel, preserveAccounts = !adapter.isLocalApp()))
        val sleepMs = adapter.sleep()
        if (sleepMs > 0) delay(sleepMs.milliseconds)
        return ok
    }

    private fun showSavedBill(bill: BillInfoModel, @androidx.annotation.StringRes message: Int) {
        if (!PrefManager.showSuccessPopup) return
        val type = autoApp.getString(BillPresentation.typeLabel(bill.type))
        ToastUtils.billSaved(autoApp.getString(message, type, BillPresentation.amount(bill)))
    }

    fun saveBill(bill: BillInfoModel, onSaved: (() -> Unit)? = null, onComplete: (() -> Unit)? = null) {
        Logger.d("保存账单: ${bill.id}")

        // 更新状态
        bill.state = BillState.Edited

        // 异步保存
        App.launchIO {
            var released = false
            try {
                val response = BillAPI.put(bill)
                val adapter = AppAdapterManager.adapter()
                val result = response as? ResultModel<*>
                val savedId = result?.takeIf { it.code == 200 }?.data?.toString()?.toLongOrNull()
                if (savedId == null || savedId <= 0 || (bill.id > 0 && bill.id != savedId)) {
                    App.launch {
                        ToastUtils.error(R.string.save_failed)
                        onComplete?.invoke()
                    }
                    return@launchIO
                }
                if (bill.id == 0L || !adapter.isLocalApp()) bill.id = savedId
                // The remote adapter serializes uploads. Let the overlay handle the next bill immediately.
                released = adapter is net.ankio.auto.adapter.ezbookkeeping.EzBookkeepingAdapter
                val early = released
                if (early || onSaved != null) App.launch {
                    runCatching { onSaved?.invoke() }.onFailure { Logger.e("Remembering bill choices failed", it) }
                    if (early) {
                    showSavedBill(bill, R.string.bill_saved_locally)
                        onComplete?.invoke()
                    }
                }
                var syncSucceeded = true
                // 若未开启手动同步，则根据延迟同步阈值决定同步策略
                if (!PrefManager.manualSync && !bill.isChild()) {
                    val threshold = PrefManager.delayedSyncThreshold
                    if (threshold == 0) {
                        // 阈值为0表示实时同步，立即同步当前账单
                        syncSucceeded = syncBill(bill)
                    } else {
                        // 阈值大于0，检查未同步账单数量
                        val unsyncedCount = BillAPI.pendingCount()
                        Logger.d("未同步账单数量: $unsyncedCount, 阈值: $threshold")

                        // 如果未同步账单数量达到阈值，触发批量同步
                        if (unsyncedCount >= threshold) {
                            Logger.d("未同步账单达到阈值，触发批量同步")
                            syncBills()
                        }
                        // 否则延迟同步，不立即同步
                    }
                }
                Logger.d("账单保存成功: ${bill.id}")

                // 在UI线程执行回调
                if (!early) App.launch {
                    // 显示成功提示
                if (syncSucceeded) showSavedBill(bill, R.string.auto_success)

                    // 执行完成回调
                    onComplete?.invoke()
                }
            } catch (e: Exception) {
                Logger.e("账单保存失败: ${e.message}")
                if (!released) App.launch {
                    ToastUtils.error(R.string.save_failed)
                    onComplete?.invoke()
                }
            }
        }
    }

}

/** Uri.Builder 扩展：仅在 value 非空时追加参数 */
fun Uri.Builder.appendIfNotBlank(key: String, value: String) {
    if (value.isNotEmpty()) appendQueryParameter(key, value)
}
