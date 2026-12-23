package net.ankio.auto.adapter.ezbookkeeping

internal const val ACCOUNT_TYPE_SINGLE = 1
internal const val ACCOUNT_TYPE_MULTI_SUB = 2
internal const val CAT_TYPE_INCOME = 1
internal const val CAT_TYPE_EXPENSE = 2
internal const val CAT_TYPE_TRANSFER = 3
internal const val TX_TYPE_ADJUSTMENT = 1
internal const val TX_TYPE_INCOME = 2
internal const val TX_TYPE_EXPENSE = 3
internal const val TX_TYPE_TRANSFER = 4

data class EzApiResponse<T>(val success: Boolean?, val result: T?, val errorCode: Int?, val errorMessage: String?)
data class EzUserProfile(val username: String, val nickname: String?, val defaultCurrency: String, val defaultAccountId: String?)
data class EzAccount(
    val id: String, val name: String, val parentId: String, val category: Int,
    val type: Int, val currency: String, val displayOrder: Int = 0, val hidden: Boolean = false,
    val subAccounts: List<EzAccount>? = null,
    val balance: String? = null, val isLiability: Boolean = false,
    val creditCycle: EzCreditCycle? = null,
)
data class EzCreditCycle(val due: String, val nextDue: String, val billed: String, val unbilled: String)

data class EzCategory(
    val id: String, val name: String, val parentId: String, val type: Int,
    val displayOrder: Int = 0, val hidden: Boolean = false, val subCategories: List<EzCategory>? = null,
)
data class EzTag(
    val id: String, val name: String, val groupId: String, val displayOrder: Int = 0, val hidden: Boolean = false,
)
data class EzTagGroup(val id: String, val name: String, val displayOrder: Int = 0)
data class EzTransactionCreateRequest(
    val type: Int, val categoryId: String, val time: Long, val utcOffset: Int,
    val sourceAccountId: String, val sourceAmount: Long, val destinationAccountId: String? = null,
    val destinationAmount: Long? = null, val hideAmount: Boolean = false, val tagIds: List<String>? = null,
    val comment: String, val clientSessionId: String, val expectedBalance: String? = null,
)
data class EzTransactionCategoryRef(val id: String? = null, val name: String? = null)
data class EzTransactionItem(
    val id: String,
    val type: Int = TX_TYPE_EXPENSE,
    val categoryId: String? = null,
    val category: EzTransactionCategoryRef? = null,
    val time: Long = 0L,
    val sourceAccountId: String? = null,
    val sourceAmount: Long = 0L,
    val comment: String? = null,
    val destinationAccountId: String? = null,
    val destinationAmount: Long? = null,
)
data class EzTransactionPageResponse(val items: List<EzTransactionItem>? = null)

data class EzTransactionDeleteRequest(val id: String)
data class EzTransactionResponse(val id: String?)
data class EzCachedAccount(
    val id: String, val rawName: String, val parentName: String?, val displayName: String,
    val currency: String, val category: Int, val displayOrder: Int,
)
data class EzCachedCategory(
    val id: String, val name: String, val parentId: String, val parentName: String, val type: Int, val displayOrder: Int,
)
data class EzCachedTag(val id: String, val name: String)
data class EzMetadataSnapshot(
    val accounts: List<EzCachedAccount>, val categories: List<EzCachedCategory>, val tags: List<EzCachedTag>,
)
data class EzSyncSummary(val accountsCount: Int, val categoriesCount: Int, val tagsCount: Int, val defaultCurrency: String)
