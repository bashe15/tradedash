package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.domain.model.Execution
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.Ticker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.insertIgnore
import org.jetbrains.exposed.v1.r2dbc.selectAll

class ExposedExecutionRepository(db: R2dbcDatabase) : ExposedRepository(db), ExecutionRepositoryPort {
    private val t = ExecutionsTable

    /** One transaction for the batch: all rows are stored, or none. Known (broker, external id) pairs are skipped. */
    override suspend fun insertIfAbsent(executions: List<Execution>): Int {
        if (executions.isEmpty()) return 0
        return tx {
            executions.sumOf { e ->
                t.insertIgnore {
                    it[accountId] = e.accountId.value
                    it[broker] = e.broker.name
                    it[externalId] = e.externalId
                    it[ticker] = e.ticker.symbol
                    it[isin] = e.isin
                    it[assetClass] = e.assetClass.name
                    it[side] = e.side.name
                    it[quantity] = e.quantity.forDb()
                    it[price] = e.priceBase.forDb()
                    it[fee] = e.feeBase.forDb()
                    it[originalCurrency] = e.currency.code
                    it[originalPrice] = e.price.forDb()
                    it[originalFee] = e.fee.forDb()
                    it[fxRateToBase] = e.fxRateToBase.forDb()
                    it[baseCurrency] = e.baseCurrency.code
                    it[multiplier] = e.multiplier.forDb()
                    it[executedAt] = e.executedAt.forDb()
                }.insertedCount
            }
        }
    }

    override fun findByAccount(accountId: AccountId): Flow<Execution> = flowOf {
        t.selectAll().where { t.accountId eq accountId.value }
            .orderBy(t.executedAt to SortOrder.ASC, t.externalId to SortOrder.ASC)
            .map { it.toExecution() }
    }

    private fun ResultRow.toExecution() = Execution(
        accountId = AccountId(this[t.accountId]),
        broker = BrokerType.valueOf(this[t.broker]),
        externalId = this[t.externalId],
        ticker = Ticker.of(this[t.ticker]),
        isin = this[t.isin],
        assetClass = AssetClass.valueOf(this[t.assetClass]),
        side = Side.valueOf(this[t.side]),
        quantity = this[t.quantity],
        price = this[t.originalPrice],
        fee = this[t.originalFee],
        currency = Currency.of(this[t.originalCurrency]),
        fxRateToBase = this[t.fxRateToBase],
        baseCurrency = Currency.of(this[t.baseCurrency]),
        executedAt = this[t.executedAt].toInstant(),
        multiplier = this[t.multiplier],
    )
}
