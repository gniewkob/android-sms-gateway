package me.capcom.smsgateway.modules.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.RequiresApi
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RequiresApi(Build.VERSION_CODES.M)
internal class AndroidCredentialKey(private val alias: String) : CredentialKeyProvider {
    override fun get(allowCreate: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null)
        if (existing != null) return existing as SecretKey
        check(allowCreate && !store.containsAlias(alias))
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }
}

internal class PreferenceCredentialRecords(
    private val preferences: SharedPreferences,
    private val scope: String,
) : CredentialRecords {
    override fun read(field: String): ByteArray? =
        preferences.getString(field, null)?.let { Base64.decode(it, Base64.NO_WRAP) }

    override fun write(field: String, value: ByteArray?) {
        val edit = preferences.edit()
        if (value == null) edit.remove(field)
        else edit.putString(field, Base64.encodeToString(value, Base64.NO_WRAP))
        check(edit.commit())
    }

    override fun hasRecords(): Boolean = preferences.all.keys.any { it.startsWith("$scope:") }
}

internal fun gatewayStorage(context: Context, regular: KeyValueStorage): KeyValueStorage {
    if (!me.capcom.smsgateway.BuildConfig.APPLIANCE) return regular
    check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
    val host = me.capcom.smsgateway.BuildConfig.APPLIANCE_HOST
    val scope = "appliance:$host"
    return ProtectedGatewayStorage(
        regular, scope,
        PreferenceCredentialRecords(
            context.getSharedPreferences("appliance_gateway_credentials", Context.MODE_PRIVATE),
            scope
        ),
        AndroidCredentialKey("smsgate.gateway.credentials.v1.$host")
    )
}
