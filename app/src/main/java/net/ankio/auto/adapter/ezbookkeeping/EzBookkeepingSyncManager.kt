package net.ankio.auto.adapter.ezbookkeeping

import android.net.Uri
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.ankio.auto.autoApp
import net.ankio.auto.constant.WorkMode
import net.ankio.auto.utils.BillTool
import org.ezbook.server.db.Db
import org.ezbook.server.tools.BillExportSignal
import net.ankio.auto.http.LocalNetwork
import net.ankio.auto.http.api.BillAPI
import net.ankio.auto.http.api.BookBillAPI
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.utils.ToastUtils
import net.ankio.auto.utils.PrefManager
import net.ankio.auto.utils.SystemUtils
import org.ezbook.server.constant.BillAction
import org.ezbook.server.constant.BillState
import org.ezbook.server.constant.BillType
import org.ezbook.server.constant.Setting
import org.ezbook.server.db.model.AssetsModel
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.db.model.BookNameModel
import org.ezbook.server.db.model.CategoryModel
import org.ezbook.server.db.model.TagModel
import org.ezbook.server.models.ResultModel
import org.ezbook.server.tools.runCatchingExceptCancel
import java.util.Locale

object EzBookkeepingSyncManager {
    private val client = EzBookkeepingClient()
    private val gson = Gson()
    private val syncMutex = Mutex()
    private val uploadMutex = Mutex()
    private val waitBillsMutex = Mutex()

    internal suspend fun <T> withBackupLock(block: suspend () -> T): T =
        uploadMutex.withLock { syncMutex.withLock { block() } }

    private data class RecentExpenses(val scope: String, val items: Map<String, EzTransactionItem>)

    @Volatile
    private var recentExpenses: RecentExpenses? = null

    private fun config(): EzBookkeepingConfig = EzBookkeepingConfig(
        EzBookkeepingConfig.normalizeServerUrl(PrefManager.ezBookkeepingUrl),
        PrefManager.ezBookkeepingToken.trim().takeIf { it.isNotEmpty() }
            ?: throw EzBookkeepingException.ConfigError("Set the API token in Recording Settings."),
        PrefManager.ezBookkeepingDefaultAccount,
        PrefManager.ezBookkeepingDefaultTransferCategoryId,
    )

    internal fun metadata(): EzMetadataSnapshot? =
        runCatching { EzBookkeepingMetadataStore.load(config()) }.getOrNull()

    internal fun accountIssue(bill: BillInfoModel): EzAccountIssue? {
        if (PrefManager.bookApp != EzBookkeepingAdapter.PKG || PrefManager.manualSync) return null
        val accounts = metadata()?.accounts ?: return null
        return EzBookkeepingMapper.accountIssue(bill, accounts, PrefManager.ezBookkeepingDefaultAccount)
    }

    suspend fun testConnection(): EzUserProfile = withContext(Dispatchers.IO) {
        val config = config()
        val profile = client.testConnection(config)
        EzRetryQueue.serverReached()
        profile.copy(
            username = profile.username.orEmpty().replace(config.apiToken, "[redacted]"),
            defaultCurrency = profile.defaultCurrency.orEmpty().replace(config.apiToken, "[redacted]"),
        )
    }

    suspend fun syncMetadata(): EzSyncSummary = withContext(Dispatchers.IO) {
        syncMutex.withLock { syncMetadata(config()) }.also { EzRetryQueue.serverReached() }
    }

    private fun ensureActiveConfig(expected: EzBookkeepingConfig) {
        val actual = config()
        if (actual.serverUrl != expected.serverUrl || actual.apiToken != expected.apiToken ||
            PrefManager.bookApp != EzBookkeepingAdapter.PKG
        ) throw EzBookkeepingException.ConfigError("Recording settings changed. Retry with the current settings.")
    }

    private suspend fun syncMetadata(config: EzBookkeepingConfig): EzSyncSummary {
        val profile = client.testConnection(config)
        val accounts = EzBookkeepingMapper.flattenAccounts(client.listAccounts(config))
        val categories = client.listCategories(config)
        val tags = client.listTags(config)
        val (autoTags, cachedTags) = EzBookkeepingMapper.toAutoTags(tags, client.listTagGroups(config))
        val snapshot = EzMetadataSnapshot(accounts, EzBookkeepingMapper.flattenCategories(categories), cachedTags)
        ensureActiveConfig(config)
        updateLocalMetadata(snapshot, categories, autoTags)
        ensureActiveConfig(config)
        PrefManager.defaultBook = EzBookkeepingAdapter.BOOK_NAME
        EzBookkeepingMetadataStore.save(config, snapshot)
        return EzSyncSummary(accounts.size, snapshot.categories.size, cachedTags.size,
            profile.defaultCurrency.orEmpty().replace(config.apiToken, "[redacted]"))
    }

    private suspend fun updateLocalMetadata(
        snapshot: EzMetadataSnapshot, sourceCategories: Map<Int, List<EzCategory>>, tags: List<TagModel>,
    ) {
        val bookId = EzBookkeepingAdapter.BOOK_REMOTE_ID
        val books = LocalNetwork.post<List<BookNameModel>>("book/list", "{}").getOrThrow().checkedData()
        val assets = localList<AssetsModel>("assets/list")
        val existingCategories = mutableListOf<CategoryModel>()
        for (book in books) {
            val remoteId = book.remoteId
            for (type in BillType.entries) {
                val query = "category/list?book=${Uri.encode(remoteId)}&type=${type.name}"
                val parents = localList<CategoryModel>("$query&parent=-1")
                existingCategories.addAll(parents)
                for (parent in parents) {
                    existingCategories.addAll(localList("$query&parent=${Uri.encode(parent.remoteId)}"))
                }
            }
        }
        val oldBook = books.firstOrNull { it.remoteId == bookId }
        if (books.any { it.name == EzBookkeepingAdapter.BOOK_NAME && it.remoteId != bookId }) {
            throw EzBookkeepingException.MappingError("A local book already uses the name ezBookkeeping. Rename it before syncing.")
        }
        val book = BookNameModel().apply {
            id = oldBook?.id ?: 0L
            remoteId = bookId
            name = EzBookkeepingAdapter.BOOK_NAME
        }
        fun nameKey(asset: AssetsModel) = asset.name.trim().lowercase(Locale.ROOT)
        val legacyAssets = assets.filter { assetKey(it) == null }
        val legacyByName = legacyAssets.associateBy(::nameKey)
        val previousAssets = assets.mapNotNull { asset -> assetKey(asset)?.let { it to asset } }.toMap()
        val newAssets = EzBookkeepingMapper.toAutoAssets(snapshot.accounts).onEach { asset ->
            asset.id = previousAssets[assetKey(asset)]?.id ?: legacyByName[nameKey(asset)]?.id ?: 0L
        }
        val syncedNames = newAssets.mapTo(mutableSetOf(), ::nameKey)
        val otherAssets = legacyAssets.filterNot { nameKey(it) in syncedNames }
        val previousCategories = existingCategories.filter { it.remoteBookId == bookId }.associateBy { it.remoteId }
        val newCategories = EzBookkeepingMapper.toAutoCategories(sourceCategories, bookId).onEach {
            it.id = previousCategories[it.remoteId]?.id ?: 0L
        }
        replaceLocal("book/put", books.filterNot { it.remoteId == bookId } + book)
        replaceLocal("assets/put", otherAssets + newAssets)
        replaceLocal("category/put", existingCategories.filterNot { it.remoteBookId == bookId }.distinctBy { it.id } + newCategories)
        if (tags.isNotEmpty()) {
            val existingNames = localList<TagModel>("tag/list?limit=0").map { it.name }.toMutableSet()
            for (tag in tags) {
                if (existingNames.add(tag.name)) postLocal("tag/put", tag)
            }
        }
    }

    internal fun accountOrderScope(): String? =
        runCatching { EzBookkeepingMetadataStore.identity(config()) }.getOrNull()

    internal fun assetKey(asset: AssetsModel): String? = runCatching {
        JsonParser.parseString(asset.extras).asJsonObject.get("ezbAccountId")?.asString
    }.getOrNull()

    private suspend inline fun <reified T> localList(path: String): List<T> =
        LocalNetwork.get<List<T>>(path).getOrThrow().checkedData()

    private fun <T> ResultModel<T>.checkedData(): T {
        if (code != 200) throw localFailure()
        return data ?: throw localFailure()
    }

    private suspend fun replaceLocal(path: String, rows: List<Any>) {
        val json = gson.toJson(rows)
        val result = LocalNetwork.post<JsonElement>("$path?md5=${SystemUtils.md5(json)}", json).getOrThrow()
        if (result.code != 200) throw localFailure()
    }

    private suspend fun postLocal(path: String, value: Any) {
        val result = LocalNetwork.post<JsonElement>(path, gson.toJson(value)).getOrThrow()
        if (result.code != 200) throw localFailure()
    }

    private fun localFailure() = EzBookkeepingException.MappingError("AutoAccounting could not save the sync result. Please retry.")

    suspend fun syncWaitBills(billAction: BillAction): Boolean = withContext(Dispatchers.IO) {
        waitBillsMutex.withLock {
            val expense = billAction == BillAction.SYNC_RECENT_EXPENSE_BILL
            val storageType = if (expense) Setting.HASH_BILL else Setting.HASH_BAOXIAO_BILL
            try {
                if (expense) {
                    val config = config()
                    ensureActiveConfig(config)
                    val items = client.listTransactions(config).take(50)
                EzRetryQueue.serverReached()
                    val categories = EzBookkeepingMetadataStore.load(config)?.categories.orEmpty()
                    val bills = EzBookkeepingMapper.toBookBills(items, categories)
                    ensureActiveConfig(config)
                    val result = BookBillAPI.put(ArrayList(bills), SystemUtils.md5(gson.toJson(bills)), storageType)
                    if ((result as? ResultModel<*>)?.code != 200) throw localFailure()
                    val itemsById = items.associateBy { it.id }
                    recentExpenses = RecentExpenses(
                        EzBookkeepingMetadataStore.identity(config),
                        bills.associate { it.remoteId to itemsById.getValue(it.remoteId) },
                    )
                } else {
                    val result = BookBillAPI.put(arrayListOf(), "", storageType)
                    if ((result as? ResultModel<*>)?.code != 200) throw localFailure()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (expense) recentExpenses = null
                BookBillAPI.put(arrayListOf(), "", storageType)
                val detail = if (error is EzBookkeepingException.ApiError) {
                    "HTTP ${error.httpCode}, API ${error.errorCode ?: "—"}"
                } else error.javaClass.simpleName
                Logger.e("ezBookkeeping bill selection failed: $detail")
                ToastUtils.error(error.ezUserMessage())
            }
            true
        }
    }

    fun hasRemoteBillLink(billId: Long): Boolean = billId > 0 && runCatching {
        val config = config()
        ensureActiveConfig(config)
        EzBookkeepingBillLinkStore.get(config, billId) != null
    }.getOrDefault(false)

    suspend fun deleteRemoteBill(billId: Long): Result<Boolean> = withContext(Dispatchers.IO) {
        uploadMutex.withLock {
            runCatchingExceptCancel {
                val config = config()
                ensureActiveConfig(config)
                val link = EzBookkeepingBillLinkStore.get(config, billId)
                    ?: throw EzBookkeepingException.MappingError("Missing ezBookkeeping transaction link.")
                deleteLinkedBill(link, EzBookkeepingBillLinkStore::put) { id ->
                    ensureActiveConfig(config)
                    client.deleteTransaction(config, id)
                }
                EzBookkeepingBillLinkStore.remove(config, billId)
                EzRetryQueue.remove(billId)
                EzUploadJournal.remove(billId)
                true
            }
        }
    }

    fun unlinkBill(billId: Long) {
        EzRetryQueue.remove(billId)
        EzUploadJournal.remove(billId)
        val config = runCatching { config() }.getOrNull() ?: return
        EzBookkeepingBillLinkStore.remove(config, billId)
    }

    fun clearBillLinks() {
        EzRetryQueue.clear()
        EzUploadJournal.clear()
        EzBookkeepingBillLinkStore.clear()
    }

    suspend fun uploadBill(bill: BillInfoModel) = attempt(bill, null)

    internal suspend fun status(bill: BillInfoModel): UploadStatus? = withContext(Dispatchers.IO) {
        if (PrefManager.bookApp != EzBookkeepingAdapter.PKG || bill.id <= 0 || bill.groupId != -1L ||
            (bill.state != BillState.Edited && bill.state != BillState.Synced)
        ) return@withContext null
        val config = runCatching { config() }.getOrNull()
            ?: return@withContext UploadStatus(listOf(net.ankio.auto.R.string.ezb_config_error))
        val ticket = PendingUpload(bill.id, bill.time, EzBookkeepingMetadataStore.identity(config))
        // A live POST also has a write-ahead marker. Let it finish before offering review.
        val snapshot = EzUploadJournal.get(bill.id)
        val state = if (snapshot?.attempt != null && uploadMutex.isLocked) {
            uploadMutex.withLock {
                runCatchingExceptCancel { readLocalBill(bill.id) }.getOrNull()?.state ?: bill.state
            }
        } else bill.state
        val record = if (snapshot?.attempt != null) EzUploadJournal.get(bill.id) else snapshot
        val history = EzBookkeepingBillLinkStore.get(config, bill.id)
        val queued = EzRetryQueue.contains(ticket)
        val manual = PrefManager.manualSync
        val threshold = PrefManager.delayedSyncThreshold
        val below = state == BillState.Edited && !manual && !queued && threshold > 0 &&
            record == null && history == null && BillAPI.pendingCountOrNull()?.let { it in 1 until threshold } == true
        val status = uploadStatus(state, ticket, record, history, queued, manual, below)
        if (state == BillState.Edited && PrefManager.featureFee && bill.type == BillType.Transfer &&
            bill.fee > 0 && bill.money > bill.fee && history != null && history.feeId == null &&
            record?.attempt == null && (record?.link == null || record.link == history)
        ) {
            val data = EzBookkeepingMetadataStore.load(config)
            val matches = data != null && runCatching {
                val main = EzBookkeepingMapper.buildTransactionRequest(bill, data, config)
                val extra = EzBookkeepingMapper.buildTransferExtra(bill, main, data)
                extra?.type == TX_TYPE_ADJUSTMENT && (history.planKey == uploadPlan(main, null) ||
                    history.planKey == uploadPlan(main, extra))
            }.getOrDefault(false)
            if (matches) {
                return@withContext UploadStatus(listOf(net.ankio.auto.R.string.ezb_discount_pending), discountLink = history)
            }
        }
        status
    }

    internal suspend fun completeDiscount(bill: BillInfoModel, link: RemoteLink) =
        attempt(bill, null, expectedLink = link)

    internal suspend fun resolve(bill: BillInfoModel, review: UploadReview) = attempt(bill, null, review)

    internal suspend fun retry(item: PendingUpload) = attempt(null, item)

    private suspend fun attempt(
        source: BillInfoModel?, pending: PendingUpload?, review: UploadReview? = null, expectedLink: RemoteLink? = null,
    ): Result<EzTransactionResponse> = withContext(Dispatchers.IO) {
        uploadMutex.withLock {
            if (pending != null && !EzRetryQueue.contains(pending)) {
                return@withLock Result.success(EzTransactionResponse(null))
            }
            var ticket = pending
            val result = runCatchingExceptCancel {
                val config = config()
                ensureActiveConfig(config)
                val scope = EzBookkeepingMetadataStore.identity(config)
                if (pending != null && (PrefManager.manualSync || pending.scope != scope)) {
                    return@runCatchingExceptCancel EzTransactionResponse(null)
                }
                val id = source?.id ?: requireNotNull(pending).id
                if (id <= 0) throw localFailure()
                if (source != null) ticket = PendingUpload(id, source.time, scope)
                val current = readLocalBill(id)
                if (current == null || current.state != BillState.Edited || current.groupId != -1L) {
                    if (current?.state == BillState.Synced) source?.state = BillState.Synced
                    return@runCatchingExceptCancel EzTransactionResponse(null)
                }
                if (pending != null && !pending.matches(current, scope)) {
                    return@runCatchingExceptCancel EzTransactionResponse(null)
                }
                ticket = PendingUpload(id, current.time, scope)
                val record = EzUploadJournal.get(id)
                if (record?.attempt != null && review == null) throw EzBookkeepingException.Unconfirmed()
                if (expectedLink != null && (!PrefManager.featureFee || current != source ||
                        current.type != BillType.Transfer || current.fee <= 0 || current.money <= current.fee ||
                        EzBookkeepingBillLinkStore.get(config, id) != expectedLink)) {
                    throw EzBookkeepingException.Conflict()
                }
                val bill = BillTool.prepareBillForSync(current, preserveAccounts = true)
                val response = uploadSavedBill(config, bill, record, review)
                source?.state = BillState.Synced
                response
            }
            val item = ticket ?: return@withLock result
            result.exceptionOrNull()?.let { error ->
                val record = EzUploadJournal.get(item.id)
                if (record?.attempt == null && (record?.link == null || record.ticket == item)) {
                    val problem = when (error) {
                        is EzBookkeepingException.Conflict -> "conflict"
                        is EzBookkeepingException.AuthError, is EzBookkeepingException.ConfigError -> "config"
                        is EzBookkeepingException.MappingError -> "mapping"
                        else -> if (error.isTemporaryUploadFailure()) "temporary" else "failed"
                    }
                    EzUploadJournal.put((record?.takeIf { it.ticket == item } ?: UploadRecord(item)).copy(problem = problem))
                }
            }
            if (result.exceptionOrNull()?.isTemporaryUploadFailure() == true) {
                if (pending == null && expectedLink == null && !PrefManager.manualSync) {
                    EzRetryQueue.add(item)
                    return@withLock Result.failure(EzBookkeepingException.Queued())
                }
            } else {
                EzRetryQueue.finish(item, pending == null && expectedLink == null && result.getOrNull()?.id != null)
            }
            result
        }
    }

    private suspend fun readLocalBill(id: Long): BillInfoModel? = runCatchingExceptCancel {
        if (WorkMode.isOcrOrLSPatch()) {
            Db.withLocalBills(autoApp) { it.queryId(id) }
        } else {
            val response = LocalNetwork.get<BillInfoModel>("bill/get?id=$id").getOrThrow()
            if (response.code != 200) throw localFailure()
            response.data
        }
    }.getOrElse { throw EzBookkeepingException.LocalUnavailable() }

    private suspend fun markUploaded(bill: BillInfoModel) {
        runCatchingExceptCancel {
            if (WorkMode.isOcrOrLSPatch()) {
                Db.withLocalBills(autoApp) { dao ->
                    if (dao.markUploaded(bill.id, bill.time) != 1) throw localFailure()
                }
                BillExportSignal.notifyCommitted()
            } else {
                BillAPI.status(bill.id, true)
                if (BillAPI.get(bill.id)?.state != BillState.Synced) throw localFailure()
            }
        }.getOrElse { throw EzBookkeepingException.LocalUnavailable() }
    }

    private suspend fun uploadSavedBill(
        config: EzBookkeepingConfig, bill: BillInfoModel, record: UploadRecord?, review: UploadReview?,
    ): EzTransactionResponse {
        var snapshot = EzBookkeepingMetadataStore.load(config)
        if (snapshot == null || snapshot.accounts.isEmpty() || snapshot.categories.isEmpty()) {
            syncMutex.withLock {
                val current = EzBookkeepingMetadataStore.load(config)
                if (current == null || current.accounts.isEmpty() || current.categories.isEmpty()) syncMetadata(config)
                snapshot = EzBookkeepingMetadataStore.load(config)
            }
        }
        val refId = if (bill.type == BillType.IncomeRefund) firstSelectedBillId(bill.extendData) else null
        val refundOriginal = refId?.let { id ->
            recentExpenses?.takeIf { it.scope == EzBookkeepingMetadataStore.identity(config) }?.items?.get(id)
                ?: runCatchingExceptCancel { client.getTransaction(config, id) }.getOrNull()?.takeIf {
                    it.id == id && it.type == TX_TYPE_EXPENSE && it.sourceAmount > 0
                }
        }
        val metadata = snapshot ?: throw localFailure()
        val request = EzBookkeepingMapper.buildTransactionRequest(bill, metadata, config, refundOriginal = refundOriginal)
        val fee = EzBookkeepingMapper.buildTransferExtra(bill, request, metadata)
        ensureActiveConfig(config)
        val link = guardedUpload(
            PendingUpload(bill.id, bill.time, EzBookkeepingMetadataStore.identity(config)),
            request, fee, record, EzBookkeepingBillLinkStore.get(config, bill.id), review,
            EzUploadJournal::put, EzBookkeepingBillLinkStore::put,
            verify = { id, part ->
                ensureActiveConfig(config)
                client.getTransaction(config, id).verifyRemote(id, part)
            },
        ) { part ->
            ensureActiveConfig(config)
            val data = if (part.type == TX_TYPE_ADJUSTMENT) {
                // Read after the principal was confirmed. A balance change during the POST returns 409.
                val target = EzBalance.from(client.listAccounts(config)).singleOrNull {
                    it.account.id == part.sourceAccountId
                } ?: throw EzBookkeepingException.Conflict()
                part.copy(expectedBalance = target.raw.toString())
            } else part
            ensureActiveConfig(config)
            client.addTransaction(config, data).id ?: throw localFailure()
        }
        ensureActiveConfig(config)
        markUploaded(bill)
        EzUploadJournal.remove(bill.id)
        return EzTransactionResponse(link.remoteId)
    }
}
