package net.ankio.auto.service.ocr

import kotlinx.coroutines.delay

private const val SHADE_MS = 500L
private const val STABLE_MS = 80L

internal inline fun <T : Any> frameStillValid(locked: Boolean, expected: T?, current: () -> T?) =
    !locked && (expected == null || expected == current())

// Only a recent startActivityAndCollapse may overlap the second dismissal.
// Null means the caller must use the normal foreground discovery path.
internal suspend fun <T : Any> awaitTileTarget(
    clickedAt: Long,
    now: () -> Long,
    sleep: suspend (Long) -> Unit = { delay(it) },
    probe: () -> T?,
): T? {
    val start = now()
    val elapsed = start - clickedAt
    val deadline = start + SHADE_MS
    suspend fun waitUntil(time: Long) {
        val remaining = time - now()
        if (remaining > 0) sleep(remaining)
    }
    // Avoid window IPC when it would save less than one stability interval.
    if (clickedAt > 0 && elapsed in STABLE_MS..5_000L) {
        waitUntil(clickedAt + SHADE_MS - STABLE_MS)
        val first = probe()
        if (first != null && now() + STABLE_MS < deadline) {
            sleep(STABLE_MS)
            if (first == probe()) return first
        }
    }
    waitUntil(deadline)
    return null
}
