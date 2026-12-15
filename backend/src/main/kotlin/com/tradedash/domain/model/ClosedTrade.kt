package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.domain.valueobject.TradeOutcome
import com.tradedash.domain.valueobject.isPositive
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant

/**
 * A realized round-trip produced by FIFO matching: one record per closing execution,
 * aggregating every open lot that execution consumed. All monetary values are in [baseCurrency].
 */
data class ClosedTrade(
    val accountId: AccountId,
    val broker: BrokerType,
    val ticker: Ticker,
    val direction: PositionDirection,
    val quantity: BigDecimal,
    val entryTime: Instant,
    val exitTime: Instant,
    val avgEntryPriceBase: BigDecimal,
    val avgExitPriceBase: BigDecimal,
    val totalFeesBase: BigDecimal,
    val realizedPnlBase: BigDecimal,
    val baseCurrency: Currency,
    val closingExecutionId: String,
) {
    init {
        require(quantity.isPositive()) { "ClosedTrade quantity must be positive" }
        require(!exitTime.isBefore(entryTime)) { "ClosedTrade exitTime must not be before entryTime" }
        require(totalFeesBase.signum() >= 0) { "ClosedTrade fees must not be negative" }
    }

    val holdingDuration: Duration get() = Duration.between(entryTime, exitTime)

    val outcome: TradeOutcome
        get() = when (realizedPnlBase.signum()) {
            1 -> TradeOutcome.WIN
            -1 -> TradeOutcome.LOSS
            else -> TradeOutcome.BREAKEVEN
        }
}
