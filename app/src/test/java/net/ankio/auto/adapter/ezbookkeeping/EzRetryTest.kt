package net.ankio.auto.adapter.ezbookkeeping

import org.ezbook.server.constant.BillState
import org.ezbook.server.db.model.BillInfoModel
import org.junit.Assert.*
import org.junit.Test

class EzRetryTest {
    @Test fun onlyCurrentSavedTopLevelBillsAreEligible() {
        val item = PendingUpload(8, 456, "server-a")
        val bill = BillInfoModel(id = 8, time = 456, state = BillState.Edited)
        assertTrue(item.matches(bill, "server-a"))
        assertFalse(item.matches(null, "server-a"))
        assertFalse(item.matches(bill, "server-b"))
        assertFalse(item.matches(bill.copy(time = 123), "server-a"))
        assertFalse(item.matches(bill.copy(id = 7), "server-a"))
        assertFalse(item.matches(bill.copy(groupId = 10), "server-a"))
        assertFalse(item.matches(bill.copy(state = BillState.Synced), "server-a"))
        assertFalse(item.matches(bill.copy(state = BillState.Wait2Edit), "server-a"))
    }

    @Test fun retryOnlyTransientFailures() {
        for (code in listOf(408, 429, 500, 502, 503, 504)) {
            assertTrue(EzBookkeepingException.ApiError(code, null, "").isTemporaryUploadFailure())
        }
        for (code in listOf(200, 400, 401, 403, 404, 422)) {
            assertFalse(EzBookkeepingException.ApiError(code, null, "").isTemporaryUploadFailure())
        }
        assertTrue(EzBookkeepingException.NetworkError().isTemporaryUploadFailure())
        assertTrue(EzBookkeepingException.LocalUnavailable().isTemporaryUploadFailure())
        assertFalse(EzBookkeepingException.AuthError().isTemporaryUploadFailure())
        assertFalse(EzBookkeepingException.MappingError("").isTemporaryUploadFailure())
    }

    @Test fun confirmedTransactionIsNotResentAfterLocalStatusWriteFailure() {
        val request = EzTransactionCreateRequest(TX_TYPE_EXPENSE, "4", 100, 480, "1", 500,
            comment = "", clientSessionId = "autoaccounting-bill-4")
        val links = BillLinks()
        uploadLinkedBill("a", 4, request, null, null, links::put) { "remote" }
        val saved = BillLinks(links.toJson()).find("a", 4)
        val resumed = uploadLinkedBill("a", 4, request, null, saved, links::put) { error("duplicate") }
        assertEquals("remote", resumed.remoteId)
    }
}
