package me.capcom.smsgateway.modules.gateway

import java.io.IOException
import java.lang.reflect.Type
import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.modules.ping.PingSettings
import me.capcom.smsgateway.modules.settings.KeyValueStorage
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ApplianceOutboundPolicyTest {
    private class Storage : KeyValueStorage {
        val values = mutableMapOf<String, Any?>()
        override fun <T> set(key: String, value: T) { values[key] = value }
        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: String, typeOfT: Type): T? = values[key] as T?
        override fun remove(key: String) { values.remove(key) }
    }

    @Test fun approvedGatewayRequestPaths() {
        assumeTrue(BuildConfig.APPLIANCE)
        val base = ApplianceTransportPolicy.baseUrl
        for (path in listOf("device", "message", "inbox", "settings", "user/code", "user/password", "events")) {
            ApplianceTransportPolicy.requireRequest("$base/$path".toHttpUrl())
        }
        ApplianceTransportPolicy.requireRequest("$base/message?order=FIFO".toHttpUrl())
    }

    @Test fun otherOriginsAndPathsRejectedBeforeNetworking() {
        assumeTrue(BuildConfig.APPLIANCE)
        val host = BuildConfig.APPLIANCE_HOST
        val base = ApplianceTransportPolicy.baseUrl
        val denied = listOf(
            "https://other.example.invalid/api/mobile/v1/device",
            "http://$host/api/mobile/v1/device",
            "https://$host:8443/api/mobile/v1/device",
            "https://fixture:fixture@$host/api/mobile/v1/device",
            "$base/device#fragment",
            "$base/webhooks",
            "$base/device/extra",
            "$base/../device",
            "$base/%64evice"
        )
        for (candidate in denied) {
            try {
                ApplianceTransportPolicy.requireRequest(candidate.toHttpUrl())
                fail("Expected request rejection: $candidate")
            } catch (_: IOException) {
                // Rejected without invoking a network client.
            }
        }
    }

    @Test fun pingProfileIgnoresLegacyConfigurationAndPreservesUpstream() {
        val storage = Storage()
        storage.set("interval_seconds", 60)
        val settings = PingSettings(storage)
        if (BuildConfig.APPLIANCE) {
            assertFalse(settings.enabled)
            assertNull(settings.intervalSeconds)
            assertFalse(settings.import(mapOf("interval_seconds" to 90)))
            settings.intervalSeconds = 120
            assertEquals(60, storage.values["interval_seconds"])
        } else {
            assertTrue(settings.enabled)
            assertEquals(60, settings.intervalSeconds)
            settings.intervalSeconds = 120
            assertEquals(120, settings.intervalSeconds)
        }
    }
}
