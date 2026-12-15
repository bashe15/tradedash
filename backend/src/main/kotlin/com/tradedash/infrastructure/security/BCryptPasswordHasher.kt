package com.tradedash.infrastructure.security

import com.tradedash.application.port.outbound.PasswordHasherPort
import com.tradedash.domain.model.PasswordHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

/** BCrypt with a random salt per password. Runs on Dispatchers.Default: a hash takes ~100-250 ms of CPU. */
class BCryptPasswordHasher(strength: Int = DEFAULT_STRENGTH) : PasswordHasherPort {
    private val encoder = BCryptPasswordEncoder(strength)

    override suspend fun hash(password: String): PasswordHash =
        withContext(Dispatchers.Default) { PasswordHash(encoder.encode(password)) }

    override suspend fun matches(password: String, hash: PasswordHash): Boolean =
        withContext(Dispatchers.Default) { encoder.matches(password, hash.value) }

    companion object {
        const val DEFAULT_STRENGTH = 12
    }
}
