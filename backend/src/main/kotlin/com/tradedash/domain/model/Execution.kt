package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.FinancialMath
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.domain.valueobject.isPositive
import java.math.BigDecimal
import java.time.Instant

/**
 * A single normalized fill.
 *
 * Conventions (adapters must normalize broker data to these):
 * - [quantity] is always positive; direction comes from [side].
 * - [price] and [fee] are in the native [currency]; [fee] is a non-negative cost.
 * - [fxRateToBase]: 1 unit of [currency] = fxRateToBase units of [baseCurrency].
 * - [multiplier] is the contract multiplier (1 for cash equities, e.g. 100 for US equity options).
 * - ([broker], [externalId]) is the idempotency key.
 */
data class Execution(
    val accountId: AccountId,
    val broker: BrokerType,
    val externalId: String,
    val ticker: Ticker,
    val isin: String?,
    val assetClass: AssetClass,
    val side: Side,
    val quantity: BigDecimal,
    val price: BigDecimal,
    val fee: BigDecimal,
    val currency: Currency,
    val fxRateToBase: BigDecimal,
    val baseCurrency: Currency,
    val executedAt: Instant,
    val multiplier: BigDecimal = BigDecimal.ONE,
) {
    init {
        require(externalId.isNotBlank()) { "Execution externalId must not be blank" }
        require(quantity.isPositive()) { "Execution $externalId: quantity must be positive (direction is given by side)" }
        require(price.signum() >= 0) { "Execution $externalId: price must not be negative" }
        require(fee.signum() >= 0) { "Execution $externalId: fee must be a non-negative cost" }
        require(fxRateToBase.isPositive()) { "Execution $externalId: fxRateToBase must be positive" }
        require(multiplier.isPositive()) { "Execution $externalId: multiplier must be positive" }
        require(currency != baseCurrency || fxRateToBase.compareTo(BigDecimal.ONE) == 0) {
            "Execution $externalId: fxRateToBase must be 1 when currency equals base currency"
        }
    }

    val priceBase: BigDecimal get() = price.multiply(fxRateToBase, FinancialMath.MC)
    val feeBase: BigDecimal get() = fee.multiply(fxRateToBase, FinancialMath.MC)
}
