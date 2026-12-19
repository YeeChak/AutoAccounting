package net.ankio.auto.service.ocr

import org.ezbook.server.models.BillResultModel
import org.ezbook.server.models.ResultModel
import org.ezbook.server.server.VISION_LOCAL_FALLBACK

internal fun useVisionFirst(ai: Boolean, vision: Boolean, manual: Boolean, autoRecognition: Boolean) =
    ai && vision && (manual || autoRecognition)

/** 本地服务可能已经完成记账。只有明确的未入账响应才允许再次提交。 */
internal suspend fun recognizeFrame(
    vision: Boolean,
    sendImage: suspend () -> ResultModel<BillResultModel>,
    recognizeText: suspend (localOnly: Boolean) -> ResultModel<BillResultModel>?,
): ResultModel<BillResultModel>? {
    if (vision) {
        val result = sendImage()
        if (result.code != VISION_LOCAL_FALLBACK || result.data != null) return result
    }
    return recognizeText(vision)
}
