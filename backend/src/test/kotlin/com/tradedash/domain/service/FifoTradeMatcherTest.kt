package com.tradedash.domain.service

import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Side.BUY
import com.tradedash.domain.valueobject.Side.SELL
import com.tradedash.support.assertDecimal
import com.tradedash.support.day
import com.tradedash.support.execution
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration

class FifoTradeMatcherTest {
    private val matcher = FifoTradeMatcher()

    @Test fun `simple long round trip with fees`() {
        val result = matcher.match(listOf(
            execution("b1", BUY, "10", "100", day(0), fee = "1"),
            execution("s1", SELL, "10", "110", day(2), fee = "1"),
        ))
        val trade = result.closedTrades.single()
        assertEquals(PositionDirection.LONG, trade.direction)
        assertDecimal("10", trade.quantity)
        assertDecimal("100", trade.avgEntryPriceBase)
        assertDecimal("110", trade.avgExitPriceBase)
        assertDecimal("2", trade.totalFeesBase)
        assertDecimal("98", trade.realizedPnlBase) // 100 gross - 2 fees
        assertEquals(Duration.ofDays(2), trade.holdingDuration)
        assertTrue(result.openPositions.isEmpty())
    }

    @Test fun `exit consumes lots in FIFO order and leaves remainder open`() {
        val result = matcher.match(listOf(
            execution("b2", BUY, "5", "120", day(1), fee = "1"), // given out of order on purpose
            execution("b1", BUY, "10", "100", day(0), fee = "2"),
            execution("s1", SELL, "12", "130", day(3), fee = "1.2"),
        ))
        val trade = result.closedTrades.single()
        // entry: 10 @100 + 2 @120 = 1240 -> avg 103.333...
        assertDecimal("103.3333333333", trade.avgEntryPriceBase)
        // fees: 2 (all of b1) + 0.4 (2/5 of b2) + 1.2 = 3.6 ; gross = 1560 - 1240 = 320
        assertDecimal("3.6", trade.totalFeesBase)
        assertDecimal("316.4", trade.realizedPnlBase)
        assertEquals(day(0), trade.entryTime)

        val open = result.openPositions.single()
        assertDecimal("3", open.quantity)
        assertDecimal("120", open.avgEntryPriceBase)
        assertDecimal("360.6", open.costBasisBase) // 3*120 + 0.6 remaining fee
        assertEquals(1, open.openLots)
    }

    @Test fun `short trade profits when price falls`() {
        val trade = matcher.match(listOf(
            execution("s1", SELL, "4", "50", day(0)),
            execution("b1", BUY, "4", "45", day(1)),
        )).closedTrades.single()
        assertEquals(PositionDirection.SHORT, trade.direction)
        assertDecimal("20", trade.realizedPnlBase)
    }

    @Test fun `reversal closes long and opens short with remaining quantity`() {
        val result = matcher.match(listOf(
            execution("b1", BUY, "10", "100", day(0)),
            execution("s1", SELL, "15", "105", day(1), fee = "3"),
        ))
        val trade = result.closedTrades.single()
        assertDecimal("10", trade.quantity)
        assertDecimal("48", trade.realizedPnlBase) // 50 gross - 2 (10/15 of fee)
        val open = result.openPositions.single()
        assertEquals(PositionDirection.SHORT, open.direction)
        assertDecimal("5", open.quantity)
        assertDecimal("526", open.costBasisBase) // 5*105 + 1 fee
    }

    @Test fun `each leg uses its own fx rate so fx pnl is realized`() {
        val trade = matcher.match(listOf(
            execution("b1", BUY, "10", "100", day(0), currency = Currency.USD, fx = "0.90"),
            execution("s1", SELL, "10", "100", day(30), currency = Currency.USD, fx = "0.95"),
        )).closedTrades.single()
        assertDecimal("50", trade.realizedPnlBase) // flat in USD, +50 EUR from FX
    }

    @Test fun `contract multiplier is applied`() {
        val trade = matcher.match(listOf(
            execution("b1", BUY, "2", "1.50", day(0), multiplier = "100", ticker = "AAPL 250117C200"),
            execution("s1", SELL, "2", "2.25", day(5), multiplier = "100", ticker = "AAPL 250117C200"),
        )).closedTrades.single()
        assertDecimal("150", trade.realizedPnlBase)
        assertDecimal("1.5", trade.avgEntryPriceBase)
    }

    @Test fun `instruments are matched independently`() {
        val result = matcher.match(listOf(
            execution("a1", BUY, "1", "10", day(0), ticker = "AAA"),
            execution("b1", SELL, "1", "20", day(1), ticker = "BBB"),
        ))
        assertTrue(result.closedTrades.isEmpty())
        assertEquals(listOf("AAA", "BBB"), result.openPositions.map { it.ticker.symbol })
    }

    @Test fun `rejects mixed base currencies for one instrument`() {
        assertThrows<IllegalArgumentException> {
            matcher.match(listOf(
                execution("b1", BUY, "1", "10", day(0)),
                execution("s1", SELL, "1", "10", day(1), currency = Currency.USD, base = Currency.USD),
            ))
        }
    }
}
