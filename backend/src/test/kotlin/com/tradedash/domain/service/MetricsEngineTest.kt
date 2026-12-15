package com.tradedash.domain.service

import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.support.assertDecimal
import com.tradedash.support.cash
import com.tradedash.support.closedTrade
import com.tradedash.support.day
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class MetricsEngineTest {
    private val engine = MetricsEngine()

    @Test fun `trade statistics`() {
        val stats = engine.tradeStatistics(listOf(
            closedTrade("100", day(1), fees = "2"),
            closedTrade("-50", day(2), fees = "2"),
            closedTrade("200", day(3), fees = "2"),
            closedTrade("0", day(4)),
        ))
        assertEquals(4, stats.totalTrades)
        assertEquals(2, stats.winningTrades)
        assertEquals(1, stats.losingTrades)
        assertEquals(1, stats.breakevenTrades)
        assertDecimal("0.5", stats.winRate)
        assertDecimal("300", stats.grossProfit)
        assertDecimal("50", stats.grossLoss)
        assertDecimal("6", stats.profitFactor)
        assertDecimal("62.5", stats.expectancy)
        assertDecimal("150", stats.averageWin)
        assertDecimal("-50", stats.averageLoss)
        assertDecimal("200", stats.largestWin)
        assertDecimal("-50", stats.largestLoss)
        assertDecimal("6", stats.totalFees)
    }

    @Test fun `empty and loss-free inputs give null ratios`() {
        val empty = engine.tradeStatistics(emptyList())
        assertNull(empty.winRate); assertNull(empty.expectancy); assertNull(empty.profitFactor)
        assertNull(engine.tradeStatistics(listOf(closedTrade("10", day(1)))).profitFactor)
    }

    @Test fun `equity curve, drawdown and aggregations include income but not deposits`() {
        val metrics = engine.compute(
            closedTrades = listOf(
                closedTrade("300", day(1)),
                closedTrade("-400", day(2)),
                closedTrade("150", day(30)),
            ),
            cashTransactions = listOf(
                cash("d1", CashTransactionType.DEPOSIT, "10000", day(0)),
                cash("div", CashTransactionType.DIVIDEND, "20", day(3), Currency.USD, fx = "0.9"),
                cash("wht", CashTransactionType.WITHHOLDING_TAX, "-3", day(3), Currency.USD, fx = "0.9"),
                cash("w1", CashTransactionType.WITHDRAWAL, "-1000", day(31)),
            ),
            baseCurrency = Currency.EUR,
        )
        assertDecimal("65.3", metrics.totalPnl) // 300 - 400 + 150 + 18 - 2.7
        assertDecimal("15.3", metrics.cashFlows.netIncome)
        assertDecimal("9000", metrics.cashFlows.netContributions)

        // Peak pnl 300 on day1 (equity 10300); trough -100 on day2 -> drawdown 400 = 3.883%
        assertDecimal("400", metrics.drawdown.maxDrawdown)
        assertDecimal("0.0388349515", metrics.drawdown.maxDrawdownPct)
        assertEquals(LocalDate.of(2025, 1, 7), metrics.drawdown.peakDate)
        assertEquals(LocalDate.of(2025, 1, 8), metrics.drawdown.troughDate)

        val last = metrics.equityCurve.last()
        assertDecimal("65.3", last.cumulativePnl)
        assertDecimal("9065.3", last.equity)

        assertEquals(listOf(YearMonth.of(2025, 1), YearMonth.of(2025, 2)), metrics.monthlyPnl.keys.toList())
        assertDecimal("-84.7", metrics.monthlyPnl[YearMonth.of(2025, 1)])
        assertDecimal("150", metrics.monthlyPnl[YearMonth.of(2025, 2)])
    }

    @Test fun `daily buckets respect the requested time zone`() {
        // 2025-01-06T23:30Z is already Jan 7 in Europe/Skopje
        val late = java.time.Instant.parse("2025-01-06T23:30:00Z")
        val utc = engine.compute(listOf(closedTrade("1", late)), emptyList(), Currency.EUR)
        val local = engine.compute(listOf(closedTrade("1", late)), emptyList(), Currency.EUR, ZoneId.of("Europe/Skopje"))
        assertEquals(LocalDate.of(2025, 1, 6), utc.dailyPnl.firstKey())
        assertEquals(LocalDate.of(2025, 1, 7), local.dailyPnl.firstKey())
    }
}
