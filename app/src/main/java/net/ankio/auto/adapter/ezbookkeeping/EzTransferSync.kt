package net.ankio.auto.adapter.ezbookkeeping

// Persist each confirmed ID before sending another request, including on retries after restart.
internal fun uploadLinkedBill(
    scope: String, billId: Long, main: EzTransactionCreateRequest, fee: EzTransactionCreateRequest?,
    previous: RemoteLink?, save: (RemoteLink) -> Unit, add: (EzTransactionCreateRequest) -> String,
): RemoteLink {
    val key = fee?.let {
        listOf(main.sourceAccountId, main.destinationAccountId, main.sourceAmount,
            main.destinationAmount, main.categoryId, it.sourceAmount, it.categoryId).joinToString(":")
    }
    if (previous != null && previous.planKey != key) {
        throw EzBookkeepingException.MappingError("已关联的远端账单与本次金额或分类不符，请先核对远端记录。")
    }
    // Only resume split transfers. Keep the existing explicit re-sync behavior for ordinary bills.
    val link = previous?.takeIf { fee != null } ?: RemoteLink(scope, billId, add(main), planKey = key).also(save)
    if (fee == null || link.feeId != null) return link
    return link.copy(feeId = add(fee)).also(save)
}

internal fun deleteLinkedBill(link: RemoteLink, save: (RemoteLink) -> Unit, delete: (String) -> Boolean) {
    fun deleteConfirmed(id: String) {
        if (!delete(id)) throw EzBookkeepingException.ApiError(200, null, "Deletion was not confirmed.")
    }
    link.feeId?.let {
        deleteConfirmed(it)
        save(link.copy(feeId = null))
    }
    deleteConfirmed(link.remoteId)
}
