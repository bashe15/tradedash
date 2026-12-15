package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Ticker
import io.r2dbc.spi.Row
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.awaitRowsUpdated
import org.springframework.r2dbc.core.flow
import org.springframework.stereotype.Repository
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Repository
class R2dbcClosedTradeRepository(
    private val db: DatabaseClient,
    private val tx: TransactionalOperator,
) : ClosedTradeRepositoryPort {

    override suspend fun replaceForAccount(accountId: AccountId, trades: List<ClosedTrade>) {
        require(trades.all { it.accountId == accountId }) { "All trades must belong to account $accountId" }
        tx.executeAndAwait {
            db.sql("DELETE FROM closed_trades WHERE account_id = :accountId")
                .bind("accountId", accountId.value)
                .fetch().awaitRowsUpdated()
            trades.forEach { insert(it) }
        }
    }

    private suspend fun insert(t: ClosedTrade) {
        db.sql(
            """
            INSERT INTO closed_trades (
                account_id, broker, ticker, direction, entry_time, exit_time, quantity,
                avg_entry_price, avg_exit_price, total_fees_base, realized_pnl_base,
                holding_duration_seconds, base_currency, closing_execution_id
            ) VALUES (
                :accountId, :broker, :ticker, :direction, :entryTime, :exitTime, :quantity,
                :avgEntry, :avgExit, :fees, :pnl, :holdingSeconds, :baseCurrency, :closingExecutionId
            )
            """.trimIndent(),
        )
            .bind("accountId", t.accountId.value)
            .bind("broker", t.broker.name)
            .bind("ticker", t.ticker.symbol)
            .bind("direction", t.direction.name)
            .bind("entryTime", t.entryTime)
            .bind("exitTime", t.exitTime)
            .bind("quantity", t.quantity.forDb())
            .bind("avgEntry", t.avgEntryPriceBase.forDb())
            .bind("avgExit", t.avgExitPriceBase.forDb())
            .bind("fees", t.totalFeesBase.forDb())
            .bind("pnl", t.realizedPnlBase.forDb())
            .bind("holdingSeconds", t.holdingDuration.seconds)
            .bind("baseCurrency", t.baseCurrency.code)
            .bind("closingExecutionId", t.closingExecutionId)
            .fetch().awaitRowsUpdated()
    }

    override fun find(filter: TradeFilter): Flow<ClosedTrade> {
        val accountIds = requireNotNull(filter.accountIds) { "accountIds must be resolved by the application layer" }
        if (accountIds.isEmpty()) return emptyFlow()

        val sql = buildString {
            append("SELECT * FROM closed_trades WHERE account_id = ANY(:accountIds)")
            if (filter.ticker != null) append(" AND ticker = :ticker")
            if (filter.range != null) append(" AND exit_time >= :from AND exit_time < :to")
            append(" ORDER BY exit_time, closing_execution_id, id")
            if (filter.limit != null) append(" LIMIT :limit")
            if (filter.offset > 0) append(" OFFSET :offset")
        }
        var spec = db.sql(sql).bind("accountIds", accountIds.map { it.value }.toTypedArray())
        filter.ticker?.let { spec = spec.bind("ticker", it.symbol) }
        filter.range?.let { spec = spec.bind("from", it.from).bind("to", it.toExclusive) }
        filter.limit?.let { spec = spec.bind("limit", it) }
        if (filter.offset > 0) spec = spec.bind("offset", filter.offset)
        return spec.map { row, _ -> row.toClosedTrade() }.flow()
    }

    private fun Row.toClosedTrade() = ClosedTrade(
        accountId = AccountId(required<UUID>("account_id")),
        broker = BrokerType.valueOf(required("broker")),
        ticker = Ticker.of(required("ticker")),
        direction = PositionDirection.valueOf(required("direction")),
        quantity = required<BigDecimal>("quantity"),
        entryTime = required<Instant>("entry_time"),
        exitTime = required<Instant>("exit_time"),
        avgEntryPriceBase = required<BigDecimal>("avg_entry_price"),
        avgExitPriceBase = required<BigDecimal>("avg_exit_price"),
        totalFeesBase = required<BigDecimal>("total_fees_base"),
        realizedPnlBase = required<BigDecimal>("realized_pnl_base"),
        baseCurrency = Currency.of(required("base_currency")),
        closingExecutionId = required("closing_execution_id"),
    )
}
