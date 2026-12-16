package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Ticker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.andWhere
import org.jetbrains.exposed.v1.r2dbc.batchInsert
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.selectAll

class ExposedClosedTradeRepository(db: R2dbcDatabase) : ExposedRepository(db), ClosedTradeRepositoryPort {
    private val t = ClosedTradesTable

    /** Delete and re-insert in one transaction: readers see the old trades or the new ones, never a mix. */
    override suspend fun replaceForAccount(accountId: AccountId, trades: List<ClosedTrade>) {
        require(trades.all { it.accountId == accountId }) { "All trades must belong to account $accountId" }
        tx {
            t.deleteWhere { t.accountId eq accountId.value }
            if (trades.isNotEmpty()) {
                t.batchInsert(trades, shouldReturnGeneratedValues = false) { trade ->
                    this[t.accountId] = trade.accountId.value
                    this[t.broker] = trade.broker.name
                    this[t.ticker] = trade.ticker.symbol
                    this[t.direction] = trade.direction.name
                    this[t.entryTime] = trade.entryTime.forDb()
                    this[t.exitTime] = trade.exitTime.forDb()
                    this[t.quantity] = trade.quantity.forDb()
                    this[t.avgEntryPrice] = trade.avgEntryPriceBase.forDb()
                    this[t.avgExitPrice] = trade.avgExitPriceBase.forDb()
                    this[t.totalFeesBase] = trade.totalFeesBase.forDb()
                    this[t.realizedPnlBase] = trade.realizedPnlBase.forDb()
                    this[t.holdingDurationSeconds] = trade.holdingDuration.seconds
                    this[t.baseCurrency] = trade.baseCurrency.code
                    this[t.closingExecutionId] = trade.closingExecutionId
                }
            }
        }
    }

    override fun find(filter: TradeFilter): Flow<ClosedTrade> {
        val accountIds = requireNotNull(filter.accountIds) { "accountIds must be resolved by the application layer" }
        if (accountIds.isEmpty()) return emptyFlow()
        return flowOf {
            val query = t.selectAll().where { t.accountId inList accountIds.map { it.value } }
            filter.ticker?.let { ticker -> query.andWhere { t.ticker eq ticker.symbol } }
            filter.range?.let { range ->
                query.andWhere { t.exitTime greaterEq range.from.forDb() }
                query.andWhere { t.exitTime less range.toExclusive.forDb() }
            }
            query.orderBy(t.exitTime to SortOrder.ASC, t.closingExecutionId to SortOrder.ASC, t.id to SortOrder.ASC)
            filter.limit?.let { query.limit(it) }
            if (filter.offset > 0) query.offset(filter.offset.toLong())
            query.map { it.toClosedTrade() }
        }
    }

    private fun ResultRow.toClosedTrade() = ClosedTrade(
        accountId = AccountId(this[t.accountId]),
        broker = BrokerType.valueOf(this[t.broker]),
        ticker = Ticker.of(this[t.ticker]),
        direction = PositionDirection.valueOf(this[t.direction]),
        quantity = this[t.quantity],
        entryTime = this[t.entryTime].toInstant(),
        exitTime = this[t.exitTime].toInstant(),
        avgEntryPriceBase = this[t.avgEntryPrice],
        avgExitPriceBase = this[t.avgExitPrice],
        totalFeesBase = this[t.totalFeesBase],
        realizedPnlBase = this[t.realizedPnlBase],
        baseCurrency = Currency.of(this[t.baseCurrency]),
        closingExecutionId = this[t.closingExecutionId],
    )
}
