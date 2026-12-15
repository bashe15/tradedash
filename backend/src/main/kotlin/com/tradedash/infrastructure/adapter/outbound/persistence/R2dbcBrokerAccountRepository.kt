package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import io.r2dbc.spi.Row
import kotlinx.coroutines.flow.Flow
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.awaitRowsUpdated
import org.springframework.r2dbc.core.awaitSingleOrNull
import org.springframework.r2dbc.core.flow
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
class R2dbcBrokerAccountRepository(private val db: DatabaseClient) : BrokerAccountRepositoryPort {

    override suspend fun save(account: BrokerAccount): BrokerAccount {
        db.sql(
            """
            INSERT INTO broker_accounts (id, broker_type, account_alias, base_currency, created_at)
            VALUES (:id, :brokerType, :alias, :baseCurrency, :createdAt)
            ON CONFLICT (id) DO UPDATE SET account_alias = EXCLUDED.account_alias
            """.trimIndent(),
        )
            .bind("id", account.id.value)
            .bind("brokerType", account.brokerType.name)
            .bind("alias", account.alias)
            .bind("baseCurrency", account.baseCurrency.code)
            .bind("createdAt", account.createdAt)
            .fetch().awaitRowsUpdated()
        return account
    }

    override suspend fun findById(id: AccountId): BrokerAccount? =
        db.sql("SELECT * FROM broker_accounts WHERE id = :id")
            .bind("id", id.value)
            .map { row, _ -> row.toBrokerAccount() }
            .awaitSingleOrNull()

    override fun findAll(): Flow<BrokerAccount> =
        db.sql("SELECT * FROM broker_accounts ORDER BY created_at, id")
            .map { row, _ -> row.toBrokerAccount() }
            .flow()

    private fun Row.toBrokerAccount() = BrokerAccount(
        id = AccountId(required<UUID>("id")),
        brokerType = BrokerType.valueOf(required("broker_type")),
        alias = required("account_alias"),
        baseCurrency = Currency.of(required("base_currency")),
        createdAt = required<Instant>("created_at"),
    )
}
