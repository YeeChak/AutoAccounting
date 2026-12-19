package net.ankio.auto.adapter.ezbookkeeping

sealed class EzBookkeepingException(
    val userMessage: String,
    message: String = userMessage,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class ConfigError(message: String) : EzBookkeepingException(message)
    class AuthError : EzBookkeepingException("Authentication failed. Check the API token and server access settings.")
    class MappingError(message: String, val accountIssue: EzAccountIssue? = null) : EzBookkeepingException(message)
    class ApiError(val httpCode: Int, val errorCode: Int?, val serverMessage: String) :
        EzBookkeepingException("Server request failed (HTTP $httpCode, API ${errorCode ?: "—"}).")
    class Queued : EzBookkeepingException("Saved locally for automatic retry.")
    class Unconfirmed : EzBookkeepingException("Check the remote transaction before retrying.")
    class Conflict : EzBookkeepingException("The saved transaction no longer matches. Check the remote ledger.")
    class LocalUnavailable : EzBookkeepingException("Could not access the local bill.")
    class NetworkError : EzBookkeepingException("Could not reach ezBookkeeping. Check the server URL and network.")
}
