package com.tradedash.infrastructure.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.security.GeneralSecurityException
import java.util.Base64

class SecretCipherTest {
    private fun key(fill: Int) = Base64.getEncoder().encodeToString(ByteArray(32) { fill.toByte() })
    private val cipher = SecretCipher(key(7))
    private val aad = "row-1".toByteArray()

    @Test fun `round trip, with a fresh nonce each time`() {
        val a = cipher.encrypt("my-flex-token", aad)
        val b = cipher.encrypt("my-flex-token", aad)
        assertNotEquals(a.toList(), b.toList())
        assertEquals("my-flex-token", cipher.decrypt(a, aad))
        assertFalse(String(a, Charsets.ISO_8859_1).contains("my-flex-token"))
    }

    @Test fun `tampering, another row or another key is rejected`() {
        val data = cipher.encrypt("my-flex-token", aad)
        assertThrows<GeneralSecurityException> { cipher.decrypt(data.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }, aad) }
        assertThrows<GeneralSecurityException> { cipher.decrypt(data, "row-2".toByteArray()) }
        assertThrows<GeneralSecurityException> { SecretCipher(key(8)).decrypt(data, aad) }
        assertThrows<GeneralSecurityException> { cipher.decrypt(byteArrayOf(9, 1, 2), aad) }
    }

    @Test fun `the key must be 32 bytes of Base64`() {
        assertThrows<IllegalArgumentException> { SecretCipher("") }
        assertThrows<IllegalArgumentException> { SecretCipher("not base64!!") }
        assertThrows<IllegalArgumentException> { SecretCipher(Base64.getEncoder().encodeToString(ByteArray(16))) }
    }
}
