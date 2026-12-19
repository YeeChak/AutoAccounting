/*
 * Copyright (C) 2025 ankio(ankio@ankio.net)
 * Licensed under the Apache License, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-3.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package org.ezbook.server.server

import io.ktor.application.call
import io.ktor.http.ContentType
import io.ktor.request.receive
import io.ktor.response.respond
import io.ktor.response.respondTextWriter
import io.ktor.routing.Route
import io.ktor.routing.get
import io.ktor.routing.post
import io.ktor.routing.route
import org.ezbook.server.ai.AiManager
import org.ezbook.server.models.ResultModel
import org.ezbook.server.tools.runCatchingExceptCancel

fun Route.aiApiRoutes() {
    val manager = AiManager.getInstance()
    route("/ai") {
        get("/providers") {
            call.respond(ResultModel.ok(manager.getProviderNames()))
        }

        get("/info") {
            call.respond(ResultModel.ok(manager.getProviderInfo(call.request.queryParameters["provider"].orEmpty())))
        }

        post("/models") {
            val body = call.receive<Map<String, String>>()
            runCatchingExceptCancel { manager.getAvailableModels(body) }.fold(
                onSuccess = { call.respond(ResultModel.ok(it)) },
                onFailure = { call.respond(ResultModel.error(500, "Cannot load models")) }
            )
        }

        post("/request") {
            val body = call.receive<Map<String, String>>()
            manager.request(
                body["system"].orEmpty(), body["user"].orEmpty(), body, body["image"].orEmpty()
            ).fold(
                onSuccess = { call.respond(ResultModel.ok(it)) },
                onFailure = { call.respond(ResultModel.error(500, it.publicMessage())) }
            )
        }

        post("/request/stream") {
            val body = call.receive<Map<String, String>>()
            call.respondTextWriter(ContentType.Text.EventStream) {
                write("data: [START]\n\n")
                flush()
                manager.request(
                    body["system"].orEmpty(), body["user"].orEmpty(), body, body["image"].orEmpty()
                ) { chunk ->
                    write("data: " + chunk.lines().joinToString("\ndata: ") + "\n\n")
                    flush()
                }.fold(
                    onSuccess = { write("data: [DONE]\n\n") },
                    onFailure = { write("event: error\ndata: ${it.publicMessage()}\n\n") }
                )
                flush()
            }
        }
    }
}

// Network exceptions can contain URLs, header values or raw provider data.
private fun Throwable.publicMessage(): String =
    message?.takeIf { it.matches(Regex("AI HTTP [0-9]{3}")) }
        ?: if (this is java.io.InterruptedIOException) "AI request timed out" else "AI request failed"
