package net.ankio.auto.adapter.ezbookkeeping

import net.ankio.auto.R
import org.ezbook.server.constant.BillState
import org.junit.Assert.*
import org.junit.Test

class EzUploadStatusTest {
    private val ticket = PendingUpload(1, 2000, "a")
    private val partial = RemoteLink("a", 1, "100", planKey = "1:2:3:4:5:6:7")
    private fun status(record: UploadRecord? = null, manual: Boolean = false, queued: Boolean = false,
                       below: Boolean = false, synced: Boolean = false, history: RemoteLink? = null) =
        uploadStatus(if (synced) BillState.Synced else BillState.Edited, ticket, record,
            history, queued, manual, below)

    @Test fun onlyShowsThresholdOrQueueWhenKnown() {
        assertEquals(R.string.ezb_status_unknown, status().messages.single())
        assertEquals(R.string.ezb_status_threshold, status(below = true).messages.single())
        assertEquals(R.string.ezb_status_queued, status(queued = true, below = true).messages.single())
        assertEquals(R.string.ezb_status_manual, status(manual = true, queued = true).messages.single())
    }

    @Test fun showsBothPartialConfirmationAndReason() {
        assertEquals(listOf(R.string.ezb_status_partial, R.string.ezb_config_error),
            status(UploadRecord(ticket, partial, problem = "config")).messages)
        assertEquals(listOf(R.string.ezb_status_partial, R.string.ezb_status_queued),
            status(UploadRecord(ticket, partial, problem = "temporary"), queued = true).messages)
    }

    @Test fun reviewTakesPriorityAndIsBoundToSavedIdentity() {
        val record = UploadRecord(ticket, partial, "nonce")
        val pending = status(record, manual = true, queued = true)
        assertEquals(record, pending.review)
        assertEquals(R.string.ezb_status_review_fee, pending.messages.single())
        assertEquals(R.string.ezb_status_review_main, status(record.copy(link = null)).messages.single())
        val stale = status(record.copy(ticket = ticket.copy(scope = "b")))
        assertNull(stale.review)
        assertEquals(R.string.ezb_status_conflict, stale.messages.single())
    }

    @Test fun syncedFlagAloneDoesNotImplyRemoteLink() {
        assertEquals(R.string.ezb_status_unlinked, status(synced = true).messages.single())
        assertEquals(R.string.ezb_status_linked, status(synced = true, history = partial.copy(feeId = "2")).messages.single())
    }
}
