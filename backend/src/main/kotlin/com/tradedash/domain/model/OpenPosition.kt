package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Ticker
import java.math.BigDecimal
import java.time.Instant

/** Remaining (unmatched) FIFO lots for one instrument. Cost basis includes pro-rated entry fees. */
data class OpenPosition(
    val accountId: AccountId,
    val broker: BrokerType,
    val ticker: Ticker,
    val assetClass: AssetClass,
    val direction: PositionDirection,
    val quantity: BigDecimal,
    val avgEntryPriceBase: BigDecimal,
    val costBasisBase: BigDecimal,
    val multiplier: BigDecimal,
    val openedAt: Instant,
    val openLots: Int,
    val baseCurrency: Currency,
)
