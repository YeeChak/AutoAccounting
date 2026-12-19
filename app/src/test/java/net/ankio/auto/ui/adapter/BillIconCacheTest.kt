package net.ankio.auto.ui.adapter

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BillIconCacheTest {
    @Test fun coalescesRequestsAndEvictsLeastRecentlyUsed() = runBlocking {
        val cache = BillIconCache(2)
        val gate = CompletableDeferred<String>()
        val a = async(start = CoroutineStart.UNDISPATCHED) { cache.get("a") { gate.await() } }
        val b = async(start = CoroutineStart.UNDISPATCHED) { cache.get("a") { error("duplicate") } }
        gate.complete("icon")
        assertEquals("icon", a.await())
        assertEquals("icon", b.await())
        cache.get("b") { "b" }
        cache.get("a") { error("miss") }
        cache.get("c") { "c" }
        assertEquals("new", cache.get("b") { "new" })
    }

    @Test fun retriesAfterFailureAndDiscardsOldResponses() = runBlocking {
        val cache = BillIconCache()
        assertTrue(runCatching { cache.get("a") { error("offline") } }.isFailure)
        assertNull(cache.get("a") { null })
        val gate = CompletableDeferred<String>()
        val old = async(start = CoroutineStart.UNDISPATCHED) { cache.get("a") { gate.await() } }
        cache.clear()
        cache.get("a") { "new" }
        gate.complete("old")
        old.await()
        assertEquals("new", cache.get("a") { error("miss") })
    }
}
