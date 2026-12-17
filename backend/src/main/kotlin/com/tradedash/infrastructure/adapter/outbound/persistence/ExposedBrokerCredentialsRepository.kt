package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.CredentialsUnreadableException
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.infrastructure.security.SecretCipher
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.upsert
import java.security.GeneralSecurityException

/** Encrypts the token before it reaches the database and decrypts it on read. */
class ExposedBrokerCredentialsRepository(
    db: R2dbcDatabase,
    private val cipher: SecretCipher,
) : ExposedRepository(db), BrokerCredentialsRepositoryPort {
    private val t = BrokerCredentialsTable

    override suspend fun save(credentials: BrokerCredentials): BrokerCredentials = tx {
        val id = credentials.accountId
        t.upsert(t.accountId, onUpdateExclude = listOf(t.createdAt)) {
            it[accountId] = id.value
            it[tokenCiphertext] = cipher.encrypt(credentials.token.value, aad(id))
            it[queryId] = credentials.queryId
            it[tokenExpiresOn] = credentials.tokenExpiresOn
            it[createdAt] = credentials.updatedAt.forDb()
            it[updatedAt] = credentials.updatedAt.forDb()
        }
        credentials
    }

    override suspend fun findByAccount(accountId: AccountId): BrokerCredentials? = tx {
        t.selectAll().where { t.accountId eq accountId.value }.map { it.toCredentials() }.firstOrNull()
    }

    override suspend fun delete(accountId: AccountId): Boolean = tx {
        t.deleteWhere { t.accountId eq accountId.value } > 0
    }

    private fun ResultRow.toCredentials(): BrokerCredentials {
        val accountId = AccountId(this[t.accountId])
        val token = try {
            cipher.decrypt(this[t.tokenCiphertext], aad(accountId))
        } catch (e: GeneralSecurityException) {
            throw CredentialsUnreadableException(accountId)
        }
        return BrokerCredentials(
            accountId = accountId,
            token = SecretToken(token),
            queryId = this[t.queryId],
            tokenExpiresOn = this[t.tokenExpiresOn],
            updatedAt = this[t.updatedAt].toInstant(),
        )
    }

    private fun aad(accountId: AccountId): ByteArray = "broker_credentials:${accountId.value}".toByteArray()
}
