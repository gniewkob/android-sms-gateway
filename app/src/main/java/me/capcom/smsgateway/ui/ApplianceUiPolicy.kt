package me.capcom.smsgateway.ui

/** Operator-facing states never contain credential values or message content. */
internal object ApplianceUiPolicy {
    enum class Credentials { Missing, Stored, Registered, Unavailable }

    fun credentials(readToken: () -> String?, readRegistration: () -> Boolean): Credentials =
        try {
            val tokenPresent = !readToken().isNullOrBlank()
            when {
                readRegistration() -> Credentials.Registered
                tokenPresent -> Credentials.Stored
                else -> Credentials.Missing
            }
        } catch (_: Exception) {
            Credentials.Unavailable
        }

    fun mayEditCredentials(
        stopped: Boolean, enabled: Boolean, workerActive: Boolean?, credentials: Credentials
    ): Boolean = stopped && !enabled && workerActive == false &&
        (credentials == Credentials.Missing || credentials == Credentials.Stored)

    fun validToken(value: String): Boolean =
        value.length in 32..512 && value.all { it in '!'..'~' }
}
