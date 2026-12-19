@file:UseSerializers(UuidSerializer::class, InstantSerializer::class, LocalDateSerializer::class)

package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.model.ValuedPosition
import com.tradedash.domain.service.PortfolioMetrics
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.TradeOutcome
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Money and quantities go out as decimal strings ("123.45") so no precision is lost in JSON numbers. */
private fun BigDecimal.str(): String = stripTrailingZeros().toPlainString()
private fun BigDecimal?.strOrNull(): String? = this?.str()

@Serializable
data class ClosedTradeResponse(
    /** The closing execution's broker id; unique per account. */
    val id: String,
    val accountId: UUID,
    val broker: BrokerType,
    val ticker: String,
    val direction: PositionDirection,
    val quantity: String,
    val entryTime: Instant,
    val exitTime: Instant,
    val holdingSeconds: Long,
    val avgEntryPrice: String,
    val avgExitPrice: String,
    val fees: String,
    val realizedPnl: String,
    val outcome: TradeOutcome,
    val currency: String,
) {
    companion object {
        fun of(t: ClosedTrade) = ClosedTradeResponse(
            t.closingExecutionId, t.accountId.value, t.broker, t.ticker.symbol, t.direction, t.quantity.str(),
            t.entryTime, t.exitTime, t.holdingDuration.seconds, t.avgEntryPriceBase.str(), t.avgExitPriceBase.str(),
            t.totalFeesBase.str(), t.realizedPnlBase.str(), t.outcome, t.baseCurrency.code,
        )
    }
}

@Serializable
data class OpenPositionResponse(
    val accountId: UUID,
    val broker: BrokerType,
    val ticker: String,
    val assetClass: AssetClass,
    val direction: PositionDirection,
    val quantity: String,
    val avgEntryPrice: String,
    val costBasis: String,
    val multiplier: String,
    val openedAt: Instant,
    val openLots: Int,
    val currency: String,
    /** Broker mark price per unit in the base [currency], from the last sync; null when the broker reported none. */
    val markPrice: String?,
    /** The same mark in the instrument's own currency. */
    val markPriceLocal: String?,
    val markCurrency: String?,
    val markedAt: Instant?,
    /** quantity × multiplier × markPrice. */
    val marketValue: String?,
    val unrealizedPnl: String?,
    /** Unrealized P/L as a percentage of the cost basis, e.g. "12.5". */
    val unrealizedPnlPercent: String?,
) {
    companion object {
        fun of(v: ValuedPosition): OpenPositionResponse {
            val p = v.position
            return OpenPositionResponse(
                p.accountId.value, p.broker, p.ticker.symbol, p.assetClass, p.direction, p.quantity.str(), p.avgEntryPriceBase.str(),
                p.costBasisBase.str(), p.multiplier.str(), p.openedAt, p.openLots, p.baseCurrency.code,
                markPrice = v.mark?.markPriceBase?.money(),
                markPriceLocal = v.mark?.markPrice.strOrNull(),
                markCurrency = v.mark?.currency?.code,
                markedAt = v.mark?.markedAt,
                marketValue = v.marketValueBase?.money(),
                unrealizedPnl = v.unrealizedPnlBase?.money(),
                unrealizedPnlPercent = v.unrealizedPnlPercent?.setScale(2, RoundingMode.HALF_UP)?.str(),
            )
        }

        private fun BigDecimal.money(): String = setScale(4, RoundingMode.HALF_UP).str()
    }
}

@Serializable
data class DashboardResponse(
    val currency: String,
    val totalPnl: String,
    val trades: TradeStatsResponse,
    val cashFlows: CashFlowsResponse,
    val drawdown: DrawdownResponse,
    val equityCurve: List<EquityPointResponse>,
    val dailyPnl: List<PeriodPnlResponse>,
    val monthlyPnl: List<PeriodPnlResponse>,
) {
    companion object {
        fun of(m: PortfolioMetrics): DashboardResponse {
            val t = m.trades
            val c = m.cashFlows
            val d = m.drawdown
            return DashboardResponse(
                currency = m.baseCurrency.code,
                totalPnl = m.totalPnl.str(),
                trades = TradeStatsResponse(
                    t.totalTrades, t.winningTrades, t.losingTrades, t.breakevenTrades, t.winRate.strOrNull(),
                    t.grossProfit.str(), t.grossLoss.str(), t.netRealizedPnl.str(), t.profitFactor.strOrNull(),
                    t.expectancy.strOrNull(), t.averageWin.strOrNull(), t.averageLoss.strOrNull(),
                    t.largestWin.strOrNull(), t.largestLoss.strOrNull(), t.totalFees.str(),
                    t.averageHoldingDuration?.seconds,
                ),
                cashFlows = CashFlowsResponse(
                    c.dividends.str(), c.withholdingTax.str(), c.interest.str(), c.fees.str(), c.deposits.str(),
                    c.withdrawals.str(), c.netIncome.str(), c.netContributions.str(),
                ),
                drawdown = DrawdownResponse(d.maxDrawdown.str(), d.maxDrawdownPct.strOrNull(), d.peakDate, d.troughDate),
                equityCurve = m.equityCurve.map {
                    EquityPointResponse(it.date, it.dailyPnl.str(), it.cumulativePnl.str(), it.netContributions.str(), it.equity.str())
                },
                dailyPnl = m.dailyPnl.map { (day, pnl) -> PeriodPnlResponse(day.toString(), pnl.str()) },
                monthlyPnl = m.monthlyPnl.map { (month, pnl) -> PeriodPnlResponse(month.toString(), pnl.str()) },
            )
        }
    }
}

@Serializable
data class TradeStatsResponse(
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val breakevenTrades: Int,
    val winRate: String?,
    val grossProfit: String,
    val grossLoss: String,
    val netRealizedPnl: String,
    val profitFactor: String?,
    val expectancy: String?,
    val averageWin: String?,
    val averageLoss: String?,
    val largestWin: String?,
    val largestLoss: String?,
    val totalFees: String,
    val averageHoldingSeconds: Long?,
)

@Serializable
data class CashFlowsResponse(
    val dividends: String,
    val withholdingTax: String,
    val interest: String,
    val fees: String,
    val deposits: String,
    val withdrawals: String,
    val netIncome: String,
    val netContributions: String,
)

@Serializable
data class DrawdownResponse(
    val maxDrawdown: String,
    val maxDrawdownPct: String?,
    val peakDate: LocalDate?,
    val troughDate: LocalDate?,
)

@Serializable
data class EquityPointResponse(
    val date: LocalDate,
    val dailyPnl: String,
    val cumulativePnl: String,
    val netContributions: String,
    val equity: String,
)

/** [period] is a day ("2026-12-15") or a month ("2026-12"). */
@Serializable
data class PeriodPnlResponse(val period: String, val pnl: String)
