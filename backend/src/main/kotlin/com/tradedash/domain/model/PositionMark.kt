package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.domain.valueobject.safeDivide
import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant

/**
 * The broker's mark (closing/current) price for one instrument the account holds, as of the last sync.
 * [markPriceBase] is [markPrice] converted to the account's base currency, so it compares with
 * [OpenPosition.avgEntryPriceBase].
 */
data class PositionMark(
    val accountId: AccountId,
    val ticker: Ticker,
    val markPrice: BigDecimal,
    val currency: Currency,
    val markPriceBase: BigDecimal,
    val markedAt: Instant,
) {
    init {
        require(markPrice.signum() >= 0) { "Mark price must not be negative" }
        require(markPriceBase.signum() >= 0) { "Mark price must not be negative" }
    }
}

/** An open position valued at the broker's mark price. Value fields are null when the broker reported no mark. */
data class ValuedPosition(val position: OpenPosition, val mark: PositionMark?) {
    /** quantity × multiplier × mark, in base currency. */
    val marketValueBase: BigDecimal? =
        mark?.let { position.quantity.multiply(position.multiplier, MC).multiply(it.markPriceBase, MC) }

    /** Market value minus cost basis (fees included) for longs; the reverse for shorts. */
    val unrealizedPnlBase: BigDecimal? = marketValueBase?.let {
        if (position.direction == PositionDirection.LONG) it.subtract(position.costBasisBase) else position.costBasisBase.subtract(it)
    }

    /** Unrealized P/L as a percentage of the cost basis, e.g. 12.5 for +12.5 %. */
    val unrealizedPnlPercent: BigDecimal? = unrealizedPnlBase?.let {
        if (position.costBasisBase.signum() == 0) null else it.safeDivide(position.costBasisBase).multiply(HUNDRED, MC)
    }

    private companion object {
        val MC: MathContext = MathContext.DECIMAL64
        val HUNDRED = BigDecimal(100)
    }
}
