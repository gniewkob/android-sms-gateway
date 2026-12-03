package me.capcom.smsgateway.modules.gateway

import java.lang.reflect.Type
import me.capcom.smsgateway.BuildConfig
import me.capcom.smsgateway.modules.localserver.LocalServerSettings
import me.capcom.smsgateway.modules.settings.KeyValueStorage
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ApplianceTransportPolicyTest {
    private class Storage : KeyValueStorage {
        val values = mutableMapOf<String, Any?>()
        override fun <T> set(key: String, value: T) { values[key] = value }
        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: String, typeOfT: Type): T? = values[key] as T?
        override fun remove(key: String) { values.remove(key) }
    }

    private fun rejected(block: () -> Unit) {
        try {
            block()
            fail("Expected policy rejection")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test fun applianceIgnoresLegacySettings() {
        assumeTrue(BuildConfig.APPLIANCE)
        val store = Storage()
        store.set("ENABLED", true)
        store.set("cloud_url", "https://legacy.example.invalid/api/mobile/v1")
        store.set("private_token", "legacy-fixture")
        store.set("fcm_token", "legacy-push")
        val settings = GatewaySettings(store)
        assertFalse(settings.enabled)
        assertNull(settings.privateToken)
        assertNull(settings.fcmToken)
        assertEquals(ApplianceTransportPolicy.baseUrl, settings.serverUrl)
        assertEquals(GatewaySettings.NotificationChannel.SSE_ONLY, settings.notificationChannel)
        assertFalse(LocalServerSettings(store).enabled)
        LocalServerSettings(store).enabled = true
        assertFalse(LocalServerSettings(store).enabled)
    }

    @Test fun applianceRejectsOtherEndpointsBeforeImport() {
        assumeTrue(BuildConfig.APPLIANCE)
        val settings = GatewaySettings(Storage())
        rejected {
            settings.import(linkedMapOf("private_token" to "fixture", "cloud_url" to "https://other.example.invalid/api/mobile/v1"))
        }
        assertNull(settings.privateToken)
        settings.import(mapOf("cloud_url" to ApplianceTransportPolicy.baseUrl,
            "private_token" to "synthetic-fixture", "notification_channel" to "AUTO"))
        assertEquals("synthetic-fixture", settings.privateToken)
        assertEquals(GatewaySettings.NotificationChannel.SSE_ONLY, settings.notificationChannel)
    }

    @Test fun applianceChecksRestAndSseBeforeNetworking() {
        assumeTrue(BuildConfig.APPLIANCE)
        rejected { GatewayApi("https://other.example.invalid/api/mobile/v1", null) }
        rejected { ApplianceTransportPolicy.requireEvents("https://other.example.invalid/api/mobile/v1/events") }
        ApplianceTransportPolicy.requireEvents("${ApplianceTransportPolicy.baseUrl}/events")
    }

    @Test fun upstreamSettingsRemainIndependent() {
        assumeTrue(!BuildConfig.APPLIANCE)
        val store = Storage()
        val settings = GatewaySettings(store)
        assertEquals(GatewaySettings.PUBLIC_URL, settings.serverUrl)
        settings.enabled = true
        assertTrue(settings.enabled)
        LocalServerSettings(store).enabled = true
        assertTrue(LocalServerSettings(store).enabled)
    }
}
