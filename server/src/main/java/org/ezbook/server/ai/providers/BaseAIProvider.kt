package org.ezbook.server.ai.providers

import com.google.gson.Gson
import okhttp3.OkHttpClient
import okhttp3.Request
import org.ezbook.server.Server
import java.util.concurrent.TimeUnit

/** All protocols share connection pools and timeouts, not credentials. */
abstract class BaseAIProvider {
    abstract suspend fun getAvailableModels(): List<String>

    abstract suspend fun request(
        system: String,
        user: String,
        image: String = "",
        onChunk: ((String) -> Unit)? = null
    ): Result<String>

    private object Transport {
        val text = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .readTimeout(5, TimeUnit.MINUTES)
            // A redirect must not forward API key headers or retry an inference.
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
        val vision = text.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
        val gson = Gson()
        val think = Regex("(?si)<think\\b[^>]*?>.*?</think>")
    }

    protected val client get() = Transport.text
    protected fun recognitionClient(image: String) = if (image.isBlank()) client else Transport.vision
    protected val gson get() = Transport.gson
    protected fun String.removeThink() = replace(Transport.think, "").trim()
    protected fun Request.Builder.addUserAgent() = header("User-Agent", "AutoAccounting/${Server.versionCode}")
}
