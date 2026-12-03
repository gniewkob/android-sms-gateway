package me.capcom.smsgateway.modules.gateway

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * Fork-only policy for the planned private appliance transport.
 *
 * The approved host must come from an independently trusted configuration,
 * not from the untrusted endpoint being validated. This is a pure policy:
 * no DNS, networking or settings access. Not wired into upstream builds.
 */
internal object PrivateEndpointPolicy {
    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val apiPath = "/api/mobile/v1"

    private fun canonicalHost(value: String): String? {
        val host = value.lowercase(Locale.ROOT)
        if (host.length > 253) return null
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { !label.matches(it) }) return null
        if (labels.last().none { it in 'a'..'z' }) return null
        if (host == "sms-gate.app" || host.endsWith(".sms-gate.app")) return null
        return host
    }

    /**
     * Accept only the independently approved DNS host on HTTPS port 443,
     * at the fixed mobile API path. Return one canonical base URL or null.
     * The caller must fail closed on null; redirects need separate controls.
     */
    fun validate(configuredUrl: String?, approvedHost: String?): String? {
        val approved = approvedHost?.let(::canonicalHost) ?: return null
        val candidate = configuredUrl ?: return null
        if (candidate.isBlank() || candidate != candidate.trim()) return null
        val uri = try {
            URI(candidate)
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.isOpaque || !uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val host = uri.host?.let(::canonicalHost) ?: return null
        if (host != approved || (uri.port != -1 && uri.port != 443)) return null
        val authority = uri.rawAuthority ?: return null
        if (!authority.equals(host, ignoreCase = true) &&
            !authority.equals("$host:443", ignoreCase = true)) return null
        if (uri.rawPath != apiPath && uri.rawPath != "$apiPath/") return null
        return "https://$host$apiPath"
    }
}
