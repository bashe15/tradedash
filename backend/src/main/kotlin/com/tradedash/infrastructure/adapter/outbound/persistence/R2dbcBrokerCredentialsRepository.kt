package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.CredentialsUnreadableException
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.infrastructure.security.SecretCipher
import io.r2dbc.spi.Row
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.awaitRowsUpdated
import org.springframework.r2dbc.core.awaitSingleOrNull
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Encrypts the token before it reaches the database and decrypts it on read. */
class R2dbcBrokerCredentialsRepository(
    private val db: DatabaseClient,
    private val cipher: SecretCipher,
) : BrokerCredentialsRepositoryPort {

    override suspend fun save(credentials: BrokerCredentials): BrokerCredentials {
        val id = credentials.accountId
        db.sql(
            """
            INSERT INTO broker_credentials
                (account_id, token_ciphertext, query_id, token_expires_on, created_at, updated_at)
            VALUES (:accountId, :token, :queryId, :expiresOn, :at, :at)
            ON CONFLICT (account_id) DO UPDATE SET
                token_ciphertext = EXCLUDED.token_ciphertext,
                query_id = EXCLUDED.query_id,
                token_expires_on = EXCLUDED.token_expires_on,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
        )
            .bind("accountId", id.value)
            .bind("token", ByteBuffer.wrap(cipher.encrypt(credentials.token.value, aad(id))))
            .bindNullable("queryId", credentials.queryId)
            .bind("expiresOn", credentials.tokenExpiresOn)
            .bind("at", credentials.updatedAt)
            .fetch().awaitRowsUpdated()
        return credentials
    }

    override suspend fun findByAccount(accountId: AccountId): BrokerCredentials? =
        db.sql("SELECT * FROM broker_credentials WHERE account_id = :id")
            .bind("id", accountId.value)
            .map { row, _ -> row.toCredentials() }
            .awaitSingleOrNull()

    override suspend fun delete(accountId: AccountId): Boolean =
        db.sql("DELETE FROM broker_credentials WHERE account_id = :id")
            .bind("id", accountId.value)
            .fetch().awaitRowsUpdated() > 0

    private fun Row.toCredentials(): BrokerCredentials {
        val accountId = AccountId(required<UUID>("account_id"))
        val buffer = required<ByteBuffer>("token_ciphertext")
        val ciphertext = ByteArray(buffer.remaining()).also { buffer.get(it) }
        val token = try {
            cipher.decrypt(ciphertext, aad(accountId))
        } catch (e: GeneralSecurityException) {
            throw CredentialsUnreadableException(accountId)
        }
        return BrokerCredentials(
            accountId = accountId,
            token = SecretToken(token),
            queryId = optional("query_id"),
            tokenExpiresOn = required<LocalDate>("token_expires_on"),
            updatedAt = required<Instant>("updated_at"),
        )
    }

    private fun aad(accountId: AccountId): ByteArray = "broker_credentials:${accountId.value}".toByteArray()
}
