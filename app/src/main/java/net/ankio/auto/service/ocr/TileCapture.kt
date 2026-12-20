package net.ankio.auto.service.ocr

import kotlinx.coroutines.delay

private const val SHADE_MS = 500L
private const val STABLE_MS = 80L

// 调用前已确认应用窗口处于活动、聚焦且无遮挡状态。部分 WebView 会把根节点
// 标为不可见，即使窗口铺满整个内容区。带边距的窗口仍需根节点可见。
internal fun tileRootMatches(
    windowId: Int,
    rootWindowId: Int,
    rootVisible: Boolean,
    coversContent: Boolean,
): Boolean = windowId >= 0 && windowId == rootWindowId && (rootVisible || coversContent)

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
