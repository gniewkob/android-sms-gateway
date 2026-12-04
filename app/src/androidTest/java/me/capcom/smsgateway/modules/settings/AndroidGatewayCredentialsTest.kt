package me.capcom.smsgateway.modules.settings

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 23)
class AndroidGatewayCredentialsTest {
    @Test fun keystoreRoundTripAndMissingKeyRejection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val unique = "fixture-" + UUID.randomUUID()
        val alias = "smsgate.test.credentials.$unique"
        val prefs = context.getSharedPreferences(unique, Context.MODE_PRIVATE)
        val scope = "appliance:fixture.example.invalid"
        val field = "$scope:private_token"
        val records = PreferenceCredentialRecords(prefs, scope)
        val keys = AndroidCredentialKey(alias)
        fun storage() = ProtectedGatewayStorage(
            PreferencesStorage(prefs, "regular"), scope, records, keys
        )
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            // Diagnose each real Android primitive independently, without changing production errors.
            val key = stage("keystore generation") { keys.get(true) }
            val sample = "synthetic-fixture".toByteArray(Charsets.UTF_8)
            val envelope = stage("AES-GCM encryption") { CredentialCipher.seal(key, field, sample) }
            stage("preferences write") { records.write(field, envelope) }
            val persisted = stage("preferences read") { requireNotNull(records.read(field)) }
            assertArrayEquals(envelope, persisted)
            val restored = stage("AES-GCM decryption") {
                CredentialCipher.open(keys.get(false), field, persisted)
            }
            assertArrayEquals(sample, restored)
            stage("protected storage write") { storage().set(field, "synthetic-fixture") }
            assertEquals("synthetic-fixture", stage("protected storage read") { storage().get<String>(field) })
            assertNull(keystore.getKey(alias, null).encoded)
            val stored = prefs.getString(field, null)
            assertNotNull(stored)
            assertFalse(stored!!.contains("synthetic-fixture"))
            keystore.deleteEntry(alias)
            try {
                storage().get<String>(field)
                fail("Missing key must fail closed")
            } catch (e: IllegalStateException) {
                assertEquals("Protected gateway credentials unavailable", e.message)
            }
            assertFalse(keystore.containsAlias(alias))
            assertEquals(stored, prefs.getString(field, null))
        } finally {
            keystore.deleteEntry(alias)
            check(prefs.edit().clear().commit())
        }
    }
    // Test-only diagnostics: report operation and exception types, never messages or values.
    private fun <T> stage(name: String, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        throw AssertionError("$name failed: ${e.javaClass.name}; cause=${e.cause?.javaClass?.name ?: "none"}")
    }
}
