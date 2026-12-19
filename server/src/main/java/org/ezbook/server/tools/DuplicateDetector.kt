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

package org.ezbook.server.tools

import org.ezbook.server.db.Db
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.log.ServerLog

/**
 * 重复账单检测器
 *
 * 职责：识别并合并重复账单（同一笔交易的不同通知源）
 *
 * 重复账单的定义：同一笔交易通过不同渠道产生的多条记录
 */
object DuplicateDetector {

    /**
     * 检测重复账单
     *
     * @param billInfoModel 当前账单
     * @return 匹配到的重复账单（父账单），如果没有匹配则返回null
     */
    suspend fun detect(billInfoModel: BillInfoModel): BillInfoModel? {
        ServerLog.d("去重：开始，bill=${billInfoModel}")

        // 检查是否启用自动去重
        if (!SettingUtils.autoGroup()) {
            ServerLog.d("去重：未启用，跳过")
            return null
        }

        // 查找可能重复的账单
        val potentialDuplicates = findPotentialDuplicates(billInfoModel)
        ServerLog.d("去重：候选数量=${potentialDuplicates.size}")

        // 查找并处理重复账单
        return selectParent(billInfoModel, potentialDuplicates)
            ?.also { parentBill ->
                ServerLog.d("去重：命中父账单 parentId=${parentBill.id}, currentId=${billInfoModel.id}")
                process(parentBill, billInfoModel)
            }
    }

    /**
     * 查找指定时间范围和金额的潜在重复账单
     */
    private suspend fun findPotentialDuplicates(bill: BillInfoModel): List<BillInfoModel> {
        // 从设置中读取时间阈值（秒），转换为毫秒
        val timeThresholdSeconds = SettingUtils.autoGroupTimeThreshold()
        val timeWindowMillis = timeThresholdSeconds * 1000L

        val startTime = bill.time - timeWindowMillis
        val endTime = bill.time + timeWindowMillis

        ServerLog.d("去重：候选查询 id=${bill.id}, 金额=${bill.money}, 时间窗口=${timeThresholdSeconds}秒, 时间范围=$startTime-$endTime")
        return Db.get().billInfoDao().query(bill.money, startTime, endTime, bill.type)
    }

    fun selectParent(current: BillInfoModel, candidates: List<BillInfoModel>): BillInfoModel? {
        val matching = candidates.filter { it.id != current.id && isDuplicate(current, it) }
        // Multiple purchases at the same shop: an exact, unique timestamp beats an arbitrary first row.
        return matching.singleOrNull() ?: matching.singleOrNull { it.time == current.time && it.time > 0 }
    }

    private val spaces = Regex("\\s+")
    private fun String.label() = trim().replace(spaces, " ")

    /** DAO already restricts the time window. Never group on amount and time alone. */
    fun isDuplicate(a: BillInfoModel, b: BillInfoModel): Boolean {
        fun conflict(left: String, right: String) =
            left.isNotBlank() && right.isNotBlank() && left.trim() != right.trim()
        val source = a.accountNameFrom.trim()
        val other = b.accountNameFrom.trim()
        val noticeAndOcr = (a.channel == "NOTICE" && b.channel == "OCR") ||
            (a.channel == "OCR" && b.channel == "NOTICE")
        val sameAccount = source.isNotEmpty() && (source == other ||
            (noticeAndOcr && other.isNotEmpty() && AccountClues.sameFundingSource(source, other)))
        val shop = a.shopName.label()
        val otherShop = b.shopName.label()
        if (a.money != b.money || a.type != b.type || a.currencyCode() != b.currencyCode() ||
            conflict(a.bookName, b.bookName) || (!sameAccount && conflict(source, other)) ||
            conflict(a.accountNameTo, b.accountNameTo) || conflict(shop, otherShop) ||
            (a.fee != 0.0 && b.fee != 0.0 && a.fee != b.fee)
        ) return false
        val sameShop = shop.isNotBlank() && shop == otherShop
        val sameItem = a.shopItem.isNotBlank() && a.shopItem.trim() == b.shopItem.trim()
        if (!sameShop && !(sameItem && sameAccount)) return false
        if (a.time == b.time && a.time > 0) {
            return !conflict(a.shopItem, b.shopItem) &&
                (sameAccount || sameItem || (a.app.isNotBlank() && a.app == b.app))
        }
        if (a.channel.isBlank() || b.channel.isBlank() ||
            a.channel.split(' ').any { it in b.channel.split(' ') }
        ) return false
        if (conflict(a.shopItem, b.shopItem)) return false
        if (a.generateByAi() && b.generateByAi()) {
            return sameShop && sameAccount && sameItem && noticeAndOcr
        }
        return sameShop && (sameAccount || sameItem)
    }

    /**
     * 处理重复账单
     *
     * 职责：标记去重关系、合并基础数据、持久化
     * 不负责：分类决策（返回后由 BillService 统一处理）
     */
    private suspend fun process(
        parentBill: BillInfoModel,
        currentBill: BillInfoModel
    ) {
        ServerLog.d("去重：合并 parentId=${parentBill.id}, currentId=${currentBill.id}")

        // 设置去重关系
        currentBill.groupId = parentBill.id

        // An already confirmed remote transaction must not be rewritten by a later notification.
        if (parentBill.state != org.ezbook.server.constant.BillState.Synced) {
            BillMerger.mergeBillData(currentBill, parentBill)
            BillMerger.saveBillGroup(currentBill, parentBill)
        }



        ServerLog.d("去重：合并完成，parentId=${parentBill.id}, childId=${currentBill.id}")
    }
}

