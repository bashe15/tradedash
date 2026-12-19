package com.tradedash.application.usecase

import com.tradedash.application.FxRateUnavailableException
import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerPositionMark
import com.tradedash.application.port.outbound.FxRatePort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.CashTransaction
import com.tradedash.domain.model.Execution
import com.tradedash.domain.model.PositionMark
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.FinancialMath
import com.tradedash.domain.valueobject.Money
import com.tradedash.domain.valueobject.Ticker
import kotlinx.coroutines.CancellationException
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Converts raw broker records into domain objects for one account, resolving FX rates to the
 * account's base currency. Broker-supplied rates win; otherwise [FxRatePort] is queried (cached per sync).
 */
internal class ReportNormalizer(
    private val account: BrokerAccount,
    private val fxRates: FxRatePort,
) {
    private val cache = mutableMapOf<Pair<Currency, LocalDate>, BigDecimal>()

    suspend fun toExecution(raw: BrokerExecution): Execution {
        val currency = Currency.of(raw.currency)
        return Execution(
            accountId = account.id,
            broker = account.brokerType,
            externalId = raw.externalId,
            ticker = Ticker.of(raw.symbol),
            isin = raw.isin?.takeIf { it.isNotBlank() },
            assetClass = raw.assetClass,
            side = raw.side,
            quantity = raw.quantity,
            price = raw.price,
            fee = raw.fee,
            currency = currency,
            fxRateToBase = fxRate(currency, raw.executedAt, raw.fxRateToBase),
            baseCurrency = account.baseCurrency,
            executedAt = raw.executedAt,
            multiplier = raw.multiplier,
        )
    }

    suspend fun toCashTransaction(raw: BrokerCashTransaction): CashTransaction {
        val currency = Currency.of(raw.currency)
        return CashTransaction(
            accountId = account.id,
            broker = account.brokerType,
            externalId = raw.externalId,
            type = raw.type,
            ticker = raw.symbol?.takeIf { it.isNotBlank() }?.let(Ticker::of),
            amount = Money(raw.amount, currency),
            fxRateToBase = fxRate(currency, raw.settledAt, raw.fxRateToBase),
            baseCurrency = account.baseCurrency,
            settledAt = raw.settledAt,
        )
    }

    suspend fun toPositionMark(raw: BrokerPositionMark): PositionMark {
        val currency = Currency.of(raw.currency)
        return PositionMark(
            accountId = account.id,
            ticker = Ticker.of(raw.symbol),
            markPrice = raw.markPrice,
            currency = currency,
            markPriceBase = raw.markPrice.multiply(fxRate(currency, raw.markedAt, raw.fxRateToBase), FinancialMath.MC),
            markedAt = raw.markedAt,
        )
    }

    private suspend fun fxRate(currency: Currency, at: Instant, provided: BigDecimal?): BigDecimal {
        if (currency == account.baseCurrency) return BigDecimal.ONE
        if (provided != null) return provided
        val date = at.atZone(ZoneOffset.UTC).toLocalDate()
        cache[currency to date]?.let { return it }
        val rate = try {
            fxRates.rate(currency, account.baseCurrency, date)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw FxRateUnavailableException(currency, account.baseCurrency, date, e)
        }
        cache[currency to date] = rate
        return rate
    }
}
