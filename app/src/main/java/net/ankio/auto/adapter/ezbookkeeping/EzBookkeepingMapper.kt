package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import org.ezbook.server.constant.AssetsType
import org.ezbook.server.constant.BillType
import org.ezbook.server.constant.Currency
import org.ezbook.server.constant.Setting
import org.ezbook.server.db.model.AssetsModel
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.db.model.BookBillModel
import org.ezbook.server.db.model.CategoryModel
import org.ezbook.server.db.model.TagModel
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.TimeZone

internal fun firstSelectedBillId(extendData: String): String? =
    extendData.splitToSequence(',').map(String::trim).firstOrNull(String::isNotEmpty)

enum class EzAccountIssue { PAYMENT, RECEIPT, TRANSFER_FROM, TRANSFER_TO, SAME_ACCOUNT }

object EzBookkeepingMapper {
    private val gson = Gson()
    private fun String.key() = trim().lowercase(Locale.ROOT)
    private val otherNames = setOf("其他", "其它", "other")

    // Metadata sync replaces these lists. Retain only the latest index and keep ambiguous names ambiguous.
    private class Accounts(val source: List<EzCachedAccount>) {
        val names = source.map { it.displayName }
        val display = source.groupBy { it.displayName.key() }
        val aliases = source.flatMap { account ->
            listOfNotNull(account.rawName.key(), account.parentName?.let { "$it - ${account.rawName}".key() })
                .distinct().map { it to account }
        }.groupBy({ it.first }, { it.second })
    }

    private class Categories(val source: EzMetadataSnapshot) {
        val types = source.categories.groupBy { it.type }
        val labels = source.categories.groupBy { it.type to "${it.parentName} - ${it.name}".key() }
        val parents = source.categories.groupBy { it.type to it.parentName.key() }
        val tags = source.tags.groupBy { it.name.key() }
    }

    @Volatile private var accountIndex: Accounts? = null
    @Volatile private var categoryIndex: Categories? = null
    private fun index(accounts: List<EzCachedAccount>) =
        accountIndex?.takeIf { it.source === accounts } ?: Accounts(accounts).also { accountIndex = it }
    private fun index(snapshot: EzMetadataSnapshot) =
        categoryIndex?.takeIf { it.source === snapshot } ?: Categories(snapshot).also { categoryIndex = it }

    fun flattenAccounts(accounts: List<EzAccount>): List<EzCachedAccount> {
        fun EzAccount.cached(parent: String?) =
            EzCachedAccount(id, name.trim(), parent, name.trim(), currency, category, displayOrder)

        var leaves = accounts.filter { !it.hidden && it.parentId == "0" }.flatMap { account ->
            when (account.type) {
                ACCOUNT_TYPE_SINGLE -> listOf(account.cached(null))
                ACCOUNT_TYPE_MULTI_SUB -> account.subAccounts.orEmpty()
                    .filter { !it.hidden && it.type == ACCOUNT_TYPE_SINGLE && it.parentId == account.id }
                    .map { it.cached(account.name.trim()) }
                else -> emptyList()
            }
        }.sortedWith(compareBy({ it.displayOrder }, { it.id })).distinctBy { it.id }

        fun disambiguate(rename: (EzCachedAccount) -> String) {
            val counts = leaves.groupingBy { it.displayName.key() }.eachCount()
            leaves = leaves.map { if (counts[it.displayName.key()] == 1) it else it.copy(displayName = rename(it)) }
        }
        disambiguate { it.parentName?.let { parent -> "$parent - ${it.rawName}" } ?: it.rawName }
        disambiguate { "${it.displayName} (${it.currency})" }
        disambiguate { "${it.displayName} #${it.id.takeLast(4)}" }
        val used = mutableSetOf<String>()
        return leaves.map { leaf ->
            var name = leaf.displayName
            var suffix = 2
            while (!used.add(name.key())) name = "${leaf.displayName} ($suffix)".also { suffix++ }
            leaf.copy(displayName = name)
        }
    }

    fun toAutoAssets(cachedAccounts: List<EzCachedAccount>): List<AssetsModel> = cachedAccounts.map { account ->
        AssetsModel().apply {
            name = account.displayName
            sort = account.displayOrder
            type = if (account.category == 3 || account.category == 5) AssetsType.CREDIT else AssetsType.NORMAL
            currency = Currency.entries.firstOrNull { it.name.equals(account.currency, true) } ?: Currency.CNY
            extras = gson.toJson(mapOf("ezbAccountId" to account.id, "currency" to account.currency))
        }
    }

    fun flattenCategories(categoryMap: Map<Int, List<EzCategory>>): List<EzCachedCategory> =
        categoryMap.toSortedMap().flatMap { (type, categories) ->
            categories.filter { !it.hidden && it.parentId == "0" && it.type == type }.flatMap { parent ->
                parent.subCategories.orEmpty()
                    .filter { !it.hidden && it.parentId == parent.id && it.type == type }
                    .map { EzCachedCategory(it.id, it.name.trim(), parent.id, parent.name.trim(), type, it.displayOrder) }
            }
        }.sortedWith(compareBy({ it.displayOrder }, { it.id }))

    fun toAutoCategories(categoryMap: Map<Int, List<EzCategory>>, bookRemoteId: String): List<CategoryModel> {
        val children = flattenCategories(categoryMap).groupBy { it.parentId }
        fun model(id: String, label: String, parentId: String, order: Int, billType: BillType) =
            CategoryModel().apply {
                remoteId = id
                name = label
                remoteParentId = parentId
                remoteBookId = bookRemoteId
                sort = order
                type = billType
            }
        return listOf(CAT_TYPE_INCOME to BillType.Income, CAT_TYPE_EXPENSE to BillType.Expend)
            .flatMap { (type, billType) ->
                categoryMap[type].orEmpty().flatMap { parent ->
                    val leaves = children[parent.id].orEmpty().filter { it.type == type }
                    if (parent.hidden || parent.parentId != "0" || leaves.isEmpty()) emptyList()
                    else listOf(model(parent.id, parent.name.trim(), "-1", parent.displayOrder, billType)) +
                        leaves.map { model(it.id, it.name, parent.id, it.displayOrder, billType) }
                }
            }
    }

    fun toAutoTags(tags: List<EzTag>, groups: List<EzTagGroup>): Pair<List<TagModel>, List<EzCachedTag>> {
        val groupNames = groups.associate { it.id to it.name }
        val visible = tags.filterNot { it.hidden }.sortedWith(compareBy({ it.displayOrder }, { it.id }))
        return visible.map { tag ->
            TagModel().apply {
                name = tag.name.trim()
                group = groupNames[tag.groupId] ?: "其他"
            }
        } to visible.map { EzCachedTag(it.id, it.name.trim()) }
    }

    fun toBookBills(items: List<EzTransactionItem>, categories: List<EzCachedCategory>): List<BookBillModel> =
        items.filter { it.type == TX_TYPE_EXPENSE && it.sourceAmount > 0 && !it.id.isNullOrBlank() }
            .map { item ->
                BookBillModel().apply {
                    remoteId = item.id
                    remoteBookId = EzBookkeepingAdapter.BOOK_REMOTE_ID
                    money = BigDecimal.valueOf(item.sourceAmount).movePointLeft(2).toDouble()
                    time = item.time * 1000L
                    category = item.category?.name?.trim()?.takeIf { it.isNotEmpty() }
                        ?: categories.firstOrNull { it.id == item.categoryId }?.name.orEmpty()
                    remark = item.comment.orEmpty()
                    type = Setting.HASH_BILL
                }
            }

    fun buildTransactionRequest(
        bill: BillInfoModel, snapshot: EzMetadataSnapshot, config: EzBookkeepingConfig,
        timeZone: TimeZone = TimeZone.getDefault(),
        refundOriginal: EzTransactionItem? = null,
    ): EzTransactionCreateRequest {
        val refundRefId = if (bill.type == BillType.IncomeRefund) firstSelectedBillId(bill.extendData) else null
        val linkedRefund = bill.type == BillType.IncomeRefund && (refundOriginal != null || refundRefId != null)
        val (transactionType, categoryType) = when (bill.type) {
            BillType.Transfer -> TX_TYPE_TRANSFER to CAT_TYPE_TRANSFER
            BillType.ExpendRepayment -> if (bill.accountNameFrom.isNotBlank() && bill.accountNameTo.isNotBlank()) {
                TX_TYPE_TRANSFER to CAT_TYPE_TRANSFER
            } else TX_TYPE_EXPENSE to CAT_TYPE_EXPENSE
            BillType.IncomeRefund -> if (linkedRefund) TX_TYPE_EXPENSE to CAT_TYPE_EXPENSE
            else TX_TYPE_INCOME to CAT_TYPE_INCOME
            BillType.Income, BillType.IncomeLending, BillType.IncomeRepayment,
            BillType.IncomeReimbursement -> TX_TYPE_INCOME to CAT_TYPE_INCOME
            else -> TX_TYPE_EXPENSE to CAT_TYPE_EXPENSE
        }
        if (!bill.money.isFinite() || bill.money <= 0) {
            throw EzBookkeepingException.MappingError("The bill must have a positive, finite amount.")
        }
        // A discounted repayment is entered at face value. Only the paid portion moves between accounts.
        val discounted = transactionType == TX_TYPE_TRANSFER && bill.fee > 0
        if (discounted && (!bill.fee.isFinite() || bill.fee >= bill.money || bill.id <= 0)) {
            throw EzBookkeepingException.MappingError("Check the repayment total and discount.")
        }
        val amount = if (discounted) BigDecimal.valueOf(bill.money).subtract(BigDecimal.valueOf(bill.fee))
            else BigDecimal.valueOf(bill.money)
        val minorAmount = minorUnits(amount)
        val sourceAmount = if (linkedRefund) -minorAmount else minorAmount
        val originalAccount = if (linkedRefund) snapshot.accounts.firstOrNull { it.id == refundOriginal?.sourceAccountId }
        else null
        val (source, destination) = resolveAccounts(
            bill, snapshot.accounts, config.defaultAccountName, transactionType, originalAccount
        ) { issue ->
            throw EzBookkeepingException.MappingError("Account selection required: $issue", issue)
        }
        if (discounted && !source.currency.equals(destination?.currency, true)) {
            throw EzBookkeepingException.MappingError("Discounted repayments require accounts in the same currency.")
        }
        val destinationAmount = destination?.let {
            val cm = bill.currencyModel()
            when {
                source.currency.equals(it.currency, true) || !cm.rate.isFinite() || cm.rate <= 0 -> sourceAmount
                source.currency.equals(cm.code, true) && it.currency.equals(cm.baseCurrency, true) ->
                    minorUnits(amount.multiply(BigDecimal.valueOf(cm.rate)))
                source.currency.equals(cm.baseCurrency, true) && it.currency.equals(cm.code, true) ->
                    minorUnits(amount.divide(BigDecimal.valueOf(cm.rate), 2, RoundingMode.HALF_UP))
                else -> sourceAmount
            }
        }
        val originalCategory = if (linkedRefund) snapshot.categories.firstOrNull {
            it.type == CAT_TYPE_EXPENSE && it.id == refundOriginal?.categoryId
        } else null
        val (category, usedFallback) = originalCategory?.let { it to false }
            ?: resolveCategory(bill, snapshot, categoryType, config)
        val marker = if (usedFallback && bill.cateName.isNotBlank() && bill.cateName.key() !in otherNames) {
            "[原分类: ${truncateByCodePoints(bill.cateName.trim(), 248)}]"
        } else ""
        val originalId = if (linkedRefund) refundRefId ?: refundOriginal?.id else null
        val refundMarker = originalId?.takeIf { it.isNotBlank() }
            ?.let { "[退款原账单: #${truncateByCodePoints(it, 240)}]" }.orEmpty()
        val baseComment = appendCommentMarker(bill.remark, marker)
        val comment = if (refundMarker.isEmpty() || refundMarker in baseComment) {
            baseComment
        } else {
            val remark = bill.remark.replace(refundMarker, "").trim()
            val remaining = 254 - refundMarker.codePointCount(0, refundMarker.length)
            appendCommentMarker(appendCommentMarker(remark, marker, remaining), refundMarker)
        }
        val timeMillis = bill.time.takeIf { it > 0 } ?: System.currentTimeMillis()
        val seconds = (timeMillis / 1_000).coerceAtLeast(1)
        val tags = index(snapshot).tags
        return EzTransactionCreateRequest(
            type = transactionType,
            categoryId = category.id,
            time = seconds,
            utcOffset = (timeZone.getOffset(timeMillis) / 60_000).coerceIn(-720, 840),
            sourceAccountId = source.id,
            sourceAmount = sourceAmount,
            destinationAccountId = destination?.id,
            destinationAmount = destinationAmount,
            tagIds = bill.getTagList().mapNotNull { tags[it.key()]?.singleOrNull()?.id }
                .distinct().take(10).takeIf { it.isNotEmpty() },
            comment = comment,
            clientSessionId = if (bill.id > 0) "autoaccounting-bill-${bill.id}" else "autoaccounting-ts-$seconds-$sourceAmount",
        )
    }

    fun buildTransferExtra(
        bill: BillInfoModel, transfer: EzTransactionCreateRequest, snapshot: EzMetadataSnapshot,
    ): EzTransactionCreateRequest? {
        if (transfer.type != TX_TYPE_TRANSFER || bill.fee <= 0) return buildTransferFee(bill, transfer, snapshot)
        val discount = minorUnits(BigDecimal.valueOf(bill.fee))
        if (discount != minorUnits(BigDecimal.valueOf(bill.money)) - transfer.sourceAmount) {
            throw EzBookkeepingException.MappingError("Invalid transfer discount.")
        }
        return transfer.copy(
            type = TX_TYPE_ADJUSTMENT, categoryId = "0",
            sourceAccountId = requireNotNull(transfer.destinationAccountId), sourceAmount = discount,
            destinationAccountId = null, destinationAmount = null,
            comment = appendCommentMarker(bill.remark, "[还款优惠 #${bill.id}]"),
            clientSessionId = "${transfer.clientSessionId}-discount",
        )
    }

    fun buildTransferFee(
        bill: BillInfoModel, transfer: EzTransactionCreateRequest, snapshot: EzMetadataSnapshot,
    ): EzTransactionCreateRequest? {
        if (transfer.type != TX_TYPE_TRANSFER || bill.fee >= 0) return null
        if (!bill.fee.isFinite() || bill.id <= 0) {
            throw EzBookkeepingException.MappingError("请先保存账单并检查转账手续费。")
        }
        val expenses = index(snapshot).types[CAT_TYPE_EXPENSE].orEmpty()
        val withdrawal = "提现" in bill.shopItem || "提现" in bill.shopName || "提现" in bill.remark
        val names = if (withdrawal) listOf("提现手续费", "withdrawal fee") else emptyList()
        val category = (names + listOf("手续费", "转账手续费", "银行手续费", "手续费及佣金", "transfer fee", "bank fees", "fees", "fee"))
            .firstNotNullOfOrNull { name -> expenses.firstOrNull { it.name.key() == name } }
            ?: expenses.firstOrNull { it.parentName.key() in otherNames && it.name.key() in setOf("未细分", "未分类", "uncategorized") }
            ?: expenses.firstOrNull { it.name.key() in otherNames }
            ?: throw EzBookkeepingException.MappingError("请在 ezBookkeeping 创建“手续费”支出子分类，然后同步分类。")
        val label = if (withdrawal) "提现手续费" else "转账手续费"
        return transfer.copy(
            type = TX_TYPE_EXPENSE, categoryId = category.id,
            sourceAmount = minorUnits(BigDecimal.valueOf(-bill.fee)),
            destinationAccountId = null, destinationAmount = null,
            comment = appendCommentMarker(bill.remark, "[$label #${bill.id}]"),
            clientSessionId = "${transfer.clientSessionId}-fee",
        )
    }

    // 预检只覆盖编辑器能直接选择账户的类型。已关联退款还需查询远端原单。
    internal fun accountIssue(
        bill: BillInfoModel, accounts: List<EzCachedAccount>, defaultName: String,
    ): EzAccountIssue? {
        if (bill.isChild() || accounts.isEmpty()) return null
        val type = when (bill.type) {
            BillType.Expend, BillType.ExpendReimbursement -> TX_TYPE_EXPENSE
            BillType.Income, BillType.IncomeReimbursement -> TX_TYPE_INCOME
            BillType.IncomeRefund -> if (firstSelectedBillId(bill.extendData) == null) TX_TYPE_INCOME else return null
            BillType.Transfer -> TX_TYPE_TRANSFER
            else -> return null
        }
        resolveAccounts(bill, accounts, defaultName, type, null) { return it }
        return null
    }

    private inline fun resolveAccounts(
        bill: BillInfoModel, accounts: List<EzCachedAccount>, defaultName: String,
        type: Int, original: EzCachedAccount?,
        missing: (EzAccountIssue) -> Nothing,
    ): Pair<EzCachedAccount, EzCachedAccount?> {
        val from = resolveBillAccount(bill.accountNameFrom, accounts)
        if (type == TX_TYPE_TRANSFER) {
            val source = from ?: missing(EzAccountIssue.TRANSFER_FROM)
            val target = resolveBillAccount(bill.accountNameTo, accounts) ?: missing(EzAccountIssue.TRANSFER_TO)
            if (source.id == target.id) missing(EzAccountIssue.SAME_ACCOUNT)
            return source to target
        }
        val income = type == TX_TYPE_INCOME
        val account = from ?: original
            ?: (if (income) resolveBillAccount(bill.accountNameTo, accounts) else null)
            ?: resolveAccount(defaultName, accounts)
            ?: missing(if (income) EzAccountIssue.RECEIPT else EzAccountIssue.PAYMENT)
        return account to null
    }

    private fun resolveBillAccount(name: String, accounts: List<EzCachedAccount>): EzCachedAccount? {
        if (name.isBlank()) return null
        resolveAccount(name, accounts)?.let { return it }
        val matched = org.ezbook.server.tools.AccountClues.match(name, index(accounts).names)
            ?: return null
        return accounts.singleOrNull { it.displayName == matched }
    }

    private fun resolveAccount(name: String, accounts: List<EzCachedAccount>): EzCachedAccount? {
        if (name.isBlank()) return null
        val key = name.key()
        val lookup = index(accounts)
        return lookup.display[key]?.singleOrNull() ?: lookup.aliases[key]?.singleOrNull()
    }

    private fun resolveCategory(
        bill: BillInfoModel, snapshot: EzMetadataSnapshot, type: Int, config: EzBookkeepingConfig,
    ): Pair<EzCachedCategory, Boolean> {
        val lookup = index(snapshot)
        val options = lookup.types[type].orEmpty()
        val (parent, child) = bill.categoryPair()
        val primary = lookup.parents[type to parent.key()].orEmpty()
        val exact = lookup.labels[type to bill.cateName.key()]?.singleOrNull()
            ?: primary.singleOrNull { it.name.key() == child.key() }
        if (exact != null) return exact to false
        if (child.isBlank()) options.singleOrNull { it.name.key() == parent.key() }?.let { return it to false }
        if (primary.isNotEmpty()) return (primary.firstOrNull { it.name.key() in otherNames } ?: primary.first()) to true
        if (type == CAT_TYPE_TRANSFER) {
            val repayment = if (bill.type == BillType.ExpendRepayment) options.firstOrNull { category ->
                listOf("还款", "repayment", "credit").any { it in category.name.key() }
            } else null
            val chosen = repayment ?: options.firstOrNull { it.id == config.defaultTransferCategoryId }
                ?: options.firstOrNull { it.name.key() in setOf("一般转账", "general transfer", "转账") }
                ?: options.firstOrNull()
            if (chosen != null) return chosen to false
        }
        return (options.firstOrNull { it.name.key() in otherNames }
            ?: throw EzBookkeepingException.MappingError("Choose a visible ezBookkeeping sub-category for this bill type.")) to true
    }

    private fun minorUnits(amount: BigDecimal): Long = try {
        amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
            .takeIf { it > 0 } ?: throw ArithmeticException()
    } catch (_: ArithmeticException) {
        throw EzBookkeepingException.MappingError("The bill amount is outside the supported range.")
    }

    private fun appendCommentMarker(remark: String, marker: String, limit: Int = 255): String {
        val markerLength = marker.codePointCount(0, marker.length)
        if (marker.isEmpty() || markerLength > limit) return truncateByCodePoints(remark, limit)
        if (remark.isBlank() || markerLength == limit) return marker
        return truncateByCodePoints(remark, limit - markerLength - 1) + " " + marker
    }

    internal fun truncateByCodePoints(value: String, limit: Int): String =
        if (value.codePointCount(0, value.length) <= limit) value else value.substring(0, value.offsetByCodePoints(0, limit))
}
