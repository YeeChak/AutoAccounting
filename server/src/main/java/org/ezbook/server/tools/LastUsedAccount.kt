package org.ezbook.server.tools

import org.ezbook.server.constant.BillType
import org.ezbook.server.constant.Setting
import org.ezbook.server.db.model.BillInfoModel

/** 只预填单账户收支，保留原始识别字段，避免把历史选择当成资产映射。 */
suspend fun BillInfoModel.fillMissingAccount(
    accountsEnabled: suspend () -> Boolean = {
        // ezBookkeeping 在本地资产管理关闭时仍需同步账户。
        SettingUtils.featureAssetManager() ||
            SettingUtils.getString(Setting.BOOK_APP_ID, "") == "net.mayswind.ezbookkeeping"
    },
    lookup: suspend (String?) -> String?
) {
    if (type != BillType.Expend && type != BillType.Income) return
    if (accountNameFrom.isNotBlank() || accountNameTo.isNotBlank() ||
        rawAccountNameFrom.isNotBlank() || rawAccountNameTo.isNotBlank()
    ) return

    if (!accountsEnabled()) return
    val sameCategory = if (hasValidCategory()) lookup(cateName) else null
    accountNameFrom = sameCategory ?: lookup(null) ?: return
}
