package me.capcom.smsgateway.modules.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateEndpointPolicyTest {
    private val host = "sms-dev.example.invalid"
    private val base = "https://sms-dev.example.invalid/api/mobile/v1"

    @Test fun canonicalEndpoint() {
        for (url in listOf(base, "$base/", "HTTPS://SMS-DEV.EXAMPLE.INVALID:443/api/mobile/v1")) {
            assertEquals(url, base, PrivateEndpointPolicy.validate(url, host))
        }
    }

    @Test fun requiresIndependentApproval() {
        for (approved in listOf(null, "", "other.example.invalid", "sms-gate.app",
            "api.sms-gate.app", "127.0.0.1", "localhost", "sms-dev.example.invalid.")) {
            assertNull(approved, PrivateEndpointPolicy.validate(base, approved))
        }
    }

    @Test fun rejectsMissingOrInvalidEndpoint() {
        for (url in listOf(null, "", " ", "not a url", " $base", "$base ",
            "http://$host/api/mobile/v1", "https://$host:444/api/mobile/v1",
            "https://$host:/api/mobile/v1", "https://$host:0443/api/mobile/v1",
            "https://user@$host/api/mobile/v1", "$base?x=y", "$base#fragment",
            "https://$host/api/mobile/v1/../v1", "https://$host/api/mobile/%761",
            "https://$host/api/mobile/v2", "https://$host/", "https://$host/mobile/v1",
            "https://other.example.invalid/api/mobile/v1",
            "https://$host.evil.invalid/api/mobile/v1",
            "https://$host./api/mobile/v1", "https://api.sms-gate.app/api/mobile/v1",
            "https://127.0.0.1/api/mobile/v1", "https://[::1]/api/mobile/v1")) {
            assertNull(url, PrivateEndpointPolicy.validate(url, host))
        }
    }

    @Test fun rejectsUpstreamEvenIfConfiguredAsApprovedHost() {
        for (upstream in listOf("sms-gate.app", "api.sms-gate.app", "API.SMS-GATE.APP")) {
            assertNull(PrivateEndpointPolicy.validate("https://$upstream/api/mobile/v1", upstream))
        }
    }
}
