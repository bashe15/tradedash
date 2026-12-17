package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.UsernameTakenException
import com.tradedash.application.port.outbound.UserRepositoryPort
import com.tradedash.domain.model.PasswordHash
import com.tradedash.domain.model.User
import com.tradedash.domain.valueobject.UserId
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.upsert

class ExposedUserRepository(db: R2dbcDatabase) : ExposedRepository(db), UserRepositoryPort {
    private val t = UsersTable

    override suspend fun save(user: User): User {
        try {
            tx {
                t.upsert(t.id, onUpdateExclude = listOf(t.createdAt)) {
                    it[id] = user.id.value
                    it[username] = user.username
                    it[passwordHash] = user.passwordHash.value
                    it[firstName] = user.firstName
                    it[lastName] = user.lastName
                    it[createdAt] = user.createdAt.forDb()
                    it[updatedAt] = user.updatedAt.forDb()
                }
            }
        } catch (e: Exception) {
            // Two requests racing for the same username: the unique index decides.
            if (e.isIntegrityViolation()) throw UsernameTakenException(user.username)
            throw e
        }
        return user
    }

    override suspend fun findById(id: UserId): User? = tx {
        t.selectAll().where { t.id eq id.value }.map { it.toUser() }.firstOrNull()
    }

    override suspend fun findByUsername(username: String): User? = tx {
        t.selectAll().where { t.username eq username }.map { it.toUser() }.firstOrNull()
    }

    override suspend fun findAll(): List<User> = tx {
        t.selectAll().orderBy(t.username to SortOrder.ASC).map { it.toUser() }.toList()
    }

    override suspend fun delete(id: UserId): Boolean = tx {
        t.deleteWhere { t.id eq id.value } > 0
    }

    private fun ResultRow.toUser() = User(
        id = UserId(this[t.id]),
        username = this[t.username],
        passwordHash = PasswordHash(this[t.passwordHash]),
        firstName = this[t.firstName],
        lastName = this[t.lastName],
        createdAt = this[t.createdAt].toInstant(),
        updatedAt = this[t.updatedAt].toInstant(),
    )
}
