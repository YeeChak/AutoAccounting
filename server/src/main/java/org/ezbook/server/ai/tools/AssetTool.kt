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

package org.ezbook.server.ai.tools

import com.google.gson.Gson
import com.google.gson.JsonObject
import org.ezbook.server.ai.AiFeature
import org.ezbook.server.ai.AiManager
import org.ezbook.server.ai.publicAiMessage
import org.ezbook.server.constant.DefaultData
import org.ezbook.server.log.ServerLog
import org.ezbook.server.tools.SettingUtils
import org.ezbook.server.tools.runCatchingExceptCancel

class AssetTool {

    /**
     * 获取资产映射提示词
     * 优先使用用户自定义的提示词，如果为空则使用默认值
     */
    private suspend fun getPrompt(): String {
        val customPrompt = SettingUtils.aiAssetMappingPrompt()
        return customPrompt.ifBlank {
            DefaultData.AI_ASSET_MAPPING_PROMPT
        }
    }

    /**
     * 执行资产映射
     * @param asset1 目标账户线索
     * @param asset2 来源账户线索
     * @param app 来源应用
     * @param billType 账单类型
     */
    suspend fun execute(
        asset1: String,
        asset2: String,
        app: String,
        billType: org.ezbook.server.constant.BillType,
        candidates: List<String>,
    ): JsonObject? {
        val prompt = getPrompt()
        val data = Gson().toJson(
            hashMapOf(
                "asset1" to asset1,
                "asset2" to asset2
            )
        )
        if (candidates.isEmpty()) return null
        val assetsNames = Gson().toJson(candidates)
        // 组装上下文信息，帮助 AI 区分同名资产
        val user = """
Input:
- Context:
  - Source App: $app
  - Bill Type: $billType
- Raw Data: 
  ```
  $data
  ``` 
- Assets Data:
  ```
  $assetsNames
  ```     
        """.trimIndent()

        // 调用 AI 进行资产名匹配
        ServerLog.d("调用AI进行资产匹配...")


        // 解析 AI 响应为 JSON，如失败则记录错误并返回空
        return runCatchingExceptCancel {
            val resp = AiManager.getInstance().request(prompt, user, feature = AiFeature.ASSET).getOrThrow()
            Gson().fromJson(resp, JsonObject::class.java)
        }
            .onFailure { ServerLog.e("AI资产匹配失败：${it.publicAiMessage()}") }
            .getOrNull()
    }
}
