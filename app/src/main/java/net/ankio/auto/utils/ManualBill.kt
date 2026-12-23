package net.ankio.auto.utils

import org.ezbook.server.constant.BillType
import org.ezbook.server.constant.DefaultData
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.tools.roundAmount

private const val MANUAL_CHANNEL = "manual"

internal fun newManualBill(book: String, now: Long = System.currentTimeMillis()) = BillInfoModel(
    type = BillType.Expend,
    time = now,
    bookName = book.ifBlank { DefaultData.DEFAULT_BOOK_NAME },
    channel = MANUAL_CHANNEL
)

internal val BillInfoModel.isManual: Boolean get() = channel == MANUAL_CHANNEL

internal fun Double.isValidManualAmount() = isFinite() && this > 0 && roundAmount() == this
