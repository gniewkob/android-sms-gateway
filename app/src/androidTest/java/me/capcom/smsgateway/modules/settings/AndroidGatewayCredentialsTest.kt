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
        val context = InstrumentationRegistry.getInstrumentation().context
        val unique = "fixture-" + UUID.randomUUID()
        val alias = "smsgate.test.credentials.$unique"
        val prefs = context.getSharedPreferences(unique, Context.MODE_PRIVATE)
        val scope = "appliance:fixture.example.invalid"
        val field = "$scope:private_token"
        fun storage() = ProtectedGatewayStorage(
            PreferencesStorage(prefs, "regular"), scope,
            PreferenceCredentialRecords(prefs, scope), AndroidCredentialKey(alias)
        )
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            storage().set(field, "synthetic-fixture")
            assertEquals("synthetic-fixture", storage().get<String>(field))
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
            prefs.edit().clear().commit()
        }
    }
}
