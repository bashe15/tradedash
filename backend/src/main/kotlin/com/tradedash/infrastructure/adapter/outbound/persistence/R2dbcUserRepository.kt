package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.UsernameTakenException
import com.tradedash.application.port.outbound.UserRepositoryPort
import com.tradedash.domain.model.PasswordHash
import com.tradedash.domain.model.User
import com.tradedash.domain.valueobject.UserId
import io.r2dbc.spi.Row
import kotlinx.coroutines.flow.toList
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.awaitRowsUpdated
import org.springframework.r2dbc.core.awaitSingleOrNull
import org.springframework.r2dbc.core.flow
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
class R2dbcUserRepository(private val db: DatabaseClient) : UserRepositoryPort {

    override suspend fun save(user: User): User {
        try {
            db.sql(
                """
                INSERT INTO users (id, username, password_hash, first_name, last_name, created_at, updated_at)
                VALUES (:id, :username, :passwordHash, :firstName, :lastName, :createdAt, :updatedAt)
                ON CONFLICT (id) DO UPDATE SET
                    username = EXCLUDED.username,
                    password_hash = EXCLUDED.password_hash,
                    first_name = EXCLUDED.first_name,
                    last_name = EXCLUDED.last_name,
                    updated_at = EXCLUDED.updated_at
                """.trimIndent(),
            )
                .bind("id", user.id.value)
                .bind("username", user.username)
                .bind("passwordHash", user.passwordHash.value)
                .bind("firstName", user.firstName)
                .bind("lastName", user.lastName)
                .bind("createdAt", user.createdAt)
                .bind("updatedAt", user.updatedAt)
                .fetch().awaitRowsUpdated()
        } catch (e: DataIntegrityViolationException) {
            // Two requests racing for the same username: the unique index decides.
            throw UsernameTakenException(user.username)
        }
        return user
    }

    override suspend fun findById(id: UserId): User? =
        db.sql("SELECT * FROM users WHERE id = :id").bind("id", id.value)
            .map { row, _ -> row.toUser() }.awaitSingleOrNull()

    override suspend fun findByUsername(username: String): User? =
        db.sql("SELECT * FROM users WHERE username = :username").bind("username", username)
            .map { row, _ -> row.toUser() }.awaitSingleOrNull()

    override suspend fun findAll(): List<User> =
        db.sql("SELECT * FROM users ORDER BY username").map { row, _ -> row.toUser() }.flow().toList()

    override suspend fun delete(id: UserId): Boolean =
        db.sql("DELETE FROM users WHERE id = :id").bind("id", id.value).fetch().awaitRowsUpdated() > 0

    private fun Row.toUser() = User(
        id = UserId(required<UUID>("id")),
        username = required("username"),
        passwordHash = PasswordHash(required("password_hash")),
        firstName = required("first_name"),
        lastName = required("last_name"),
        createdAt = required<Instant>("created_at"),
        updatedAt = required<Instant>("updated_at"),
    )
}
