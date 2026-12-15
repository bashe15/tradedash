package com.tradedash.application.port.outbound

import com.tradedash.domain.model.PasswordHash

/** Hashing is deliberately slow (CPU-bound); implementations must not block the caller's thread. */
interface PasswordHasherPort {
    suspend fun hash(password: String): PasswordHash
    suspend fun matches(password: String, hash: PasswordHash): Boolean
}
