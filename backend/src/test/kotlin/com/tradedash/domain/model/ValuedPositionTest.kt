package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.support.assertDecimal
import com.tradedash.support.dec
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class ValuedPositionTest {
    private val account = AccountId.random()

    private fun position(direction: PositionDirection, qty: String, avg: String, cost: String, multiplier: String = "1") = OpenPosition(
        account, BrokerType.IBKR, Ticker.of("X"), AssetClass.STOCK, direction, dec(qty), dec(avg), dec(cost), dec(multiplier),
        Instant.EPOCH, 1, Currency.EUR,
    )

    private fun mark(price: String) = PositionMark(account, Ticker.of("X"), dec(price), Currency.EUR, dec(price), Instant.EPOCH)

    @Test fun `long position gains when the mark rises`() {
        val v = ValuedPosition(position(PositionDirection.LONG, "10", "100", "1000"), mark("110"))
        assertDecimal("1100", v.marketValueBase!!)
        assertDecimal("100", v.unrealizedPnlBase!!)
        assertDecimal("10", v.unrealizedPnlPercent!!)
    }

    @Test fun `short position gains when the mark falls`() {
        val v = ValuedPosition(position(PositionDirection.SHORT, "10", "100", "1000"), mark("80"))
        assertDecimal("200", v.unrealizedPnlBase!!)
        assertDecimal("20", v.unrealizedPnlPercent!!)
    }

    @Test fun `options use the contract multiplier`() {
        // 2 contracts bought at 1.50 (x100) = 300; mark 0.75 -> 150, -50 %.
        val v = ValuedPosition(position(PositionDirection.LONG, "2", "1.5", "300", multiplier = "100"), mark("0.75"))
        assertDecimal("150", v.marketValueBase!!)
        assertDecimal("-50", v.unrealizedPnlPercent!!)
    }

    @Test fun `no mark means no valuation`() {
        val v = ValuedPosition(position(PositionDirection.LONG, "10", "100", "1000"), null)
        assertNull(v.marketValueBase)
        assertNull(v.unrealizedPnlBase)
        assertNull(v.unrealizedPnlPercent)
    }
}
