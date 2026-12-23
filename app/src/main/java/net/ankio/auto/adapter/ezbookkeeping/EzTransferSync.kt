package net.ankio.auto.adapter.ezbookkeeping

internal fun uploadPlan(main: EzTransactionCreateRequest, fee: EzTransactionCreateRequest?) =
    if (fee?.type == TX_TYPE_ADJUSTMENT) {
        "discount:${uploadPlanSingle(main)}:${fee.sourceAccountId}:${fee.sourceAmount}"
    } else fee?.let {
        listOf(main.sourceAccountId, main.destinationAccountId, main.sourceAmount,
            main.destinationAmount, main.categoryId, it.sourceAmount, it.categoryId).joinToString(":")
    } ?: uploadPlanSingle(main)

private fun uploadPlanSingle(main: EzTransactionCreateRequest) =
    listOf("single", main.type, main.time, main.sourceAccountId, main.destinationAccountId,
        main.sourceAmount, main.destinationAmount, main.categoryId).joinToString(":")

// Persist each confirmed ID before sending another request, including on retries after restart.
internal fun uploadLinkedBill(
    scope: String, billId: Long, main: EzTransactionCreateRequest, fee: EzTransactionCreateRequest?,
    previous: RemoteLink?, save: (RemoteLink) -> Unit, add: (EzTransactionCreateRequest) -> String,
): RemoteLink {
    val key = uploadPlan(main, fee)
    if (previous != null && (previous.scope != scope || previous.billId != billId || previous.planKey != key)) {
        throw EzBookkeepingException.MappingError("已关联的远端账单与本次交易不符，请先核对远端记录。")
    }
    // If the local status write failed, the server-confirmed ID still survives a restart.
    val link = previous?.takeIf { it.planKey == key } ?: RemoteLink(scope, billId, add(main), planKey = key).also(save)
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
