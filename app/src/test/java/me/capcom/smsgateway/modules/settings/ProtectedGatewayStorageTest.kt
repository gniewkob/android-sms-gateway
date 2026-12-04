package me.capcom.smsgateway.modules.settings

import java.lang.reflect.Type
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import me.capcom.smsgateway.modules.gateway.GatewayApi
import org.junit.Assert.*
import org.junit.Test

class ProtectedGatewayStorageTest {
    private val scope = "appliance:sms.example.invalid"
    private val token = "$scope:private_token"
    private val registration = "$scope:REGISTRATION_INFO"

    private class Plain : KeyValueStorage {
        val values = mutableMapOf<String, Any?>()
        override fun <T> set(key: String, value: T) { values[key] = value }
        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: String, typeOfT: Type): T? = values[key] as T?
        override fun remove(key: String) { values.remove(key) }
    }

    private class Records : CredentialRecords {
        val values = mutableMapOf<String, ByteArray>()
        var failWrites = false
        override fun read(field: String) = values[field]
        override fun write(field: String, value: ByteArray?) {
            check(!failWrites)
            if (value == null) values.remove(field) else values[field] = value
        }
        override fun hasRecords() = values.isNotEmpty()
    }

    private class Keys : CredentialKeyProvider {
        var key: SecretKey? = null
        override fun get(allowCreate: Boolean): SecretKey {
            key?.let { return it }
            check(allowCreate)
            return KeyGenerator.getInstance("AES").apply { init(256) }
                .generateKey().also { key = it }
        }
    }

    private val plain = Plain()
    private val records = Records()
    private val keys = Keys()
    private fun storage() = ProtectedGatewayStorage(plain, scope, records, keys)

    private fun rejects(block: () -> Unit) {
        try {
            block()
            fail("Expected protected storage failure")
        } catch (e: IllegalStateException) {
            assertEquals("Protected gateway credentials unavailable", e.message)
            assertNull(e.cause)
        }
    }

    @Test fun roundTripAfterReconstruction() {
        val fixture = GatewayApi.DeviceRegisterResponse("fixture-id", "fixture-token", "fixture-login", "fixture-password")
        storage().set(token, "synthetic-token")
        storage().set(registration, fixture)
        assertEquals("synthetic-token", storage().get<String>(token))
        assertEquals(fixture, storage().get<GatewayApi.DeviceRegisterResponse>(registration))
        assertTrue(plain.values.isEmpty())
        assertFalse(String(records.values.getValue(registration), Charsets.UTF_8).contains("fixture-password"))
    }

    @Test fun repeatedWritesUseDifferentEnvelopes() {
        storage().set(token, "same-fixture")
        val first = records.values.getValue(token).copyOf()
        storage().set(token, "same-fixture")
        assertFalse(first.contentEquals(records.values.getValue(token)))
        assertEquals("same-fixture", storage().get<String>(token))
    }

    @Test fun tamperingAndFieldSubstitutionAreRejected() {
        storage().set(token, "fixture")
        val original = records.values.getValue(token).copyOf()
        records.values[token] = original.copyOf().apply {
            this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte()
        }
        rejects { storage().get<String>(token) }
        records.values[registration] = original
        rejects { storage().get<String>(registration) }
    }

    @Test fun missingKeyDoesNotCreateReplacementForExistingRecords() {
        storage().set(token, "fixture")
        val previous = records.values.getValue(token).copyOf()
        keys.key = null
        rejects { storage().get<String>(token) }
        rejects { storage().set(token, "replacement") }
        assertNull(keys.key)
        assertTrue(previous.contentEquals(records.values.getValue(token)))
    }

    @Test fun legacyPlaintextIsNeverReadAndNullClearsProtectedRecord() {
        plain.set(token, "legacy-fixture")
        assertNull(storage().get<String>(token))
        storage().set(token, "new-fixture")
        storage().set<String?>(token, null)
        assertNull(storage().get<String>(token))
        assertEquals("legacy-fixture", plain.get<String>(token))
        assertTrue(records.values.isEmpty())
    }

    @Test fun writeFailureNeverFallsBackToPlaintext() {
        records.failWrites = true
        rejects { storage().set(token, "fixture") }
        assertTrue(plain.values.isEmpty())
    }

    @Test fun ordinarySettingsStillUseRegularStorage() {
        val enabled = "$scope:ENABLED"
        storage().set(enabled, true)
        assertEquals(true, storage().get<Boolean>(enabled))
        assertTrue(records.values.isEmpty())
    }
}
