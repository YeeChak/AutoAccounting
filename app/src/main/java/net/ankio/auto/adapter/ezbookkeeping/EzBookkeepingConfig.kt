package net.ankio.auto.adapter.ezbookkeeping

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

data class EzBookkeepingConfig(
    val serverUrl: String,
    val apiToken: String,
    val defaultAccountName: String = "",
    val defaultTransferCategoryId: String = "",
) {
    override fun toString() = "EzBookkeepingConfig(token=${maskToken(apiToken)})"

    companion object {
        fun normalizeServerUrl(raw: String): String {
            val value = raw.trim()
            val uri = runCatching { URI(value) }.getOrNull()
            if (uri == null || uri.rawAuthority.isNullOrBlank() || '@' in uri.rawAuthority ||
                uri.rawQuery != null || uri.rawFragment != null
            ) throw EzBookkeepingException.ConfigError("Enter a valid HTTP or HTTPS server URL.")
            val url = value.toHttpUrlOrNull()
                ?: throw EzBookkeepingException.ConfigError("Enter a valid HTTP or HTTPS server URL.")
            val host = url.host
            if (':' !in host && !host.trimEnd('.').split('.').all {
                    it.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))
                }
            ) throw EzBookkeepingException.ConfigError("Enter a valid server host.")
            val path = url.encodedPath.trimEnd('/')
            return url.newBuilder().encodedPath(
                when {
                    path.endsWith("/api/v1") -> path.removeSuffix("/api/v1")
                    path.endsWith("/api") -> path.removeSuffix("/api")
                    else -> path
                }.ifEmpty { "/" }
            ).build().toString().trimEnd('/')
        }

        internal fun isLoopback(host: String): Boolean =
            host.trimEnd('.') == "localhost" || host == "::1" || ipv4(host)?.first() == 127

        private fun ipv4(host: String): List<Int>? {
            val octets = host.trimEnd('.').split('.')
            if (octets.size != 4) return null
            return octets.map { it.toIntOrNull()?.takeIf { part -> part in 0..255 } ?: return null }
        }

        fun isCleartextPublicHost(normalizedUrl: String): Boolean {
            val url = normalizeServerUrl(normalizedUrl).toHttpUrlOrNull() ?: return false
            val host = url.host.trimEnd('.')
            if (url.isHttps || isLoopback(host) || host.endsWith(".local") || host.endsWith(".lan")) return false
            val parts = ipv4(host) ?: return true
            val (first, second) = parts
            return !(first == 10 || first == 192 && second == 168 ||
                first == 172 && second in 16..31 || first == 100 && second in 64..127)
        }

        fun maskToken(token: String): String = when {
            token.isBlank() -> ""
            token.length <= 8 -> "••••"
            else -> "••••" + token.takeLast(4)
        }
    }
}
