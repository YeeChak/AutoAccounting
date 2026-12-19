package net.ankio.auto.adapter.ezbookkeeping

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.ankio.auto.autoApp
import net.ankio.auto.storage.Logger
import org.ezbook.server.constant.BillState
import org.ezbook.server.db.model.BillInfoModel
import java.util.concurrent.TimeUnit

internal data class PendingUpload(val id: Long, val time: Long, val scope: String) {
    fun matches(bill: BillInfoModel?, activeScope: String): Boolean =
        scope == activeScope && id > 0 && bill?.id == id && bill.time == time &&
            bill.state == BillState.Edited && bill.groupId == -1L
}

internal fun Throwable.isTemporaryUploadFailure(): Boolean = when (this) {
    is EzBookkeepingException.NetworkError, is EzBookkeepingException.LocalUnavailable -> true
    is EzBookkeepingException.ApiError -> httpCode == 408 || httpCode == 429 || httpCode in 500..599
    else -> false
}

// Keep only scoped references, never the token or a second copy of the bill.
internal object EzRetryQueue {
    private val signals = RetrySignals()
    private const val NAME = "ezbookkeeping-pending"
    private val store by lazy {
        MMKV.mmkvWithID(NAME, MMKV.SINGLE_PROCESS_MODE, autoApp.noBackupFilesDir.absolutePath)
    }
    private val gson = Gson()

    @Synchronized fun resume() {
        if (store.count() > 0) schedule(ExistingWorkPolicy.KEEP)
    }

    @Synchronized fun add(item: PendingUpload) {
        val first = store.count() == 0L
        check(store.encode(item.id.toString(), gson.toJson(item)))
        // Replace a finishing worker only on the empty -> nonempty transition.
        if (first) schedule(ExistingWorkPolicy.REPLACE)
    }

    @Synchronized fun pending(): List<PendingUpload> = store.allKeys().orEmpty().mapNotNull { key ->
        gson.fromJson(store.decodeString(key), PendingUpload::class.java)
    }.sortedBy { it.id }

    @Synchronized fun contains(item: PendingUpload): Boolean =
        store.decodeString(item.id.toString()) == gson.toJson(item)

    @Synchronized fun finish(item: PendingUpload, foregroundSuccess: Boolean) {
        if (contains(item)) remove(item.id)
        if (foregroundSuccess) serverReached()
    }

    @Synchronized fun serverReached() {
        if (store.count() > 0 && signals.shouldExpedite(android.os.SystemClock.elapsedRealtime())) {
            schedule(ExistingWorkPolicy.REPLACE, delayMinutes = 0)
        }
    }

    @Synchronized fun workerStarted() = signals.started()
    @Synchronized fun workerFinished() = signals.finished()

    @Synchronized fun remove(id: Long) = store.removeValueForKey(id.toString())
    @Synchronized fun clear() = store.clearAll()

    private fun schedule(policy: ExistingWorkPolicy, delayMinutes: Long = 1) {
        val work = OneTimeWorkRequestBuilder<EzRetryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(autoApp).enqueueUniqueWork(NAME, policy, work)
    }
}

// The first pending POST is the connectivity check. Stop the batch on the first outage.
internal suspend fun drainUploads(
    items: List<PendingUpload>, upload: suspend (PendingUpload) -> Throwable?,
): Boolean {
    for (item in items) {
        currentCoroutineContext().ensureActive()
        if (upload(item)?.isTemporaryUploadFailure() == true) return false
    }
    return true
}

/** A foreground success must never cancel an active upload to start another worker. */
internal class RetrySignals {
    private var active = 0
    private var lastRequest: Long? = null
    fun started() { active++ }
    fun finished() {
        active--
        if (active == 0) lastRequest = null
    }
    fun shouldExpedite(now: Long): Boolean {
        if (active > 0 || lastRequest?.let { now - it in 0L until 5_000L } == true) return false
        lastRequest = now
        return true
    }
}

class EzRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        EzRetryQueue.workerStarted()
        try {
            val completed = drainUploads(EzRetryQueue.pending()) { item ->
                EzBookkeepingSyncManager.retry(item).exceptionOrNull()?.also {
                    Logger.d("ezBookkeeping retry: ${it.javaClass.simpleName}")
                }
            }
            if (completed && EzRetryQueue.pending().isEmpty()) Result.success() else Result.retry()
        } finally {
            EzRetryQueue.workerFinished()
        }
    }
}
