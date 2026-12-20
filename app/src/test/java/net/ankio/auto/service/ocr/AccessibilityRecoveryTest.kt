package net.ankio.auto.service.ocr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityRecoveryTest {
    private val service = "our.app/.Ocr"
    private val others = "one/.Alpha:two/.Beta"
    private val original = "one/.Alpha:$service:two/.Beta"
    private val recovery = AccessibilityRecovery(service)

    @Test
    fun onlyAFreshClickWorksOnce() {
        val pending = TileRecoveryTicket()
        assertFalse(pending.consume(null, 1))
        assertFalse(pending.consume("forged", 1))
        val old = pending.issue(10)
        val current = pending.issue(20)
        assertFalse(pending.consume(old, 25))
        assertTrue(pending.consume(current, 35))
        assertFalse(pending.consume(current, 40))
        assertFalse(pending.consume(pending.issue(100), 10_101))
        assertFalse(pending.consume(pending.issue(200), 100))
    }

    @Test
    fun disabledMissingAndSimilarServicesAreNeverEnabled() = runBlocking {
        for (setting in listOf(null, "", "null", others, "$service.More:$others")) {
            assertFalse(recovery.reconnect({ true }, { setting }, { error("unexpected write") }) {})
        }
        assertFalse(recovery.reconnect({ false }, { original }, { error("unauthorized") }) {})
    }

    @Test
    fun abortsIfTheServiceBindsOrTheUserDisablesItWhileChecking() = runBlocking {
        var reads = 0
        assertFalse(recovery.reconnect({ true }, { if (++reads == 1) original else others }, { error("write") }) {})
        var checks = 0
        assertFalse(recovery.reconnect({ ++checks == 1 }, { original }, { error("write") }) {})
    }

    @Test
    fun restoresOnlyOurEntryAndPreservesTheOriginalOrder() = runBlocking {
        for (start in listOf(original, service)) {
            var current = start
            val writes = mutableListOf<String>()
            assertTrue(recovery.reconnect({ true }, { current }, { current = it; writes.add(it) }) {
                assertEquals(if (start == service) "" else others, current)
            })
            assertEquals(2, writes.size)
            assertEquals(start, current)
        }
    }

    @Test
    fun preservesOtherServiceChangesDuringRecovery() = runBlocking {
        var current = original
        assertTrue(recovery.reconnect({ true }, { current }, { current = it; true }) {
            current = "two/.Beta:three/.Gamma"
        })
        assertEquals("two/.Beta:three/.Gamma:$service", current)
    }

    @Test
    fun failedFirstWriteDoesNotProceedAndRestoreCanRetryOnce() = runBlocking {
        var attempts = 0
        assertFalse(recovery.reconnect({ true }, { original }, { attempts++; false }) { error("settle") })
        assertEquals(1, attempts)
        var current = original
        attempts = 0
        assertTrue(recovery.reconnect({ true }, { current }, {
            if (++attempts == 2) false else { current = it; true }
        }) {})
        assertEquals(3, attempts)
        assertEquals(original, current)
    }

    @Test
    fun cancellationCannotStrandTheDisabledComponent() = runBlocking {
        var current = original
        val removed = CompletableDeferred<Unit>()
        val restore = CompletableDeferred<Unit>()
        val job = launch {
            recovery.reconnect({ true }, { current }, { current = it; true }) {
                removed.complete(Unit)
                restore.await()
            }
        }
        removed.await()
        assertEquals(others, current)
        job.cancel()
        restore.complete(Unit)
        job.join()
        assertEquals(original, current)
    }

    @Test
    fun interruptedSettleStillRestoresTheService() = runBlocking {
        var current = original
        val cancelled = runCatching {
            recovery.reconnect({ true }, { current }, { current = it; true }) { throw CancellationException() }
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(original, current)
    }
}
