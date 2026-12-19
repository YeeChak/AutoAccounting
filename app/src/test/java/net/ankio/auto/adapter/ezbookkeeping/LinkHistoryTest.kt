package net.ankio.auto.adapter.ezbookkeeping

import org.junit.Assert.*
import org.junit.Test

class LinkHistoryTest {
    private var base = ""
    private var tail = ""
    private var checkpoints = 0
    private fun open() = LinkHistory(base, tail, { base = it; checkpoints++ }, { tail = it })

    @Test fun legacyHistoryRestoresPendingFeeAndOnlyCheckpointsAtLimit() {
        base = BillLinks().apply { put("a", 1, "old") }.toJson()
        val store = open()
        for (id in 2L..32L) store.put(RemoteLink("a", id, "r$id"))
        store.put(RemoteLink("a", 2, "r2", "fee"))
        assertEquals(0, checkpoints)
        assertEquals("fee", open().find("a", 2)?.feeId)
        store.put(RemoteLink("a", 33, "r33"))
        assertEquals(1, checkpoints)
        assertEquals("old", open().find("a", 1)?.remoteId)
        assertNull(open().find("b", 2))
        open().remove("a", 2)
        assertNull(open().find("a", 2))
        assertEquals("r33", open().find("a", 33)?.remoteId)
        assertTrue(tail.isEmpty())
    }

    @Test fun interruptedCheckpointCanReplayTailWithoutDoubleEviction() {
        base = BillLinks().apply { for (id in 1L..2000L) put("a", id, "r$id") }.toJson()
        val interrupted = LinkHistory(base, "", { base = it }, {
            if (it.isEmpty()) error("interrupted")
            tail = it
        })
        interrupted.put(RemoteLink("a", 2001, "new"))
        interrupted.put(RemoteLink("a", 2001, "new", "fee"))
        assertThrows(IllegalStateException::class.java) { interrupted.flush() }
        val restored = open()
        assertNull(restored.find("a", 1))
        assertNotNull(restored.find("a", 2))
        assertEquals("fee", restored.find("a", 2001)?.feeId)
        restored.flush()
        assertEquals("fee", BillLinks(base).find("a", 2001)?.feeId)
    }

    @Test fun failedTailWriteNeverPublishesTheLink() {
        val store = LinkHistory("", "", {}, { error("write") })
        assertThrows(IllegalStateException::class.java) { store.put(RemoteLink("a", 1, "r")) }
        assertNull(store.find("a", 1))
    }

    @Test fun boundedWritesAtCapacity() {
        val legacy = BillLinks().apply { for (id in 1L..2000L) put("a", id, "r$id") }
        var full = 0L
        var incremental = 0L
        val store = LinkHistory(legacy.toJson(), "", { incremental += it.toByteArray().size },
            { incremental += it.toByteArray().size })
        for (id in 2001L..2064L) {
            legacy.put("a", id, "r$id")
            full += legacy.toJson().toByteArray().size
            store.put(RemoteLink("a", id, "r$id"))
        }
        store.flush()
        println("serialized bytes: full=$full incremental=$incremental")
        assertTrue(incremental * 10 < full)
    }
}
