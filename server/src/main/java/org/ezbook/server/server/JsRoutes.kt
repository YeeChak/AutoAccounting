/*
 * Copyright (C) 2025 Ankio
 * Licensed under the Apache License, Version 3.0
 */

package org.ezbook.server.server

import android.content.Context
import io.ktor.application.ApplicationCall
import io.ktor.application.call
import io.ktor.request.receiveText
import io.ktor.response.respond
import io.ktor.routing.Route
import io.ktor.routing.post
import io.ktor.routing.route
import org.ezbook.server.models.ResultModel
import org.ezbook.server.tools.BillService
import org.ezbook.server.tools.isBase64Image

/**
 * 重写后的 jsRoutes，拆分业务逻辑，遵循单一职责原则
 */
fun Route.jsRoutes(context: Context, service: BillService) {
    route("/js") {
        post("/analysis") {
            val params = call.toAnalysisParams()
            call.respond(service.analyze(params, context))
        }

        post("/run") {
            val script = call.receiveText()
            call.respond(ResultModel.ok(service.executeJs(script)))
        }
    }
}

/**
 * 将 HTTP Query + Body 转为强类型参数。
 * Body 仅 data，通过 base64 前缀（data:image...）识别为图片。
 */
private suspend fun ApplicationCall.toAnalysisParams(): AnalysisParams {
    val body = receiveText()
    return analysisParams(
        app = request.queryParameters["app"].orEmpty(),
        type = request.queryParameters["type"].orEmpty(),
        fromAppData = request.queryParameters["fromAppData"].toBoolean(),
        body = body,
        manual = request.queryParameters["manual"].toBoolean(),
        localOnly = request.queryParameters["localOnly"].toBoolean()
    )
}

fun analysisParams(app: String, type: String, fromAppData: Boolean, body: String,
                   manual: Boolean, localOnly: Boolean): AnalysisParams {
    val image = body.isBase64Image()
    return AnalysisParams(app, type, fromAppData, if (image) "" else body,
        if (image) body else "", manual, !image && localOnly)
}

/**
 * 分析请求参数。
 */
data class AnalysisParams(
    val app: String,
    val type: String,
    val fromAppData: Boolean,
    val data: String,
    val image: String = "",
    /** 手动触发（如 OCR 手动触发）时为 true，此时 AI 识别不受开关限制 */
    val manual: Boolean = false,
    val localOnly: Boolean = false
)

// 仅在视觉服务失败且尚未写入账单时返回。普通超时或 5xx 不能安全地重发。
const val VISION_LOCAL_FALLBACK = 460
