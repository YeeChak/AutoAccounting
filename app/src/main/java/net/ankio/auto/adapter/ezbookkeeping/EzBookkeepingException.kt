package net.ankio.auto.adapter.ezbookkeeping

sealed class EzBookkeepingException(
    val userMessage: String,
    message: String = userMessage,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class ConfigError(message: String) : EzBookkeepingException(message)
    class AuthError : EzBookkeepingException("Authentication failed. Check the API token and server access settings.")
    class MappingError(message: String) : EzBookkeepingException(message)
    class ApiError(val httpCode: Int, val errorCode: Int?, val serverMessage: String) :
        EzBookkeepingException("Server request failed (HTTP $httpCode, API ${errorCode ?: "—"}).")
    class NetworkError : EzBookkeepingException("Could not reach ezBookkeeping. Check the server URL and network.")
}
