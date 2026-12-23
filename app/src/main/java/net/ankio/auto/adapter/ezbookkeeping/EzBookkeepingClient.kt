package net.ankio.auto.adapter.ezbookkeeping

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.net.Proxy
import java.net.URLEncoder
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class EzBookkeepingClient(httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()
) {
    private val gson = Gson()
    private val client = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
    private val loopbackClient = client.newBuilder().proxy(Proxy.NO_PROXY).build()

    fun testConnection(config: EzBookkeepingConfig): EzUserProfile =
        request(config, "users/profile/get.json")

    fun listAccounts(config: EzBookkeepingConfig): List<EzAccount> =
        request(config, "accounts/list.json?visible_only=true")

    fun listCategories(config: EzBookkeepingConfig): Map<Int, List<EzCategory>> =
        request(config, "transaction/categories/list.json")

    fun listTags(config: EzBookkeepingConfig): List<EzTag> =
        request(config, "transaction/tags/list.json")

    fun listTagGroups(config: EzBookkeepingConfig): List<EzTagGroup> = try {
        request(config, "transaction/tags/groups/list.json")
    } catch (error: EzBookkeepingException.ApiError) {
        if (error.httpCode != 404) throw error
        try {
            request(config, "transaction/tag_groups/list.json")
        } catch (legacyError: EzBookkeepingException.ApiError) {
            if (legacyError.httpCode == 404) emptyList() else throw legacyError
        }
    }

    fun listTransactions(
        config: EzBookkeepingConfig, type: Int = TX_TYPE_EXPENSE, count: Int = 50,
    ): List<EzTransactionItem> = request<EzTransactionPageResponse>(
        config, "transactions/list.json?type=$type&count=$count&trim_account=true&trim_tag=true",
    ).items.orEmpty()

    fun recentIncome(config: EzBookkeepingConfig, accountId: String): List<EzTransactionItem> =
        request<EzTransactionPageResponse>(
            config, "transactions/list.json?type=$TX_TYPE_INCOME&account_ids=${URLEncoder.encode(accountId, "UTF-8")}" +
                "&count=50&trim_account=true&trim_tag=true"
        ).items.orEmpty()

    fun getTransaction(config: EzBookkeepingConfig, id: String): EzTransactionItem =
        request(config, "transactions/get.json?id=${URLEncoder.encode(id, "UTF-8")}&trim_account=true&trim_tag=true")

    fun addTransaction(config: EzBookkeepingConfig, data: EzTransactionCreateRequest): EzTransactionResponse =
        request<EzTransactionResponse>(
            config,
            if (data.expectedBalance == null) "transactions/add.json" else "accounts/adjust_balance.json",
            CreateBody(gson.toJson(data))
        ).also {
            if (it.id.isNullOrBlank()) throw EzBookkeepingException.Unconfirmed()
        }

    // A connection failure before writeTo is safe to retry. Once bytes may have
    // left the process we need an explicit rejection or a confirmed remote ID.
    private class CreateBody(json: String) : RequestBody() {
        private val body = json.toRequestBody("application/json".toMediaType())
        var started = false
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun isOneShot() = true
        override fun writeTo(sink: okio.BufferedSink) {
            started = true
            body.writeTo(sink)
        }
    }

    fun deleteTransaction(config: EzBookkeepingConfig, id: String): Boolean =
        request<Boolean>(
            config, "transactions/delete.json",
            gson.toJson(EzTransactionDeleteRequest(id)).toRequestBody("application/json".toMediaType())
        )

    private inline fun <reified T> request(
        config: EzBookkeepingConfig, path: String, body: RequestBody? = null,
    ): T {
        val base = EzBookkeepingConfig.normalizeServerUrl(config.serverUrl)
        val token = config.apiToken.trim()
        if (token.isEmpty() || token.any { it.code !in 33..126 }) {
            throw EzBookkeepingException.ConfigError("Set a valid API token in Recording Settings.")
        }
        val zone = TimeZone.getDefault()
        val url = "$base/api/v1/$path".toHttpUrl()
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", "AutoAccounting")
            .header("Accept", "application/json")
            .header("X-Timezone-Name", zone.id)
            .header("X-Timezone-Offset", (zone.getOffset(System.currentTimeMillis()) / 60_000).toString())
            .apply { if (body != null) post(body) }
            .build()
        val transport = if (EzBookkeepingConfig.isLoopback(url.host)) loopbackClient else client
        try {
            transport.newCall(request).execute().use { response ->
                val httpCode = response.code
                if (httpCode == 401 || httpCode == 403) throw EzBookkeepingException.AuthError()
                val envelope = try {
                    gson.fromJson<EzApiResponse<JsonElement>>(
                        response.body?.charStream(), object : TypeToken<EzApiResponse<JsonElement>>() {}.type
                    )
                } catch (_: JsonParseException) {
                    null
                }
                val errorCode = envelope?.errorCode
                if (errorCode in AUTH_CODES) throw EzBookkeepingException.AuthError()
                if (body is CreateBody && envelope?.success != false &&
                    ((response.isSuccessful && (envelope?.success != true || envelope.result == null ||
                        envelope.result.isJsonNull)) || (httpCode in 500..599 && httpCode != 503))
                ) throw EzBookkeepingException.Unconfirmed()
                if (!response.isSuccessful || envelope?.success != true || envelope.result == null ||
                    envelope.result.isJsonNull
                ) {
                    val message = envelope?.errorMessage.orEmpty()
                        .replace(token, "[redacted]").replace(config.apiToken, "[redacted]")
                        .take(300)
                        .ifBlank {
                            if (httpCode in REDIRECT_CODES) "Redirected (HTTP $httpCode); configure the final URL directly."
                            else ""
                        }
                    throw EzBookkeepingException.ApiError(httpCode, errorCode, message)
                }
                return try {
                    gson.fromJson<T>(envelope.result, object : TypeToken<T>() {}.type)
                        ?: throw EzBookkeepingException.ApiError(httpCode, errorCode, "Missing result.")
                } catch (_: JsonParseException) {
                    if (body is CreateBody) throw EzBookkeepingException.Unconfirmed()
                    throw EzBookkeepingException.ApiError(httpCode, errorCode, "Invalid result.")
                }
            }
        } catch (_: IOException) {
            if (body is CreateBody && body.started) throw EzBookkeepingException.Unconfirmed()
            throw EzBookkeepingException.NetworkError()
        } catch (error: CancellationException) {
            throw error
        } catch (_: RuntimeException) {
            if (body is CreateBody && body.started) throw EzBookkeepingException.Unconfirmed()
            throw EzBookkeepingException.ApiError(200, null, "Invalid response.")
        }
    }

    private companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val AUTH_CODES = ((202001..202007) + listOf(202011, 202012, 202015)).toSet()
    }
}
