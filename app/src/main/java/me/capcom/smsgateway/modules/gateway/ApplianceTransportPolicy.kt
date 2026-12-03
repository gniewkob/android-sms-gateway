package me.capcom.smsgateway.modules.gateway

import me.capcom.smsgateway.BuildConfig

/** A build-owned destination, independent of imported settings. */
internal object ApplianceTransportPolicy {
    val baseUrl: String
        get() = requireBase("https://${BuildConfig.APPLIANCE_HOST}/api/mobile/v1")

    fun requireBase(candidate: String): String =
        requireNotNull(PrivateEndpointPolicy.validate(candidate, BuildConfig.APPLIANCE_HOST)) {
            "Endpoint is outside the appliance transport policy"
        }

    fun requireEvents(candidate: String) {
        require(candidate == "$baseUrl/events") {
            "Event stream is outside the appliance transport policy"
        }
    }
}
