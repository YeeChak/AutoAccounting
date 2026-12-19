package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.JsonParser
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Proxy as ReflectProxy
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class EzBookkeepingClientTest {
    @Test fun deletePostsStringId() {
        reply("transactions/delete.json", 200, """{"success":true,"result":true}""")
        assertTrue(client.deleteTransaction(config, "123"))
        val call = checkNotNull(received.poll(2, TimeUnit.SECONDS))
        assertEquals("POST", call.method)
        assertEquals("/house/api/v1/transactions/delete.json", call.path)
        assertEquals("""{"id":"123"}""", call.body)
    }

    @Test fun deleteRejectsApiError() {
        reply("transactions/delete.json", 200, """{"success":false,"errorCode":990}""")
        val error = runCatching { client.deleteTransaction(config, "123") }.exceptionOrNull()
        assertEquals(990, (error as EzBookkeepingException.ApiError).errorCode)
    }

    private data class Received(val path: String, val method: String, val headers: Map<String, String>, val body: String)
    private val received = LinkedBlockingQueue<Received>()
    // AGP compiles Kotlin tests against Android's API image. Load the JDK-only
    // HTTP server at runtime so the test uses a real server without build dependencies.
    private val serverType = Class.forName("com.sun.net.httpserver.HttpServer")
    private val handlerType = Class.forName("com.sun.net.httpserver.HttpHandler")
    private val exchangeType = Class.forName("com.sun.net.httpserver.HttpExchange")
    private lateinit var server: Any
    private lateinit var config: EzBookkeepingConfig
    private val client = EzBookkeepingClient(OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1))).build())

    @Before fun start() {
        server = checkNotNull(serverType.getMethod("create", InetSocketAddress::class.java, Int::class.javaPrimitiveType)
            .invoke(null, InetSocketAddress("127.0.0.1", 0), 0))
        val address = serverType.getMethod("getAddress").invoke(server) as InetSocketAddress
        config = EzBookkeepingConfig("http://127.0.0.1:${address.port}/house/api/v1/", "secret-test-token")
        serverType.getMethod("start").invoke(server)
    }

    @After fun stop() {
        if (::server.isInitialized) serverType.getMethod("stop", Int::class.javaPrimitiveType).invoke(server, 0)
    }

    private fun reply(endpoint: String, code: Int, text: String, location: String? = null,
                      respond: ((String) -> Pair<Int, String>?)? = null) {
        val handler = ReflectProxy.newProxyInstance(handlerType.classLoader, arrayOf(handlerType)) { _, method, args ->
            check(method.name == "handle")
            val exchange = checkNotNull(args).single()
            fun read(name: String): Any = checkNotNull(exchangeType.getMethod(name).invoke(exchange))
            try {
                @Suppress("UNCHECKED_CAST")
                val headers = read("getRequestHeaders") as Map<String, List<String>>
                val body = (read("getRequestBody") as InputStream).bufferedReader().use { it.readText() }
                received.add(Received((read("getRequestURI") as URI).toString(), read("getRequestMethod") as String,
                    headers.entries.associate { it.key.lowercase() to it.value.first() }, body))
                if (location != null) {
                    @Suppress("UNCHECKED_CAST")
                    val responseHeaders = read("getResponseHeaders") as MutableMap<String, List<String>>
                    responseHeaders["Location"] = listOf(location)
                }
                val response = if (respond == null) code to text else respond(body) ?: return@newProxyInstance null
                val bytes = response.second.toByteArray()
                exchangeType.getMethod("sendResponseHeaders", Int::class.javaPrimitiveType, Long::class.javaPrimitiveType)
                    .invoke(exchange, response.first, bytes.size.toLong())
                (read("getResponseBody") as OutputStream).use { it.write(bytes) }
            } finally {
                exchangeType.getMethod("close").invoke(exchange)
            }
            null
        }
        serverType.getMethod("createContext", String::class.java, handlerType)
            .invoke(server, "/house/api/v1/$endpoint", handler)
    }

    @Test fun sameConnectionRecoversFromServerOutageWithoutPollingEveryBill() = runBlocking {
        val endpoint = "transactions/add.json"
        val batch = listOf(PendingUpload(1, 100, "scope"), PendingUpload(2, 101, "scope"))
        suspend fun drain() = drainUploads(batch) { item ->
            runCatching {
                client.addTransaction(config, EzTransactionCreateRequest(
                    TX_TYPE_EXPENSE, "1", item.time, 480, "2", 100,
                    comment = "", clientSessionId = "autoaccounting-bill-${item.id}",
                ))
            }.exceptionOrNull()
        }
        reply(endpoint, 503, "temporarily unavailable")
        assertFalse(drain())
        assertEquals(1, received.size)
        serverType.getMethod("removeContext", String::class.java).invoke(server, "/house/api/v1/$endpoint")
        reply(endpoint, 200, """{"success":true,"result":{"id":"42"}}""")
        assertTrue(drain())
        assertEquals(3, received.size)
        assertEquals(received.remove().body, received.remove().body)
        assertTrue(received.remove().body.contains("autoaccounting-bill-2"))
    }

    private val ticket = PendingUpload(7, 1000000, "scope")
    private val main = EzTransactionCreateRequest(4, "10", 1000, 0, "20", 1234, "21", 1234,
        comment = "", clientSessionId = "main")
    private val fee = main.copy(type = 3, sourceAmount = 10, destinationAccountId = null,
        destinationAmount = null, clientSessionId = "fee")
    private val writes = LinkedBlockingQueue<String>()
    private val gson = com.google.gson.Gson()
    private var journal = ""
    private fun record() = gson.fromJson(journal, UploadRecord::class.java)
    private val checked = mutableListOf<String>()
    private fun send(review: UploadReview? = null, active: PendingUpload = ticket) =
        guardedUpload(active, main, fee, record(), null, review, { journal = gson.toJson(it) }, {},
            { id, _ -> checked.add(id) }) { client.addTransaction(config, it).id!! }

    private fun ledger(drop: String? = null, rejectFee: Boolean = false) {
        reply("transactions/add.json", 200, "") { body ->
            val session = JsonParser.parseString(body).asJsonObject["clientSessionId"].asString
            if (rejectFee && session == "fee" && received.size == 2) {
                503 to "temporarily unavailable"
            } else {
                writes.add(session)
                if (session == drop) null else 200 to """{"success":true,"result":{"id":"$session"}}"""
            }
        }
    }

    @Test fun droppedMainReceiptBlocksReplaysUntilExplicitLink() {
        ledger(drop = "main")
        repeat(3) { assertThrows(EzBookkeepingException.Unconfirmed::class.java) { send() } }
        assertEquals(1, received.size)
        assertNull(record().link)
        val review = UploadReview(record(), "main")
        assertThrows(EzBookkeepingException.Conflict::class.java) { send(review, ticket.copy(scope = "new")) }
        assertThrows(EzBookkeepingException.Conflict::class.java) { send(review, ticket.copy(time = 0)) }
        assertEquals("fee", send(review).feeId)
        assertEquals(listOf("main"), checked)
        assertEquals(listOf("main", "fee"), writes.toList())
        assertThrows(EzBookkeepingException.Conflict::class.java) { send(review) }
        assertEquals(2, received.size)
    }

    @Test fun droppedFeeReceiptRetainsMainAndDoesNotPostAgain() {
        ledger(drop = "fee")
        repeat(3) { assertThrows(EzBookkeepingException.Unconfirmed::class.java) { send() } }
        assertEquals("main", record().link?.remoteId)
        assertNull(record().link?.feeId)
        assertEquals("fee", send(UploadReview(record(), "fee")).feeId)
        assertEquals(listOf("main", "fee"), checked)
        assertEquals(listOf("main", "fee"), writes.toList())
        assertEquals(2, received.size)
    }

    @Test fun explicitFeeOutageRetriesOnlyFeeEvenAfterHistoryEviction() {
        ledger(rejectFee = true)
        assertTrue(assertThrows(EzBookkeepingException.ApiError::class.java) { send() }.isTemporaryUploadFailure())
        assertNull(record().attempt)
        assertEquals("main", record().link?.remoteId)
        assertEquals("fee", send().feeId)
        assertEquals(listOf("main"), checked)
        assertEquals(listOf("main", "fee"), writes.toList())
        assertEquals(3, received.size)
    }

    @Test fun reviewAfterVerifiedAbsenceAuthorizesOneNewAttempt() {
        ledger(drop = "fee")
        assertThrows(EzBookkeepingException.Unconfirmed::class.java) { send() }
        val review = UploadReview(record(), null)
        writes.remove("fee") // simulate rollback confirmed by the user
        assertThrows(EzBookkeepingException.Unconfirmed::class.java) { send(review) }
        assertThrows(EzBookkeepingException.Conflict::class.java) { send(review) }
        assertEquals(listOf("main", "fee"), writes.toList())
        assertEquals(3, received.size)
    }

    @Test fun verificationRequiresRemoteIdAndBothSidesOfTransfer() {
        val transaction = EzTransactionItem("1", main.type, main.categoryId, time = main.time,
            sourceAccountId = main.sourceAccountId, sourceAmount = main.sourceAmount,
            destinationAccountId = main.destinationAccountId, destinationAmount = main.destinationAmount)
        transaction.verifyRemote("1", main)
        for (wrong in listOf(transaction.copy(id = "2"), transaction.copy(destinationAccountId = "30"),
            transaction.copy(sourceAccountId = "30"), transaction.copy(time = 999), transaction.copy(categoryId = "3"))) {
            assertThrows(EzBookkeepingException.Conflict::class.java) { wrong.verifyRemote("1", main) }
        }
    }

    @Test fun gatewayTimeoutDoesNotAuthorizeAnotherPost() {
        reply("transactions/add.json", 504, "gateway timeout")
        repeat(2) { assertThrows(EzBookkeepingException.Unconfirmed::class.java) { send() } }
        assertEquals(1, received.size)
    }

    @Test fun confirmedJournalRestoresMissingHistoryWithoutNewPost() {
        ledger()
        val link = send()
        var restored: RemoteLink? = null
        guardedUpload(ticket, main, fee, record(), null, null, { error("unexpected progress") },
            { restored = it }, { id, _ -> checked.add(id) }) { error("duplicate") }
        assertEquals(link, restored)
        assertEquals(listOf("main", "fee"), checked)
        assertEquals(2, received.size)
    }

    @Test fun missingConfirmationRequiresReview() {
        reply("transactions/add.json", 200, """{"success":true,"result":{}}""")
        assertThrows(EzBookkeepingException.Unconfirmed::class.java) { send() }
        assertNotNull(record().attempt)
        assertEquals(1, received.size)
    }

    @Test fun checksHeadersMetadataRoutesAndPayload() {
        reply("users/profile/get.json", 200, """{"success":true,"result":{"username":"demo","defaultCurrency":"CNY"}}""")
        reply("accounts/list.json", 200, """{"success":true,"result":[]}""")
        reply("transaction/categories/list.json", 200, """{"success":true,"result":{"1":[],"2":[],"3":[]}}""")
        reply("transaction/tags/list.json", 200, """{"success":true,"result":[]}""")
        reply("transaction/tags/groups/list.json", 200, """{"success":true,"result":[{"id":"5","name":"Work"}]}""")
        reply("transactions/add.json", 200, """{"success":true,"result":{"id":"42"}}""")
        assertEquals("demo", client.testConnection(config).username)
        assertTrue(client.listAccounts(config).isEmpty())
        assertEquals(setOf(1, 2, 3), client.listCategories(config).keys)
        assertTrue(client.listTags(config).isEmpty())
        assertEquals("Work", client.listTagGroups(config).single().name)
        val request = EzTransactionCreateRequest(3, "10", 1000, 0, "20", 1234, comment = "🍜", clientSessionId = "autoaccounting-bill-5")
        assertEquals("42", client.addTransaction(config, request).id)
        val calls = (1..6).map { checkNotNull(received.poll(2, TimeUnit.SECONDS)) }
        assertTrue(calls[1].path.endsWith("?visible_only=true"))
        calls.forEach {
            assertEquals("Bearer ${config.apiToken}", it.headers["authorization"])
            assertEquals("application/json", it.headers["accept"])
            assertEquals("AutoAccounting", it.headers["user-agent"])
            val zone = TimeZone.getDefault()
            assertEquals(zone.id, it.headers["x-timezone-name"])
            assertEquals((zone.getOffset(System.currentTimeMillis()) / 60_000).toString(), it.headers["x-timezone-offset"])
        }
        assertEquals("POST", calls.last().method)
        val payload = JsonParser.parseString(calls.last().body).asJsonObject
        assertEquals(1234L, payload["sourceAmount"].asLong)
        assertEquals("🍜", payload["comment"].asString)
        assertEquals("autoaccounting-bill-5", payload["clientSessionId"].asString)
        assertFalse(payload.has("destinationAccountId"))
        assertFalse(payload.has("destinationAmount"))
        assertFalse(payload.has("tagIds"))
    }

    @Test fun supportsOlderServersWithOrWithoutTagGroups() {
        reply("transaction/tags/groups/list.json", 404, "not found")
        reply("transaction/tag_groups/list.json", 404, "not found")
        assertTrue(client.listTagGroups(config).isEmpty())
        assertTrue(received.take().path.endsWith("/transaction/tags/groups/list.json"))
        assertTrue(received.take().path.endsWith("/transaction/tag_groups/list.json"))
    }

    @Test fun listsExpensesAndFetchesAnEncodedTransactionId() {
        val item = """{"id":"42","type":3,"time":1700000000,"categoryId":"11","category":{"id":"11","name":"Lunch"},"sourceAccountId":"1","sourceAmount":1234,"comment":"Original"}"""
        reply("transactions/list.json", 200, """{"success":true,"result":{"items":[$item]}}""")
        reply("transactions/get.json", 200, """{"success":true,"result":$item}""")

        val listed = client.listTransactions(config).single()
        assertEquals("42", listed.id)
        assertEquals(1234L, listed.sourceAmount)
        assertEquals("Lunch", listed.category?.name)
        assertEquals(listed, client.getTransaction(config, "id +/&"))
        val listRequest = checkNotNull(received.poll(2, TimeUnit.SECONDS))
        val getRequest = checkNotNull(received.poll(2, TimeUnit.SECONDS))
        assertEquals("GET", listRequest.method)
        assertEquals("GET", getRequest.method)
        assertEquals("/house/api/v1/transactions/list.json?type=3&count=50&trim_account=true&trim_tag=true", listRequest.path)
        assertEquals("/house/api/v1/transactions/get.json?id=id+%2B%2F%26&trim_account=true&trim_tag=true", getRequest.path)
    }

    @Test fun propagatesCancellation() {
        val cancellation = CancellationException("HTTP request cancelled")
        val cancellingClient = EzBookkeepingClient(OkHttpClient.Builder()
            .addInterceptor { throw cancellation }
            .build())
        assertSame(cancellation, assertThrows(CancellationException::class.java) {
            cancellingClient.testConnection(config)
        })
    }

    @Test fun surfacesSafeErrorsAndNeverFollowsRedirects() {
        reply("users/profile/get.json", 200, """{"success":false,"errorCode":990,"errorMessage":"Bearer ${config.apiToken}"}""")
        reply("accounts/list.json", 401, config.apiToken)
        reply("transaction/categories/list.json", 200, """{"success":false,"errorCode":202003}""")
        reply("transaction/tags/list.json", 302, "redirect", "/stolen")
        reply("transactions/add.json", 503, "<html>unavailable</html>")
        val error = assertThrows(EzBookkeepingException.ApiError::class.java) { client.testConnection(config) }
        assertEquals(990, error.errorCode)
        assertFalse(error.stackTraceToString().contains(config.apiToken))
        assertFalse(error.serverMessage.contains(config.apiToken))
        assertThrows(EzBookkeepingException.AuthError::class.java) { client.listAccounts(config) }
        assertThrows(EzBookkeepingException.AuthError::class.java) { client.listCategories(config) }
        val redirect = assertThrows(EzBookkeepingException.ApiError::class.java) { client.listTags(config) }
        assertEquals(302, redirect.httpCode)
        assertEquals("Redirected (HTTP 302); configure the final URL directly.", redirect.serverMessage)
        assertEquals(503, assertThrows(EzBookkeepingException.ApiError::class.java) {
            client.addTransaction(config, EzTransactionCreateRequest(3, "10", 1000, 0, "20", 1234,
                comment = "", clientSessionId = "id"))
        }.httpCode)
    }
}
