package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import com.tencent.mmkv.MMKV
import net.ankio.auto.autoApp
import java.util.UUID

// Unfinished writes must survive eviction from the bounded history of completed bills.
internal data class UploadRecord(
    val ticket: PendingUpload,
    val link: RemoteLink? = null,
    val attempt: String? = null,
    val plan: String? = null,
    val problem: String? = null,
)

internal object EzUploadJournal {
    private val gson = Gson()
    private val store by lazy {
        MMKV.mmkvWithID("ezbookkeeping-progress", MMKV.SINGLE_PROCESS_MODE, autoApp.noBackupFilesDir.absolutePath)
    }

    fun get(id: Long): UploadRecord? = store.decodeString(id.toString())?.let {
        checkNotNull(gson.fromJson(it, UploadRecord::class.java))
    }

    fun put(record: UploadRecord) {
        check(store.encode(record.ticket.id.toString(), gson.toJson(record)))
        store.sync()
    }

    fun remove(id: Long) = store.removeValueForKey(id.toString())
    fun clear() = store.clearAll()
}

internal data class UploadReview(val record: UploadRecord, val existingId: String?)

internal fun EzTransactionItem.verifyRemote(expectedId: String, part: EzTransactionCreateRequest) {
    if ((part.type == TX_TYPE_ADJUSTMENT && comment != part.comment) ||
        id != expectedId || type != part.type || time != part.time || sourceAccountId != part.sourceAccountId ||
        sourceAmount != part.sourceAmount || (categoryId ?: category?.id) != part.categoryId ||
        (type == TX_TYPE_TRANSFER && (destinationAccountId != part.destinationAccountId ||
            destinationAmount != part.destinationAmount))
    ) throw EzBookkeepingException.Conflict()
}

internal fun guardedUpload(
    ticket: PendingUpload, main: EzTransactionCreateRequest, fee: EzTransactionCreateRequest?,
    record: UploadRecord?, history: RemoteLink?, review: UploadReview?,
    persist: (UploadRecord) -> Unit, save: (RemoteLink) -> Unit,
    verify: (String, EzTransactionCreateRequest) -> Unit,
    add: (EzTransactionCreateRequest) -> String,
): RemoteLink {
    var prior = record?.link ?: history
    val plan = uploadPlan(main, fee)
    if (record != null && (record.link != null || record.attempt != null) &&
        (record.ticket != ticket || record.plan != plan || (history != null && history != record.link))
    ) throw EzBookkeepingException.Conflict()
    if (review != null && (record?.attempt == null || record != review.record)) throw EzBookkeepingException.Conflict()
    if (record?.attempt != null && review == null) throw EzBookkeepingException.Unconfirmed()
    // A saved single transfer may acquire a discount later. Never replace or resend its principal.
    if (fee?.type == TX_TYPE_ADJUSTMENT && prior != null && prior.feeId == null &&
        prior.planKey == uploadPlan(main, null) && main.type == TX_TYPE_TRANSFER &&
        fee.sourceAccountId == main.destinationAccountId && record?.attempt == null && record?.link == null
    ) {
        prior = prior.copy(planKey = plan)
    }
    if (prior != null) {
        if (prior.planKey != plan || prior.scope != ticket.scope || prior.billId != ticket.id)
            throw EzBookkeepingException.Conflict()
        verify(prior.remoteId, main)
        prior.feeId?.let { verify(it, fee ?: throw EzBookkeepingException.Conflict()) }
        if (history != prior) save(prior)
    }
    var current = UploadRecord(ticket, prior, plan = plan)
    var resolution = review
    return uploadLinkedBill(ticket.scope, ticket.id, main, fee, prior, { confirmed ->
        current = current.copy(link = confirmed)
        persist(current)
        save(confirmed)
    }) { part ->
        // A review authorizes only the outstanding leg, never both.
        val existing = resolution?.existingId
        resolution = null
        if (existing != null) {
            verify(existing, part)
            existing
        } else {
            persist(current.copy(attempt = UUID.randomUUID().toString()))
            try {
                add(part).takeIf { it.isNotBlank() } ?: throw EzBookkeepingException.Unconfirmed()
            } catch (error: EzBookkeepingException) {
                if (error !is EzBookkeepingException.Unconfirmed) persist(current)
                throw error
            }
        }
    }
}
