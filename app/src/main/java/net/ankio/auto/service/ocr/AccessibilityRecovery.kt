package net.ankio.auto.service.ocr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * The legacy shortcut activity is exported. Its Intent extras alone must never authorize a
 * settings write. Only a fresh click delivered to our system-bound TileService issues a ticket.
 */
internal class TileRecoveryTicket {
    private var pending: String? = null
    private var issuedAt = 0L

    @Synchronized
    fun issue(now: Long): String {
        issuedAt = now
        return UUID.randomUUID().toString().also { pending = it }
    }

    @Synchronized
    fun consume(ticket: String?, now: Long): Boolean {
        if (ticket == null || ticket != pending) return false
        pending = null
        return now - issuedAt in 0L..10_000L
    }
}

/**
 * Re-register only our already-enabled component. The system may have marked it as crashed
 * after the user stopped the process. Preserve the order and concurrent edits of other services.
 */
internal class AccessibilityRecovery(private val component: String) {
    private val lock = Mutex()

    suspend fun reconnect(
        allowed: () -> Boolean,
        read: () -> String?,
        write: (String) -> Boolean,
        settle: suspend () -> Unit = { delay(180L) },
    ): Boolean = lock.withLock {
        val before = read() ?: return@withLock false
        if (component !in before.split(':') || !allowed()) return@withLock false
        val others = removeAccessibilityComponent(before, component)
        withContext(NonCancellable) {
            if (read() != before || !allowed() || !write(others)) return@withContext false
            try {
                settle()
            } finally {
                // Even if the caller is cancelled, finish the pair. Re-read on a transient
                // write failure rather than restoring an outdated list of other services.
                if (!restore(before, others, read, write)) {
                    delay(80L)
                    check(restore(before, others, read, write)) { "OCR accessibility rebind did not complete" }
                }
            }
            true
        }
    }

    private fun restore(
        before: String,
        others: String,
        read: () -> String?,
        write: (String) -> Boolean,
    ): Boolean = try {
        val latest = read()
        when {
            latest == null -> others.isEmpty() && write(before)
            component in latest.split(':') -> true
            latest == others -> write(before)
            else -> write(appendAccessibilityComponent(latest, component))
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }
}
