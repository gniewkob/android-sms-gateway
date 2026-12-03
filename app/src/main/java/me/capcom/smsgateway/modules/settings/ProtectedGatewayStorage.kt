package me.capcom.smsgateway.modules.settings

import java.lang.reflect.Type
import javax.crypto.SecretKey

internal interface CredentialRecords {
    fun read(field: String): ByteArray?
    fun write(field: String, value: ByteArray?)
    fun hasRecords(): Boolean
}

internal fun interface CredentialKeyProvider {
    fun get(allowCreate: Boolean): SecretKey
}

/** Separate protected storage; never migrate or read legacy plaintext credentials. */
internal class ProtectedGatewayStorage(
    private val regular: KeyValueStorage,
    private val scope: String,
    private val records: CredentialRecords,
    private val keys: CredentialKeyProvider,
) : KeyValueStorage {
    private val serializer = ValueSerializer()
    private val protectedFields = setOf("$scope:REGISTRATION_INFO", "$scope:private_token")

    override fun <T> set(key: String, value: T) {
        if (key !in protectedFields) {
            regular.set(key, value)
            return
        }
        guarded {
            if (value == null) {
                records.write(key, null)
            } else {
                val secret = keys.get(!records.hasRecords())
                val bytes = serializer.serialize(value).toByteArray(Charsets.UTF_8)
                try {
                    records.write(key, CredentialCipher.seal(secret, key, bytes))
                } finally {
                    bytes.fill(0)
                }
            }
        }
    }

    override fun <T> get(key: String, typeOfT: Type): T? {
        if (key !in protectedFields) return regular.get(key, typeOfT)
        return guarded {
            val envelope = records.read(key) ?: return@guarded null
            val bytes = CredentialCipher.open(keys.get(false), key, envelope)
            try {
                serializer.deserialize<T>(String(bytes, Charsets.UTF_8), typeOfT)
            } finally {
                bytes.fill(0)
            }
        }
    }

    override fun remove(key: String) {
        if (key !in protectedFields) regular.remove(key)
        else guarded { records.write(key, null) }
    }

    private fun <T> guarded(block: () -> T): T = synchronized(lock) {
        try {
            block()
        } catch (_: Exception) {
            // Do not leak provider, JSON, or credential details into caller logs.
            throw IllegalStateException("Protected gateway credentials unavailable")
        }
    }

    companion object {
        // Serialize key creation and record updates across settings instances.
        private val lock = Any()
    }
}
