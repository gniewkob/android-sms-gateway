package me.capcom.smsgateway.modules.settings

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Versioned authenticated envelope. The encryption provider supplies a fresh IV. */
internal object CredentialCipher {
    private const val VERSION: Byte = 1
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun seal(key: SecretKey, field: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv.size == IV_BYTES)
        cipher.updateAAD(field.toByteArray(Charsets.UTF_8))
        return byteArrayOf(VERSION) + iv + cipher.doFinal(plaintext)
    }

    fun open(key: SecretKey, field: String, envelope: ByteArray): ByteArray {
        require(envelope.size >= 1 + IV_BYTES + TAG_BITS / 8 && envelope[0] == VERSION)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key,
            GCMParameterSpec(TAG_BITS, envelope.copyOfRange(1, 1 + IV_BYTES)))
        cipher.updateAAD(field.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(envelope.copyOfRange(1 + IV_BYTES, envelope.size))
    }
}
