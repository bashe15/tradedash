package com.tradedash.domain.service

import com.tradedash.domain.valueobject.Currency
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.util.SortedMap

/** All amounts are in [PortfolioMetrics.baseCurrency]. Ratios are fractions (0.55 = 55%). */
data class PortfolioMetrics(
    val baseCurrency: Currency,
    val trades: TradeStatistics,
    val cashFlows: CashFlowSummary,
    /** Realized trade P&L plus P&L-affecting cash flows (dividends, taxes, interest, fees). */
    val totalPnl: BigDecimal,
    val equityCurve: List<EquityPoint>,
    val drawdown: DrawdownStatistics,
    val dailyPnl: SortedMap<LocalDate, BigDecimal>,
    val monthlyPnl: SortedMap<YearMonth, BigDecimal>,
)

data class TradeStatistics(
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val breakevenTrades: Int,
    val winRate: BigDecimal?,
    val grossProfit: BigDecimal,
    /** Absolute (positive) sum of losing trades. */
    val grossLoss: BigDecimal,
    val netRealizedPnl: BigDecimal,
    /** grossProfit / grossLoss; null when there are no losses. */
    val profitFactor: BigDecimal?,
    /** Average P&L per trade. */
    val expectancy: BigDecimal?,
    val averageWin: BigDecimal?,
    /** Negative number. */
    val averageLoss: BigDecimal?,
    val largestWin: BigDecimal?,
    val largestLoss: BigDecimal?,
    val totalFees: BigDecimal,
    val averageHoldingDuration: Duration?,
)

data class CashFlowSummary(
    val dividends: BigDecimal,
    val withholdingTax: BigDecimal,
    val interest: BigDecimal,
    val fees: BigDecimal,
    val deposits: BigDecimal,
    val withdrawals: BigDecimal,
) {
    val netIncome: BigDecimal get() = dividends.add(withholdingTax).add(interest).add(fees)
    val netContributions: BigDecimal get() = deposits.add(withdrawals)
}

data class EquityPoint(
    val date: LocalDate,
    val dailyPnl: BigDecimal,
    val cumulativePnl: BigDecimal,
    val netContributions: BigDecimal,
) {
    val equity: BigDecimal get() = netContributions.add(cumulativePnl)
}

data class DrawdownStatistics(
    /** Largest peak-to-trough decline of cumulative P&L (positive number, 0 if none). */
    val maxDrawdown: BigDecimal,
    /** maxDrawdown relative to account equity at the peak; null if equity at the peak was not positive. */
    val maxDrawdownPct: BigDecimal?,
    val peakDate: LocalDate?,
    val troughDate: LocalDate?,
)
