package com.tradedash.infrastructure.security

import at.favre.lib.crypto.bcrypt.BCrypt
import at.favre.lib.crypto.bcrypt.LongPasswordStrategies
import com.tradedash.application.port.outbound.PasswordHasherPort
import com.tradedash.domain.model.PasswordHash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * BCrypt ($2a$) with a random salt per password. Runs on Dispatchers.Default: a hash takes ~100-250 ms of CPU.
 * Hashes made by the earlier Spring-based version keep verifying (same format).
 */
class BCryptPasswordHasher(private val strength: Int = DEFAULT_STRENGTH) : PasswordHasherPort {
    // UserService already refuses passwords over 72 bytes, the most BCrypt reads.
    private val hasher = BCrypt.with(BCrypt.Version.VERSION_2A, LongPasswordStrategies.truncate(BCrypt.Version.VERSION_2A))
    private val verifier = BCrypt.verifyer(BCrypt.Version.VERSION_2A, LongPasswordStrategies.truncate(BCrypt.Version.VERSION_2A))

    override suspend fun hash(password: String): PasswordHash =
        withContext(Dispatchers.Default) { PasswordHash(hasher.hashToString(strength, password.toCharArray())) }

    override suspend fun matches(password: String, hash: PasswordHash): Boolean =
        withContext(Dispatchers.Default) { verifier.verify(password.toCharArray(), hash.value).verified }

    companion object {
        const val DEFAULT_STRENGTH = 12
    }
}
