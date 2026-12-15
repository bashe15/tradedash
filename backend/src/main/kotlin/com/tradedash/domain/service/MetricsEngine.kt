package com.tradedash.domain.service

import com.tradedash.domain.model.CashTransaction
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.TradeOutcome
import com.tradedash.domain.valueobject.isPositive
import com.tradedash.domain.valueobject.safeDivide
import com.tradedash.domain.valueobject.sumDecimal
import com.tradedash.domain.valueobject.toStorageScale
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.SortedMap
import java.util.TreeMap

/** Pure calculator for portfolio performance metrics. */
class MetricsEngine {

    fun compute(
        closedTrades: List<ClosedTrade>,
        cashTransactions: List<CashTransaction>,
        baseCurrency: Currency,
        zone: ZoneId = ZoneOffset.UTC,
    ): PortfolioMetrics {
        require(closedTrades.all { it.baseCurrency == baseCurrency }) { "All closed trades must be in base currency $baseCurrency" }
        require(cashTransactions.all { it.baseCurrency == baseCurrency }) { "All cash transactions must be in base currency $baseCurrency" }

        fun Instant.day(): LocalDate = atZone(zone).toLocalDate()

        val dailyPnl = TreeMap<LocalDate, BigDecimal>()
        val dailyContributions = TreeMap<LocalDate, BigDecimal>()
        closedTrades.forEach { dailyPnl.merge(it.exitTime.day(), it.realizedPnlBase) { a, b -> a.add(b) } }
        cashTransactions.forEach { tx ->
            val target = when {
                tx.type.affectsPnl -> dailyPnl
                tx.type.isContribution -> dailyContributions
                else -> return@forEach
            }
            target.merge(tx.settledAt.day(), tx.amountBase.amount) { a, b -> a.add(b) }
        }

        val equityCurve = equityCurve(dailyPnl, dailyContributions)
        val monthlyPnl: SortedMap<YearMonth, BigDecimal> = TreeMap<YearMonth, BigDecimal>().apply {
            dailyPnl.forEach { (day, pnl) -> merge(YearMonth.from(day), pnl) { a, b -> a.add(b) } }
        }

        return PortfolioMetrics(
            baseCurrency = baseCurrency,
            trades = tradeStatistics(closedTrades),
            cashFlows = cashFlowSummary(cashTransactions),
            totalPnl = dailyPnl.values.sumDecimal().toStorageScale(),
            equityCurve = equityCurve,
            drawdown = drawdown(equityCurve),
            dailyPnl = dailyPnl.mapValuesTo(TreeMap()) { it.value.toStorageScale() },
            monthlyPnl = monthlyPnl.mapValuesTo(TreeMap()) { it.value.toStorageScale() },
        )
    }

    fun tradeStatistics(trades: List<ClosedTrade>): TradeStatistics {
        val byOutcome = trades.groupBy { it.outcome }
        val wins = byOutcome[TradeOutcome.WIN].orEmpty().map { it.realizedPnlBase }
        val losses = byOutcome[TradeOutcome.LOSS].orEmpty().map { it.realizedPnlBase }
        val grossProfit = wins.sumDecimal()
        val grossLossSigned = losses.sumDecimal()
        val net = trades.map { it.realizedPnlBase }.sumDecimal()
        val count = trades.size.toBigDecimal()

        return TradeStatistics(
            totalTrades = trades.size,
            winningTrades = wins.size,
            losingTrades = losses.size,
            breakevenTrades = byOutcome[TradeOutcome.BREAKEVEN].orEmpty().size,
            winRate = if (trades.isEmpty()) null else wins.size.toBigDecimal().safeDivide(count).toStorageScale(),
            grossProfit = grossProfit.toStorageScale(),
            grossLoss = grossLossSigned.abs().toStorageScale(),
            netRealizedPnl = net.toStorageScale(),
            profitFactor = if (losses.isEmpty()) null else grossProfit.safeDivide(grossLossSigned.abs()).toStorageScale(),
            expectancy = if (trades.isEmpty()) null else net.safeDivide(count).toStorageScale(),
            averageWin = if (wins.isEmpty()) null else grossProfit.safeDivide(wins.size.toBigDecimal()).toStorageScale(),
            averageLoss = if (losses.isEmpty()) null else grossLossSigned.safeDivide(losses.size.toBigDecimal()).toStorageScale(),
            largestWin = wins.maxOrNull()?.toStorageScale(),
            largestLoss = losses.minOrNull()?.toStorageScale(),
            totalFees = trades.map { it.totalFeesBase }.sumDecimal().toStorageScale(),
            averageHoldingDuration = if (trades.isEmpty()) null
            else Duration.ofSeconds(trades.sumOf { it.holdingDuration.seconds } / trades.size),
        )
    }

    fun cashFlowSummary(transactions: List<CashTransaction>): CashFlowSummary {
        val sums = transactions.groupBy { it.type }.mapValues { (_, txs) -> txs.map { it.amountBase.amount }.sumDecimal() }
        fun sum(type: CashTransactionType) = (sums[type] ?: BigDecimal.ZERO).toStorageScale()
        return CashFlowSummary(
            dividends = sum(CashTransactionType.DIVIDEND),
            withholdingTax = sum(CashTransactionType.WITHHOLDING_TAX),
            interest = sum(CashTransactionType.INTEREST),
            fees = sum(CashTransactionType.FEE),
            deposits = sum(CashTransactionType.DEPOSIT),
            withdrawals = sum(CashTransactionType.WITHDRAWAL),
        )
    }

    private fun equityCurve(
        dailyPnl: SortedMap<LocalDate, BigDecimal>,
        dailyContributions: SortedMap<LocalDate, BigDecimal>,
    ): List<EquityPoint> {
        var cumulativePnl = BigDecimal.ZERO
        var contributions = BigDecimal.ZERO
        return (dailyPnl.keys + dailyContributions.keys).toSortedSet().map { day ->
            val pnl = dailyPnl[day] ?: BigDecimal.ZERO
            cumulativePnl = cumulativePnl.add(pnl)
            contributions = contributions.add(dailyContributions[day] ?: BigDecimal.ZERO)
            EquityPoint(day, pnl.toStorageScale(), cumulativePnl.toStorageScale(), contributions.toStorageScale())
        }
    }

    /** Drawdown is measured on cumulative P&L so deposits/withdrawals don't register as gains/losses. */
    private fun drawdown(curve: List<EquityPoint>): DrawdownStatistics {
        var peakPnl = BigDecimal.ZERO
        var peakEquity = BigDecimal.ZERO
        var peakDate: LocalDate? = null
        var maxDrawdown = BigDecimal.ZERO
        var maxDrawdownPct: BigDecimal? = null
        var ddPeakDate: LocalDate? = null
        var troughDate: LocalDate? = null

        for (point in curve) {
            if (point.cumulativePnl >= peakPnl) {
                peakPnl = point.cumulativePnl
                peakEquity = point.equity
                peakDate = point.date
                continue
            }
            val dd = peakPnl.subtract(point.cumulativePnl)
            if (dd > maxDrawdown) {
                maxDrawdown = dd
                maxDrawdownPct = if (peakEquity.isPositive()) dd.safeDivide(peakEquity).toStorageScale() else null
                ddPeakDate = peakDate
                troughDate = point.date
            }
        }
        return DrawdownStatistics(maxDrawdown.toStorageScale(), maxDrawdownPct, ddPeakDate, troughDate)
    }
}
