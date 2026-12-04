package me.capcom.smsgateway.modules.gateway

import me.capcom.smsgateway.BuildConfig
import okhttp3.HttpUrl
import java.io.IOException

/** A build-owned destination, independent of imported settings. */
internal object ApplianceTransportPolicy {
    val baseUrl: String
        get() = requireBase("https://${BuildConfig.APPLIANCE_HOST}/api/mobile/v1")

    fun requireBase(candidate: String): String =
        requireNotNull(PrivateEndpointPolicy.validate(candidate, BuildConfig.APPLIANCE_HOST)) {
            "Endpoint is outside the appliance transport policy"
        }

    // Validate the actual HTTP request after URL construction, not just its base.
    private val allowedPaths = setOf(
        "/api/mobile/v1/device", "/api/mobile/v1/message", "/api/mobile/v1/inbox",
        "/api/mobile/v1/settings", "/api/mobile/v1/user/code",
        "/api/mobile/v1/user/password", "/api/mobile/v1/events"
    )

    fun requireRequest(url: HttpUrl) {
        if (url.scheme != "https" || url.host != BuildConfig.APPLIANCE_HOST ||
            url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.fragment != null || url.encodedPath !in allowedPaths) {
            throw IOException("Request outside appliance transport policy")
        }
    }

    fun requireEvents(candidate: String) {
        require(candidate == "$baseUrl/events") {
            "Event stream is outside the appliance transport policy"
        }
    }
}
