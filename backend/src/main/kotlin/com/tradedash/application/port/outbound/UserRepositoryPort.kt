package com.tradedash.application.port.outbound

import com.tradedash.domain.model.User
import com.tradedash.domain.valueobject.UserId

interface UserRepositoryPort {
    /** Insert or update by id. @throws com.tradedash.application.UsernameTakenException on a duplicate username. */
    suspend fun save(user: User): User
    suspend fun findById(id: UserId): User?
    suspend fun findByUsername(username: String): User?
    /** Ordered by username. */
    suspend fun findAll(): List<User>
    /** @return true if a user was deleted. */
    suspend fun delete(id: UserId): Boolean
}
