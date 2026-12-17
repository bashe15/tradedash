package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.CashTransactionRepositoryPort
import com.tradedash.domain.model.CashTransaction
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Money
import com.tradedash.domain.valueobject.Ticker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.andWhere
import org.jetbrains.exposed.v1.r2dbc.insertIgnore
import org.jetbrains.exposed.v1.r2dbc.selectAll

class ExposedCashTransactionRepository(db: R2dbcDatabase) : ExposedRepository(db), CashTransactionRepositoryPort {
    private val t = CashTransactionsTable

    override suspend fun insertIfAbsent(transactions: List<CashTransaction>): Int {
        if (transactions.isEmpty()) return 0
        return tx {
            transactions.sumOf { c ->
                t.insertIgnore {
                    it[accountId] = c.accountId.value
                    it[broker] = c.broker.name
                    it[externalId] = c.externalId
                    it[type] = c.type.name
                    it[ticker] = c.ticker?.symbol
                    it[amountOriginal] = c.amount.amount.forDb()
                    it[currency] = c.amount.currency.code
                    it[amountBase] = c.amountBase.amount.forDb()
                    it[fxRateToBase] = c.fxRateToBase.forDb()
                    it[baseCurrency] = c.baseCurrency.code
                    it[settledAt] = c.settledAt.forDb()
                }.insertedCount
            }
        }
    }

    override fun find(accountIds: Set<AccountId>, range: DateRange?): Flow<CashTransaction> {
        if (accountIds.isEmpty()) return emptyFlow()
        return flowOf {
            val query = t.selectAll().where { t.accountId inList accountIds.map { it.value } }
            if (range != null) {
                query.andWhere { t.settledAt greaterEq range.from.forDb() }
                query.andWhere { t.settledAt less range.toExclusive.forDb() }
            }
            query.orderBy(t.settledAt to SortOrder.ASC, t.externalId to SortOrder.ASC).map { it.toCashTransaction() }
        }
    }

    private fun ResultRow.toCashTransaction() = CashTransaction(
        accountId = AccountId(this[t.accountId]),
        broker = BrokerType.valueOf(this[t.broker]),
        externalId = this[t.externalId],
        type = CashTransactionType.valueOf(this[t.type]),
        ticker = this[t.ticker]?.let(Ticker::of),
        amount = Money(this[t.amountOriginal], Currency.of(this[t.currency])),
        fxRateToBase = this[t.fxRateToBase],
        baseCurrency = Currency.of(this[t.baseCurrency]),
        settledAt = this[t.settledAt].toInstant(),
    )
}
