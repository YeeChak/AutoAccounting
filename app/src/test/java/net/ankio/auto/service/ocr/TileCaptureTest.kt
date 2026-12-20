package net.ankio.auto.service.ocr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import net.ankio.auto.service.OcrTrigger
import org.junit.Assert.*
import org.junit.Test

class TileCaptureTest {
    private data class Window(val service: Int = 1, val id: Int = 7, val revision: Long = 1)
    private val app = Window()
    private val start = 10_000L

    @Test fun fullScreenWebViewMayReportAnInvisibleRoot() {
        assertTrue(tileRootMatches(7, 7, rootVisible = false, coversContent = true))
        assertTrue(tileRootMatches(7, 7, rootVisible = true, coversContent = true))
    }

    @Test fun partialWindowOrUnknownInsetsStillRequireVisibleRoot() {
        assertFalse(tileRootMatches(7, 7, rootVisible = false, coversContent = false))
        assertTrue(tileRootMatches(7, 7, rootVisible = true, coversContent = false))
    }

    @Test fun fullScreenCannotOverrideMissingOrStaleWindowIdentity() {
        for (visible in listOf(false, true)) {
            assertFalse(tileRootMatches(7, 8, visible, coversContent = true))
            assertFalse(tileRootMatches(-1, -1, visible, coversContent = true))
        }
    }

    @Test fun rejectLockRebindAndWindowChangeDuringCapture() {
        assertTrue(frameStillValid(false, app) { app.copy() })
        assertFalse(frameStillValid(true, app) { error("locked") })
        assertFalse(frameStillValid(false, app) { null })
        assertFalse(frameStillValid(false, app) { app.copy(service = 2) })
        assertFalse(frameStillValid(false, app) { app.copy(revision = 2) })
        assertTrue(frameStillValid<Window>(false, null) { error("not a tile") })
    }
    private var clock = start
    private var probes = 0

    private fun wait(elapsed: Long, first: Window?, second: Window?) = runBlocking {
        clock = start
        probes = 0
        awaitTileTarget(start - elapsed, { clock }, { clock += it }) {
            if (probes++ == 0) first else second
        }
    }

    @Test fun stableWindowsOverlapStartupWithoutShorteningTheInitialShadeInterval() {
        for (elapsed in listOf(80L, 150L, 350L, 500L, 2400L)) {
            assertEquals(app, wait(elapsed, app, app))
            assertEquals(maxOf(500L - elapsed, 80L), clock - start)
            assertEquals(2, probes)
        }
    }

    @Test fun animationOrUncertainWindowWaitsUntilOriginalDeadline() {
        assertNull(wait(300L, null, app))
        assertEquals(1, probes)
        assertEquals(500L, clock - start)
        for (changed in listOf(null, app.copy(service = 2), app.copy(id = 8), app.copy(revision = 2))) {
            assertNull(wait(350L, app, changed))
            assertEquals(2, probes)
            assertEquals(500L, clock - start)
        }
    }

    @Test fun invalidOrTooRecentTimestampHasNoExtraWindowWork() {
        for (elapsed in listOf(-1L, 0L, 79L, 5001L, start)) {
            assertNull(wait(elapsed, app, app))
            assertEquals(0, probes)
            assertEquals(500L, clock - start)
        }
        assertEquals(0L, OcrTrigger(null, true, false, start).tileTime)
        assertEquals(0L, OcrTrigger("app", true, true, start).tileTime)
        assertEquals(0L, OcrTrigger(null, false, true, start).tileTime)
        assertEquals(start, OcrTrigger(null, true, true, start).tileTime)
    }

    @Test fun slowProbeDoesNotAddAnotherFullDelay() = runBlocking {
        val result = awaitTileTarget(start - 150L, { clock }, { clock += it }) {
            clock += 165L
            app
        }
        assertNull(result)
        assertEquals(500L, clock - start)
    }

    @Test(expected = CancellationException::class)
    fun cancellationStopsBeforeReadingTheWindow() {
        runBlocking {
            awaitTileTarget(start - 150L, { clock }, { throw CancellationException() }) {
                error("unexpected probe")
            }
        }
    }
}
