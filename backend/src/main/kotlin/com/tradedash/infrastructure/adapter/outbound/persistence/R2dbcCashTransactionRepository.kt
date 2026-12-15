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
class R2dbcCashTransactionRepository(
    private val db: DatabaseClient,
    private val tx: TransactionalOperator,
) : CashTransactionRepositoryPort {

    override suspend fun insertIfAbsent(transactions: List<CashTransaction>): Int {
        if (transactions.isEmpty()) return 0
        return tx.executeAndAwait { transactions.sumOf { insert(it) }.toInt() }
    }

    private suspend fun insert(t: CashTransaction): Long =
        db.sql(
            """
            INSERT INTO cash_transactions (
                account_id, broker, external_tx_id, tx_type, ticker,
                amount_original, currency, amount_base, fx_rate_to_base, base_currency, settled_at
            ) VALUES (
                :accountId, :broker, :externalId, :type, :ticker,
                :amount, :currency, :amountBase, :fx, :baseCurrency, :settledAt
            )
            ON CONFLICT (broker, external_tx_id) DO NOTHING
            """.trimIndent(),
        )
            .bind("accountId", t.accountId.value)
            .bind("broker", t.broker.name)
            .bind("externalId", t.externalId)
            .bind("type", t.type.name)
            .bindNullable("ticker", t.ticker?.symbol)
            .bind("amount", t.amount.amount.forDb())
            .bind("currency", t.amount.currency.code)
            .bind("amountBase", t.amountBase.amount.forDb())
            .bind("fx", t.fxRateToBase.forDb())
            .bind("baseCurrency", t.baseCurrency.code)
            .bind("settledAt", t.settledAt)
            .fetch().awaitRowsUpdated()

    override fun find(accountIds: Set<AccountId>, range: DateRange?): Flow<CashTransaction> {
        if (accountIds.isEmpty()) return emptyFlow()
        val sql = buildString {
            append("SELECT * FROM cash_transactions WHERE account_id = ANY(:accountIds)")
            if (range != null) append(" AND settled_at >= :from AND settled_at < :to")
            append(" ORDER BY settled_at, external_tx_id")
        }
        var spec = db.sql(sql).bind("accountIds", accountIds.map { it.value }.toTypedArray())
        if (range != null) spec = spec.bind("from", range.from).bind("to", range.toExclusive)
        return spec.map { row, _ -> row.toCashTransaction() }.flow()
    }

    private fun Row.toCashTransaction() = CashTransaction(
        accountId = AccountId(required<UUID>("account_id")),
        broker = BrokerType.valueOf(required("broker")),
        externalId = required("external_tx_id"),
        type = CashTransactionType.valueOf(required("tx_type")),
        ticker = optional<String>("ticker")?.let(Ticker::of),
        amount = Money(required<BigDecimal>("amount_original"), Currency.of(required("currency"))),
        fxRateToBase = required<BigDecimal>("fx_rate_to_base"),
        baseCurrency = Currency.of(required("base_currency")),
        settledAt = required<Instant>("settled_at"),
    )
}
