package com.tradedash.infrastructure.security

import org.springframework.boot.context.properties.ConfigurationProperties
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@ConfigurationProperties(prefix = "tradedash.security")
data class SecurityProperties(
    /** Base64 of 32 random bytes (AES-256). Generate with: openssl rand -base64 32 */
    val credentialsKey: String = "",
) {
    override fun toString() = "SecurityProperties(credentialsKey=****)"
}

/**
 * AES-256-GCM for secrets stored in the database. Output = version byte | 12-byte random nonce | ciphertext+tag.
 * [associatedData] (e.g. the account id) binds a ciphertext to its row, so it can't be copied to another one.
 */
class SecretCipher(base64Key: String) {
    private val key: SecretKeySpec
    private val random = SecureRandom()

    init {
        require(base64Key.isNotBlank()) {
            "CREDENTIALS_ENCRYPTION_KEY is not set. Generate one with `openssl rand -base64 32` and put it in .env"
        }
        val bytes = try {
            Base64.getDecoder().decode(base64Key.trim())
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("CREDENTIALS_ENCRYPTION_KEY is not valid Base64")
        }
        require(bytes.size == 32) { "CREDENTIALS_ENCRYPTION_KEY must decode to 32 bytes (got ${bytes.size})" }
        key = SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plaintext: String, associatedData: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(associatedData)
        }
        return byteArrayOf(VERSION) + nonce + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    }

    /** @throws GeneralSecurityException if the data was tampered with, belongs to another row, or the key differs. */
    fun decrypt(data: ByteArray, associatedData: ByteArray): String {
        if (data.size <= 1 + NONCE_BYTES || data[0] != VERSION) throw GeneralSecurityException("Unknown ciphertext format")
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, data, 1, NONCE_BYTES))
            updateAAD(associatedData)
        }
        return String(cipher.doFinal(data, 1 + NONCE_BYTES, data.size - 1 - NONCE_BYTES), Charsets.UTF_8)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
    }
}
