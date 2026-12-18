package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.CredentialsUnreadableException
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.IbkrFields
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.infrastructure.security.SecretCipher
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.upsert
import java.security.GeneralSecurityException

/** Encrypts all secret fields (as one JSON object) before they reach the database and decrypts them on read. */
class ExposedBrokerCredentialsRepository(
    db: R2dbcDatabase,
    private val cipher: SecretCipher,
) : ExposedRepository(db), BrokerCredentialsRepositoryPort {
    private val t = BrokerCredentialsTable

    override suspend fun save(credentials: BrokerCredentials): BrokerCredentials = tx {
        val id = credentials.accountId
        val secretsJson = json.encodeToString(fieldMap, credentials.secrets.mapValues { it.value.value })
        t.upsert(t.accountId, onUpdateExclude = listOf(t.createdAt)) {
            it[accountId] = id.value
            it[secretsCiphertext] = cipher.encrypt(secretsJson, aad(id))
            it[settings] = json.encodeToString(fieldMap, credentials.settings)
            it[expiresOn] = credentials.expiresOn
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
        val plain = try {
            cipher.decrypt(this[t.secretsCiphertext], aad(accountId))
        } catch (e: GeneralSecurityException) {
            throw CredentialsUnreadableException(accountId)
        }
        return BrokerCredentials(
            accountId = accountId,
            secrets = decodeSecrets(plain, accountId).mapValues { SecretToken(it.value) },
            settings = json.decodeFromString(fieldMap, this[t.settings]),
            expiresOn = this[t.expiresOn],
            updatedAt = this[t.updatedAt].toInstant(),
        )
    }

    /** Before V6 the ciphertext held a bare IBKR Flex token rather than a JSON object. */
    private fun decodeSecrets(plain: String, accountId: AccountId): Map<String, String> {
        if (!plain.trimStart().startsWith("{")) return mapOf(IbkrFields.TOKEN to plain)
        return try {
            json.decodeFromString(fieldMap, plain)
        } catch (e: SerializationException) {
            throw CredentialsUnreadableException(accountId)
        }
    }

    private fun aad(accountId: AccountId): ByteArray = "broker_credentials:${accountId.value}".toByteArray()

    private companion object {
        val json = Json
        val fieldMap = MapSerializer(String.serializer(), String.serializer())
    }
}
