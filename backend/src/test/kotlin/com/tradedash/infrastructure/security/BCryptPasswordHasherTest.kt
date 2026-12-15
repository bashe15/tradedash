package com.tradedash.infrastructure.security

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BCryptPasswordHasherTest {
    private val hasher = BCryptPasswordHasher(strength = 4) // low cost keeps the test fast

    @Test fun `hashes are salted BCrypt and verify`() = runBlocking {
        val a = hasher.hash("s3cret-pass")
        val b = hasher.hash("s3cret-pass")
        assertTrue(a.value.startsWith("\$2a\$04\$"), a.value)
        assertNotEquals(a.value, b.value, "random salt per hash")
        assertFalse("s3cret-pass" in a.value)
        assertTrue(hasher.matches("s3cret-pass", a))
        assertFalse(hasher.matches("s3cret-pasS", a))
    }
}
