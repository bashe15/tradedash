package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.domain.model.Execution
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.Ticker
import io.r2dbc.spi.Row
import kotlinx.coroutines.flow.Flow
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
class R2dbcExecutionRepository(
    private val db: DatabaseClient,
    private val tx: TransactionalOperator,
) : ExecutionRepositoryPort {

    override suspend fun insertIfAbsent(executions: List<Execution>): Int {
        if (executions.isEmpty()) return 0
        return tx.executeAndAwait {
            executions.sumOf { insert(it) }.toInt()
        }
    }

    private suspend fun insert(e: Execution): Long =
        db.sql(
            """
            INSERT INTO executions (
                account_id, broker, external_execution_id, ticker, isin, asset_class, side,
                quantity, price, fee, original_currency, original_price, original_fee,
                fx_rate_to_base, base_currency, multiplier, executed_at
            ) VALUES (
                :accountId, :broker, :externalId, :ticker, :isin, :assetClass, :side,
                :quantity, :priceBase, :feeBase, :currency, :price, :fee,
                :fx, :baseCurrency, :multiplier, :executedAt
            )
            ON CONFLICT (broker, external_execution_id) DO NOTHING
            """.trimIndent(),
        )
            .bind("accountId", e.accountId.value)
            .bind("broker", e.broker.name)
            .bind("externalId", e.externalId)
            .bind("ticker", e.ticker.symbol)
            .bindNullable("isin", e.isin)
            .bind("assetClass", e.assetClass.name)
            .bind("side", e.side.name)
            .bind("quantity", e.quantity.forDb())
            .bind("priceBase", e.priceBase.forDb())
            .bind("feeBase", e.feeBase.forDb())
            .bind("currency", e.currency.code)
            .bind("price", e.price.forDb())
            .bind("fee", e.fee.forDb())
            .bind("fx", e.fxRateToBase.forDb())
            .bind("baseCurrency", e.baseCurrency.code)
            .bind("multiplier", e.multiplier.forDb())
            .bind("executedAt", e.executedAt)
            .fetch().awaitRowsUpdated()

    override fun findByAccount(accountId: AccountId): Flow<Execution> =
        db.sql("SELECT * FROM executions WHERE account_id = :accountId ORDER BY executed_at, external_execution_id")
            .bind("accountId", accountId.value)
            .map { row, _ -> row.toExecution() }
            .flow()

    private fun Row.toExecution() = Execution(
        accountId = AccountId(required<UUID>("account_id")),
        broker = BrokerType.valueOf(required("broker")),
        externalId = required("external_execution_id"),
        ticker = Ticker.of(required("ticker")),
        isin = optional("isin"),
        assetClass = AssetClass.valueOf(required("asset_class")),
        side = Side.valueOf(required("side")),
        quantity = required<BigDecimal>("quantity"),
        price = required<BigDecimal>("original_price"),
        fee = required<BigDecimal>("original_fee"),
        currency = Currency.of(required("original_currency")),
        fxRateToBase = required<BigDecimal>("fx_rate_to_base"),
        baseCurrency = Currency.of(required("base_currency")),
        executedAt = required<Instant>("executed_at"),
        multiplier = required<BigDecimal>("multiplier"),
    )
}
