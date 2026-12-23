package net.ankio.auto.adapter.ezbookkeeping

import net.ankio.auto.R
import org.ezbook.server.constant.BillState

internal data class UploadStatus(val messages: List<Int>, val review: UploadRecord? = null, val discountLink: RemoteLink? = null)

internal fun uploadStatus(
    state: BillState, ticket: PendingUpload, record: UploadRecord?, history: RemoteLink?,
    queued: Boolean, manual: Boolean, belowThreshold: Boolean,
): UploadStatus {
    fun single(message: Int) = UploadStatus(listOf(message))
    if (state == BillState.Synced) {
        return single(if (history == null) R.string.ezb_status_unlinked else R.string.ezb_status_linked)
    }
    if (record != null && record.ticket != ticket && (record.attempt != null || record.link != null)) {
        return single(R.string.ezb_status_conflict)
    }
    val active = record?.takeIf { it.ticket == ticket }
    if (active?.attempt != null) {
        val message = when {
            active.link == null -> R.string.ezb_status_review_main
            active.plan?.startsWith("discount:") == true -> R.string.ezb_discount_review
            else -> R.string.ezb_status_review_fee
        }
        return UploadStatus(listOf(message), active)
    }
    val link = active?.link ?: history
    val messages = mutableListOf<Int>()
    if (link != null) {
        messages += when {
            link.planKey == null -> R.string.ezb_status_conflict
            link.feeId == null && link.planKey.startsWith("discount:") -> R.string.ezb_discount_pending
            link.feeId == null && !link.planKey.startsWith("single:") -> R.string.ezb_status_partial
            else -> R.string.ezb_status_confirmed
        }
    }
    when (active?.problem) {
        "conflict" -> return single(R.string.ezb_status_conflict)
        "config" -> messages += R.string.ezb_config_error
        "mapping" -> messages += R.string.ezb_status_mapping
        "failed" -> messages += R.string.ezb_status_failed
        "temporary" -> if (manual || !queued) messages += R.string.ezb_status_temporary
    }
    when {
        manual -> messages += R.string.ezb_status_manual
        queued -> messages += R.string.ezb_status_queued
        messages.isEmpty() && belowThreshold -> messages += R.string.ezb_status_threshold
        messages.isEmpty() -> messages += R.string.ezb_status_unknown
    }
    return UploadStatus(messages)
}
