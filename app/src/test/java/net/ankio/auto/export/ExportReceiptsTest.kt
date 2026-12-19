package net.ankio.auto.export

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ExportReceiptsTest {
    private val receipts = ExportReceipts()
    private val day = LocalDate.of(2026, 1, 2)
    private var sent = 0

    @Test fun incrementalSendsChangesAndScheduledExportStillSendsAll() {
        receipts.select(day, "one", "a")
        for (end in 1L..100L) {
            for (id in 1L..end) receipts.send(id, "same", true) { sent++ }
        }
        assertEquals(100, sent)
        receipts.send(1, "edited", true) { sent++ }
        receipts.send(1, "same", true) { sent++ }
        receipts.send(1, "same", false) { sent++ }
        assertEquals(103, sent)
    }

    @Test fun incompletePostCannotSuppressRetryOrRevert() {
        receipts.send(1, "a", true) { sent++ }
        assertThrows(IllegalStateException::class.java) {
            receipts.send(1, "b", true) { error("timeout") }
        }
        receipts.send(1, "a", true) { sent++ }
        receipts.send(1, "b", true) { sent++ }
        assertEquals(3, sent)
    }

    @Test fun changedIdentityDateAndEvictionSendAgain() {
        val limited = ExportReceipts(1)
        fun send(id: Long = 1) = limited.send(id, "payload", true) { sent++ }
        limited.select(day, "one", "a")
        send()
        limited.select(day, "one", "a")
        send()
        limited.select(day, "two", "a")
        send()
        limited.select(day, "two", "b")
        send()
        limited.select(day.plusDays(1), "two", "b")
        send()
        send(2)
        send()
        send(0)
        send(0)
        assertEquals(8, sent)
    }
}
