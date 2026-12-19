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

package org.ezbook.server.tools

import org.ezbook.server.ai.tools.AssetTool
import org.ezbook.server.constant.BillType
import org.ezbook.server.db.Db
import org.ezbook.server.db.model.AssetsMapModel
import org.ezbook.server.db.model.AssetsModel
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.log.ServerLog

/**
 * 资产映射工具类
 *
 * 负责将账单中的原始账户名称映射为标准化的资产名称，支持多种映射方式：
 * - 直接资产查找：在资产表中查找完全匹配的名称
 * - 自定义映射：使用用户定义的映射规则
 * - 正则表达式匹配：使用模式匹配进行灵活映射
 * - 空映射创建：为未知账户创建占位符映射
 *
 * 设计特性：
 * - 线程安全的缓存机制，避免重复数据库查询
 * - 责任链模式的映射查找，逻辑清晰易维护
 * - 智能的错误处理，确保系统稳定性
 */
class AssetsMap {

    // 懒加载缓存：首次访问时从数据库加载，后续复用内存数据
    private var assets: List<AssetsModel>? = null
    private var assetsMap: List<AssetsMapModel>? = null

    private suspend fun getAssets() = assets ?: Db.get().assetsDao().load().also { assets = it }

    private suspend fun getAssetsMap() =
        assetsMap ?: Db.get().assetsMapDao().list().also { assetsMap = it }

    /**
     * 设置资产映射
     *
     * 对账单的来源账户和目标账户进行映射处理，将原始账户名称转换为标准化的资产名称
     *
     * @param billInfoModel 账单信息模型，会直接修改其中的账户名称字段
     * @param useAi 调用方是否允许AI参与映射（路由或批处理可强制关闭）
     *
     * 注意：必须运行在IO线程中，因为涉及数据库操作
     */
    suspend fun setAssetsMap(billInfoModel: BillInfoModel, useAi: Boolean = true) {
        // 检查资产管理器是否启用
        if (!SettingUtils.featureAssetManager()) {
            ServerLog.d("资产管理未启用，跳过映射处理")
            return
        }

        // 始终使用 raw 字段做查找和创建，不可用时回退到当前值（兼容历史数据重映射）
        val rawFrom = billInfoModel.rawAccountNameFrom.ifBlank { billInfoModel.accountNameFrom }
        val rawTo = billInfoModel.rawAccountNameTo.ifBlank { billInfoModel.accountNameTo }

        // 有原始名时先还原，避免重映射时残留旧映射结果
        if (billInfoModel.rawAccountNameFrom.isNotBlank()) {
            billInfoModel.accountNameFrom = billInfoModel.rawAccountNameFrom
        }
        if (billInfoModel.rawAccountNameTo.isNotBlank()) {
            billInfoModel.accountNameTo = billInfoModel.rawAccountNameTo
        }
        ServerLog.d("开始资产映射: type=${billInfoModel.type} rawFrom='$rawFrom' rawTo='$rawTo'")

        // 处理来源账户映射
        if (shouldMap(rawFrom, billInfoModel.type, isTo = false)) {
            mapAccount(rawFrom, rawTo, billInfoModel, useAi = useAi)?.let { mappedName ->
                billInfoModel.accountNameFrom = mappedName
                ServerLog.d("来源账户映射: '$rawFrom' -> '$mappedName'")
            }
        } else {
            ServerLog.d("跳过来源账户映射: '$rawFrom'")
        }

        // 处理目标账户映射
        if (shouldMap(rawTo, billInfoModel.type, isTo = true)) {
            mapAccount(
                rawTo,
                rawFrom,
                billInfoModel,
                isAccountName2 = true,
                useAi = useAi
            )?.let { mappedName ->
                billInfoModel.accountNameTo = mappedName
                ServerLog.d("目标账户映射: '$rawTo' -> '$mappedName'")
            }
        } else {
            ServerLog.d("跳过目标账户映射: '$rawTo'")
        }

        ServerLog.d("资产映射完成: ${billInfoModel.type} | ${billInfoModel.accountNameFrom} -> ${billInfoModel.accountNameTo}")
    }

    /**
     * 判断是否需要映射
     * @param rawName 原始账户名
     * @param type 账单类型
     * @param isTo true=目标账户, false=来源账户
     */
    private fun shouldMap(rawName: String, type: BillType, isTo: Boolean): Boolean {
        if (rawName.isEmpty()) return false
        val skipTypes = if (isTo) {
            listOf(BillType.ExpendLending, BillType.ExpendRepayment)
        } else {
            listOf(BillType.IncomeLending, BillType.IncomeRepayment)
        }
        return type !in skipTypes
    }

    /**
     * 映射单个账户
     *
     * 责任链按优先级顺序处理：
     * 1. 直接资产查找 - 在资产表中查找完全匹配
     * 2. 自定义映射查找 - 使用用户定义的映射规则
     * 3. 正则表达式匹配 - 使用模式匹配进行灵活映射
     * 4. 过于宽泛的账户名（如以"支付"结尾）跳过以下自动策略
     * 5. 优先采用唯一的卡号或钱包线索，卡号冲突时停止推断
     * 6. 按设置建立映射占位符或用候选账户做 AI 映射
     *
     * @param rawName 原始账户名称（映射前）
     * @param rawOtherName 对方原始账户名称（传给AI做上下文）
     * @param billInfoModel 账单模型，用于判断是否AI生成
     * @param isAccountName2 是否为目标账户名（避免双向AI映射冲突）
     * @param useAi 调用方是否允许AI参与映射
     * @return 映射后的账户名称，null表示无法映射
     */
    private suspend fun mapAccount(
        rawName: String,
        rawOtherName: String,
        billInfoModel: BillInfoModel,
        isAccountName2: Boolean = false,
        useAi: Boolean = true
    ): String? {
        ServerLog.d("映射账户开始: rawName='$rawName' isAccountName2=$isAccountName2")
        if (rawName.isBlank()) {
            ServerLog.d("映射账户跳过: 账户名为空")
            return null
        }

        // 1. 直接资产查找 - 最高优先级
        getAssets().firstOrNull { it.name == rawName }?.let { asset ->
            ServerLog.d("直接资产查找命中: '${asset.name}'")
            return asset.name
        }

        // 2. 自定义映射查找（若 mapName 为空则跳过继续后续策略）
        getAssetsMap().firstOrNull { it.name == rawName && it.mapName.isNotBlank() }?.let {
            ServerLog.d("自定义映射命中: '${it.name}' -> '${it.mapName}'")
            return it.mapName
        }

        // 3. 正则表达式匹配（若 mapName 为空则跳过）
        getAssetsMap().filter { it.regex && it.mapName.isNotBlank() }.firstOrNull { mapping ->
            runCatchingExceptCancel { Regex(mapping.name).containsMatchIn(rawName) }.getOrElse { false }
        }?.let { mapping ->
            ServerLog.d("正则映射命中: /${mapping.name}/ -> '${mapping.mapName}'")
            return mapping.mapName
        }

        if (rawName.endsWith("支付") && !AccountClues.hasNumber(rawName)) return null

        val names = getAssets().filter {
            it.type != org.ezbook.server.constant.AssetsType.BORROWER &&
                it.type != org.ezbook.server.constant.AssetsType.CREDITOR
        }.map { it.name }
        AccountClues.match(rawName, names)?.let { return it }
        // Do not let a model break a tie between cards or override the opposite side.
        if (AccountClues.hasNumber(rawName)) return null
        if (!billInfoModel.generateByAi() && SettingUtils.autoAssetMap() &&
            getAssetsMap().none { it.name == rawName }
        ) {
            runCatchingExceptCancel {
                Db.get().assetsMapDao().insert(AssetsMapModel().apply { name = rawName })
            }
        }
        if (useAi && !isAccountName2 && SettingUtils.featureAiAvailable() && SettingUtils.aiAssetMapping()) {
            val options = AccountClues.candidates(rawName, names)
            if (options.isEmpty()) return null
            val targets = if (billInfoModel.type == BillType.Transfer)
                AccountClues.candidates(rawOtherName, names) else emptyList()
            val json = AssetTool().execute(rawOtherName, rawName, billInfoModel.app, billInfoModel.type,
                (options + targets).distinct())
            json?.safeGetString("asset1")?.takeIf { it.isNotBlank() && it in targets }?.let {
                billInfoModel.accountNameTo = it
            }
            return json?.safeGetString("asset2")?.takeIf { it.isNotBlank() && it in options }
        }
        return null
    }
}
