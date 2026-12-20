package net.ankio.auto.service

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import net.ankio.auto.http.LocalNetwork
import okio.Buffer
import okio.buffer
import okio.source
import org.ezbook.server.ai.AiConnection
import org.ezbook.server.ai.AiEndpoint
import org.ezbook.server.ai.AiFeature
import org.ezbook.server.ai.AiProfiles
import org.ezbook.server.ai.AiProtocol
import org.ezbook.server.ai.AiProtocol.*
import org.ezbook.server.ai.providers.ProtocolProvider
import org.junit.Assert.*
import org.junit.Test

class AiProtocolTest {
    private data class Call(val line: String, val headers: Map<String, String>, val body: JsonObject)

    /** An isolated one-call loopback peer. Nothing contacts a model service. */
    private fun <T> exchange(
        format: AiProtocol, response: String, status: Int = 200, block: suspend (ProtocolProvider) -> T
    ): Pair<Call, T> = loopback(response, status) { base ->
        val endpoint = AiEndpoint.resolve(format.id, base, "fixture-model")
        runBlocking { block(ProtocolProvider(endpoint, "local-test")) }
    }

    private fun <T> loopback(
        response: String, status: Int = 200, block: (String) -> T
    ): Pair<Call, T> = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
        server.soTimeout = 5_000
        val task = FutureTask {
            server.accept().use { socket ->
                socket.soTimeout = 5_000
                val source = socket.getInputStream().source().buffer()
                val line = source.readUtf8LineStrict()
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val header = source.readUtf8LineStrict()
                    if (header.isEmpty()) break
                    headers[header.substringBefore(':').lowercase()] = header.substringAfter(':').trim()
                }
                val size = headers["content-length"]?.toLong() ?: 0L
                val payload = if (size > 0) JsonParser.parseString(source.readUtf8(size)).asJsonObject else JsonObject()
                val output = socket.getOutputStream()
                output.write(("HTTP/1.1 $status Test\r\nContent-Length: ${response.toByteArray().size}\r\n" +
                    "Connection: close\r\n\r\n$response").toByteArray())
                output.flush()
                Call(line, headers, payload)
            }
        }
        Thread(task, "ai-fixture").apply { isDaemon = true }.start()
        val base = "http://127.0.0.1:${server.localPort}/gateway"
        val result = block(base)
        task.get(6, TimeUnit.SECONDS) to result
    }

    @Test fun concurrentAnalysisAndBookkeepingKeepTheirOwnProtocolTokenAndModel() {
        val (receipt, second) = loopback("""{"output_text":"booked"}""") { receiptUrl ->
            loopback("""{"content":[{"type":"text","text":"analyzed"}]}""") { reportUrl ->
                val booking = AiConnection(AiEndpoint(RESPONSES, receiptUrl, "reader"), "stub-a")
                val analysis = AiConnection(AiEndpoint(MESSAGES, reportUrl, "writer"), "stub-b")
                val settings = AiProfiles.changes(AiFeature.BOOKKEEPING, booking) +
                    AiProfiles.changes(AiFeature.ANALYSIS, analysis)
                suspend fun send(feature: AiFeature) = AiConnection.saved(settings, emptyMap(), feature)
                    .client().request("test", "synthetic").getOrThrow()
                runBlocking {
                    val first = async { send(AiFeature.BOOKKEEPING) }
                    val second = async { send(AiFeature.ANALYSIS) }
                    assertEquals("booked", first.await())
                    assertEquals("analyzed", second.await())
                }
            }
        }
        val report = second.first
        assertEquals("POST /gateway/responses HTTP/1.1", receipt.line)
        assertEquals("Bearer stub-a", receipt.headers["authorization"])
        assertNull(receipt.headers["x-api-key"])
        assertEquals("reader", receipt.body["model"].asString)
        assertEquals("POST /gateway/messages HTTP/1.1", report.line)
        assertEquals("stub-b", report.headers["x-api-key"])
        assertNull(report.headers["authorization"])
        assertEquals("writer", report.body["model"].asString)
    }

    @Test fun chatKeepsExistingImageFormatAndEmptyBillObject() {
        val (call, result) = exchange(CHAT, """{"choices":[{"message":{"content":"{}"}}]}""") {
            it.request("sys", "hello", "YWJj")
        }
        assertEquals("{}", result.getOrThrow())
        assertEquals("POST /gateway/chat/completions HTTP/1.1", call.line)
        assertEquals("Bearer local-test", call.headers["authorization"])
        val messages = call.body.getAsJsonArray("messages")
        assertEquals("system", messages[0].asJsonObject["role"].asString)
        val image = messages[1].asJsonObject.getAsJsonArray("content")[1].asJsonObject
        assertEquals("data:image/jpeg;base64,YWJj", image.getAsJsonObject("image_url")["url"].asString)
    }

    @Test fun responsesReadsOnlyOutputTextAndRequestsNoStorage() {
        val data = """{"status":"completed","output":[{"type":"reasoning","text":"ignore"},
            {"type":"message","content":[{"type":"output_text","text":"A"},{"type":"output_text","text":"B"}]}]}"""
        val (call, result) = exchange(RESPONSES, data) {
            it.request("sys", "hello", "data:image/png;base64,YWJj")
        }
        assertEquals("AB", result.getOrThrow())
        assertEquals("POST /gateway/responses HTTP/1.1", call.line)
        assertEquals("Bearer local-test", call.headers["authorization"])
        assertEquals("sys", call.body["instructions"].asString)
        assertFalse(call.body["store"].asBoolean)
        assertFalse(call.body.has("messages"))
        val content = call.body.getAsJsonArray("input")[0].asJsonObject.getAsJsonArray("content")
        assertEquals("input_text", content[0].asJsonObject["type"].asString)
        assertEquals("input_image", content[1].asJsonObject["type"].asString)
        assertEquals("data:image/png;base64,YWJj", content[1].asJsonObject["image_url"].asString)
    }

    @Test fun messagesUsesVersionHeaderNativeImageAndRequiredTokenLimit() {
        val (call, result) = exchange(MESSAGES, """{"content":[{"type":"thinking","thinking":"skip"},{"type":"text","text":"ok"}]}""") {
            it.request("sys", "hello", "data:image/png;base64,YWJj")
        }
        assertEquals("ok", result.getOrThrow())
        assertEquals("POST /gateway/messages HTTP/1.1", call.line)
        assertEquals("local-test", call.headers["x-api-key"])
        assertEquals("2023-06-01", call.headers["anthropic-version"])
        assertNull(call.headers["authorization"])
        assertEquals("sys", call.body["system"].asString)
        assertTrue(call.body["max_tokens"].asInt > 0)
        val image = call.body.getAsJsonArray("messages")[0].asJsonObject.getAsJsonArray("content")[0].asJsonObject
        assertEquals("image/png", image.getAsJsonObject("source")["media_type"].asString)
        assertEquals("YWJj", image.getAsJsonObject("source")["data"].asString)
    }

    @Test fun geminiRetainsNativeRouteAndIgnoresThoughtParts() {
        val data = """{"candidates":[{"content":{"parts":[{"thought":true,"text":"private"},{"text":"ok"}]}}]}"""
        val (call, result) = exchange(GEMINI, data) { it.request("sys", "hello") }
        assertEquals("ok", result.getOrThrow())
        assertEquals("POST /gateway/v1beta/models/fixture-model:generateContent HTTP/1.1", call.line)
        assertEquals("local-test", call.headers["x-goog-api-key"])
    }

    @Test fun allFormatsListModelsWithTheCorrectCredentials() {
        for (format in AiProtocol.entries) {
            val data = if (format == GEMINI) """{"models":[{"name":"a"}]}"""
                else """{"data":[{"id":"a"},{"id":"a"},{"id":""}]}"""
            val (call, result) = exchange(format, data) { it.getAvailableModels() }
            assertEquals(listOf("a"), result)
            assertTrue(call.line.endsWith("/models HTTP/1.1"))
            assertFalse(call.line.contains("local-test"))
            val header = when (format) {
                MESSAGES -> "x-api-key"
                GEMINI -> "x-goog-api-key"
                else -> "authorization"
            }
            assertTrue(call.headers.getValue(header).endsWith("local-test"))
        }
    }

    @Test fun allStreamsIgnoreReasoningAndDeliverTextOnly() {
        val cases = mapOf(
            CHAT to """data: {"choices":[{"delta":{"content":"ok"}}]}""",
            RESPONSES to """data: {"type":"response.reasoning_text.delta","delta":"ignored"}

data:{"type":"response.output_text.delta","delta":"ok"}""",
            MESSAGES to """event: content_block_delta
data: {"delta":{"type":"text_delta","text":"ok"}}""",
            GEMINI to """data: {"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""
        )
        for ((format, event) in cases) {
            val chunks = mutableListOf<String>()
            val (call, result) = exchange(format, "$event\n\ndata: [DONE]\n\n") {
                it.request("", "hello") { text -> chunks.add(text) }
            }
            result.getOrThrow()
            assertEquals(listOf("ok"), chunks)
            assertEquals("text/event-stream", call.headers["accept"])
        }
    }

    @Test fun partialOrErrorRepliesCannotBecomeValidBills() {
        for (response in listOf(
            """{"status":"incomplete","output_text":"{}"}""", """{"error":{"message":"do not print"}}""",
            """{"output":[{"type":"reasoning"}]}""", "invalid"
        )) {
            assertTrue(exchange(RESPONSES, response) { it.request("", "test") }.second.isFailure)
        }
        val (_, result) = exchange(RESPONSES, """{"error":{"message":"secret"}}""", 401) { it.request("", "test") }
        assertEquals("AI HTTP 401", result.exceptionOrNull()?.message)
        val error = "event: error\ndata: {\"type\":\"error\"}\n\n"
        assertTrue(exchange(MESSAGES, error) { it.request("", "test") {} }.second.isFailure)
    }

    @Test fun localSseRelayKeepsNewlinesAndReportsCompletionAndErrors() {
        val events = mutableListOf<Pair<String, String>>()
        val buffer = Buffer().writeUtf8("data: [START]\n\ndata: A\ndata:  B\n\ndata: [DONE]\n\n")
        LocalNetwork.readAiEvents(buffer) { type, data -> events.add(type to data) }
        assertEquals(listOf("message" to "A\n B", "done" to ""), events)
        LocalNetwork.readAiEvents(Buffer().writeUtf8("event: error\ndata: failed\n\n")) { type, data ->
            events.add(type to data)
        }
        assertEquals("error" to "failed", events.last())
    }
}
