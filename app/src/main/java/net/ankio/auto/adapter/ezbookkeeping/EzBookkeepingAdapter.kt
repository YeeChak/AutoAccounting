package net.ankio.auto.adapter.ezbookkeeping

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ankio.auto.App
import net.ankio.auto.R
import net.ankio.auto.adapter.IAppAdapter
import net.ankio.auto.autoApp
import net.ankio.auto.constant.BookFeatures
import net.ankio.auto.storage.Logger
import net.ankio.auto.ui.utils.ToastUtils
import org.ezbook.server.constant.BillAction
import org.ezbook.server.db.model.BillInfoModel

class EzBookkeepingAdapter : IAppAdapter {
    override val pkg = PKG
    override val link = "https://ezbookkeeping.mayswind.net/"
    override val icon = ""
    override val desc: String get() = autoApp.getString(R.string.ezb_adapter_desc)
    override val name = BOOK_NAME

    override fun isLocalApp() = false
    override fun iconRes() = R.drawable.ic_ezbookkeeping
    override fun supportSyncAssets() = true
    override fun sleep() = 0L

    override fun features() = listOf(BookFeatures.ASSET_MANAGE, BookFeatures.TAG, BookFeatures.MULTI_CURRENCY, BookFeatures.FEE)
    override fun canDeleteRemoteBill(billId: Long) = EzBookkeepingSyncManager.hasRemoteBillLink(billId)

    override suspend fun deleteRemoteBillSuspend(billId: Long): Boolean =
        EzBookkeepingSyncManager.deleteRemoteBill(billId).getOrElse {
            Logger.e("ezBookkeeping delete failed: ${it.javaClass.simpleName}")
            ToastUtils.error(it.ezUserMessage())
            false
        }

    override fun onLocalBillRemoved(billId: Long) = EzBookkeepingSyncManager.unlinkBill(billId)

    override fun onLocalBillsCleared() = EzBookkeepingSyncManager.clearBillLinks()

    override suspend fun syncWaitBillsSuspend(billAction: BillAction, bookName: String): Boolean =
        EzBookkeepingSyncManager.syncWaitBills(billAction)

    override fun syncWaitBills(billAction: BillAction, bookName: String) {
        App.launchIO { syncWaitBillsSuspend(billAction, bookName) }
    }

    override fun syncAssets() {
        App.launchIO {
            try {
                ToastUtils.info(EzBookkeepingSyncManager.syncMetadata().message())
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                ToastUtils.error(error.ezUserMessage())
            }
        }
    }

    override suspend fun syncBillSuspend(billInfoModel: BillInfoModel): Boolean = withContext(Dispatchers.IO) {
        EzBookkeepingSyncManager.uploadBill(billInfoModel).fold(
            onSuccess = { true },
            onFailure = {
                if (it is EzBookkeepingException.Queued) {
                    ToastUtils.info(R.string.ezb_upload_queued)
                    return@fold false
                }
                val detail = when (it) {
                    is EzBookkeepingException.ApiError ->
                        "HTTP ${it.httpCode}, API ${it.errorCode ?: "—"}"
                    else -> it.javaClass.simpleName
                }
                Logger.e("ezBookkeeping sync failed: $detail")
                ToastUtils.error(it.ezUserMessage())
                false
            },
        )
    }

    override fun syncBill(billInfoModel: BillInfoModel) {
        App.launchIO { syncBillSuspend(billInfoModel) }
    }

    companion object {
        const val PKG = "net.mayswind.ezbookkeeping"
        const val BOOK_REMOTE_ID = "ezbookkeeping"
        const val BOOK_NAME = "ezBookkeeping"
    }
}

internal val EzAccountIssue.messageRes: Int
    get() = when (this) {
        EzAccountIssue.PAYMENT -> R.string.ezb_choose_payment
        EzAccountIssue.RECEIPT -> R.string.ezb_choose_receipt
        EzAccountIssue.TRANSFER_FROM -> R.string.ezb_choose_transfer_from
        EzAccountIssue.TRANSFER_TO -> R.string.ezb_choose_transfer_to
        EzAccountIssue.SAME_ACCOUNT -> R.string.ezb_transfer_same_account
    }

internal fun Throwable.ezUserMessage(): String = when (this) {
    is EzBookkeepingException.Unconfirmed -> autoApp.getString(R.string.ezb_status_review)
    is EzBookkeepingException.Conflict -> autoApp.getString(R.string.ezb_status_conflict)
    is EzBookkeepingException.ConfigError -> autoApp.getString(R.string.ezb_config_error)
    is EzBookkeepingException.AuthError -> autoApp.getString(R.string.ezb_auth_error)
    is EzBookkeepingException.NetworkError -> autoApp.getString(R.string.ezb_network_error)
    is EzBookkeepingException.ApiError -> autoApp.getString(R.string.ezb_api_error, httpCode, errorCode?.toString() ?: "—")
    is EzBookkeepingException.MappingError -> accountIssue?.let { autoApp.getString(it.messageRes) } ?: userMessage
    else -> autoApp.getString(R.string.ezb_sync_error)
}

internal fun EzSyncSummary.message(): String =
    autoApp.getString(R.string.ezb_sync_summary, accountsCount, categoriesCount, tagsCount, defaultCurrency)
