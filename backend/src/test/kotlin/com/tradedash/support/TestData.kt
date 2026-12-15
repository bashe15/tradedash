package com.tradedash.support

import com.tradedash.domain.model.CashTransaction
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.model.Execution
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Money
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.Ticker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

val ACCOUNT = AccountId(UUID.fromString("00000000-0000-0000-0000-000000000001"))
val T0: Instant = Instant.parse("2025-01-06T14:30:00Z")

fun day(n: Long, hour: Long = 0): Instant = T0.plusSeconds(n * 86_400 + hour * 3_600)

fun dec(value: String): BigDecimal = BigDecimal(value)

/** Scale-insensitive BigDecimal assertion. */
fun assertDecimal(expected: String, actual: BigDecimal?, message: String? = null) {
    assertNotNull(actual, message)
    assertEquals(0, BigDecimal(expected).compareTo(actual), "${message ?: ""} expected <$expected> but was <${actual!!.toPlainString()}>")
}

fun execution(
    id: String,
    side: Side,
    qty: String,
    price: String,
    at: Instant,
    fee: String = "0",
    ticker: String = "AAPL",
    currency: Currency = Currency.EUR,
    fx: String = "1",
    base: Currency = Currency.EUR,
    multiplier: String = "1",
    account: AccountId = ACCOUNT,
) = Execution(
    accountId = account, broker = BrokerType.IBKR, externalId = id, ticker = Ticker.of(ticker), isin = null,
    assetClass = AssetClass.STOCK, side = side, quantity = dec(qty), price = dec(price), fee = dec(fee),
    currency = currency, fxRateToBase = dec(fx), baseCurrency = base, executedAt = at, multiplier = dec(multiplier),
)

fun closedTrade(pnl: String, exit: Instant, entry: Instant = exit.minusSeconds(3_600), fees: String = "0") = ClosedTrade(
    accountId = ACCOUNT, broker = BrokerType.IBKR, ticker = Ticker.of("AAPL"), direction = PositionDirection.LONG,
    quantity = BigDecimal.ONE, entryTime = entry, exitTime = exit, avgEntryPriceBase = dec("100"),
    avgExitPriceBase = dec("100").add(dec(pnl)), totalFeesBase = dec(fees), realizedPnlBase = dec(pnl),
    baseCurrency = Currency.EUR, closingExecutionId = "x-$pnl-$exit",
)

fun cash(id: String, type: CashTransactionType, amount: String, at: Instant, currency: Currency = Currency.EUR, fx: String = "1") =
    CashTransaction(
        accountId = ACCOUNT, broker = BrokerType.IBKR, externalId = id, type = type, ticker = null,
        amount = Money(dec(amount), currency), fxRateToBase = dec(fx), baseCurrency = Currency.EUR, settledAt = at,
    )
