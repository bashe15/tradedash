package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.upsert

class ExposedBrokerAccountRepository(db: R2dbcDatabase) : ExposedRepository(db), BrokerAccountRepositoryPort {
    private val t = BrokerAccountsTable

    /** Insert, or rename an existing account; broker, currency and creation time never change. */
    override suspend fun save(account: BrokerAccount): BrokerAccount = tx {
        t.upsert(t.id, onUpdateExclude = listOf(t.brokerType, t.baseCurrency, t.createdAt)) {
            it[id] = account.id.value
            it[brokerType] = account.brokerType.name
            it[alias] = account.alias
            it[baseCurrency] = account.baseCurrency.code
            it[createdAt] = account.createdAt.forDb()
        }
        account
    }

    override suspend fun findById(id: AccountId): BrokerAccount? = tx {
        t.selectAll().where { t.id eq id.value }.map { it.toBrokerAccount() }.firstOrNull()
    }

    override fun findAll(): Flow<BrokerAccount> = flowOf {
        t.selectAll().orderBy(t.createdAt to SortOrder.ASC, t.id to SortOrder.ASC).map { it.toBrokerAccount() }
    }

    private fun ResultRow.toBrokerAccount() = BrokerAccount(
        id = AccountId(this[t.id]),
        brokerType = BrokerType.valueOf(this[t.brokerType]),
        alias = this[t.alias],
        baseCurrency = Currency.of(this[t.baseCurrency]),
        createdAt = this[t.createdAt].toInstant(),
    )
}
