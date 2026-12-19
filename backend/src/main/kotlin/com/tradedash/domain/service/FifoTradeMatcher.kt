package com.tradedash.domain.service

import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.model.Execution
import com.tradedash.domain.model.OpenPosition
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.FinancialMath
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.domain.valueobject.isPositive
import com.tradedash.domain.valueobject.isZero
import com.tradedash.domain.valueobject.safeDivide
import com.tradedash.domain.valueobject.sumDecimal
import com.tradedash.domain.valueobject.toStorageScale
import java.math.BigDecimal

/**
 * Matches executions into realized round-trips using FIFO lot accounting, per (account, broker, ticker).
 *
 * - Supports long and short positions, partial fills/exits, and reversals (an execution that closes
 *   the whole position and opens a new one in the opposite direction).
 * - Fees are allocated pro-rata by quantity to the portion of each execution that was matched.
 * - Each leg is valued in base currency at its own FX rate, so realized P&L includes FX P&L.
 * - Pure and deterministic: executions with identical timestamps are ordered by externalId.
 */
class FifoTradeMatcher {

    data class Result(val closedTrades: List<ClosedTrade>, val openPositions: List<OpenPosition>)

    fun match(executions: Collection<Execution>): Result {
        val closed = mutableListOf<ClosedTrade>()
        val open = mutableListOf<OpenPosition>()

        executions
            .groupBy { InstrumentKey(it.accountId, it.broker, it.ticker) }
            .values
            .forEach { group ->
                val book = LotBook()
                group.sortedWith(EXECUTION_ORDER).forEach { execution -> book.apply(execution)?.let(closed::add) }
                book.toOpenPosition()?.let(open::add)
            }

        return Result(
            closedTrades = closed.sortedWith(compareBy<ClosedTrade>({ it.exitTime }, { it.closingExecutionId })),
            openPositions = open.sortedWith(compareBy({ it.ticker.symbol }, { it.accountId.value })),
        )
    }

    private data class InstrumentKey(val accountId: AccountId, val broker: BrokerType, val ticker: Ticker)

    private class Lot(val execution: Execution, var remaining: BigDecimal) {
        val direction: PositionDirection = PositionDirection.openedBy(execution.side)

        /** Entry fee attributable to [qty] units of this lot. */
        fun feeFor(qty: BigDecimal): BigDecimal =
            execution.feeBase.multiply(qty, FinancialMath.MC).safeDivide(execution.quantity)

        fun valueFor(qty: BigDecimal): BigDecimal =
            qty.multiply(execution.priceBase, FinancialMath.MC).multiply(execution.multiplier, FinancialMath.MC)
    }

    private class LotBook {
        private val lots = ArrayDeque<Lot>()

        /** Applies an execution; returns the realized trade if it closed (part of) the position. */
        fun apply(execution: Execution): ClosedTrade? {
            val head = lots.firstOrNull()
            if (head != null) {
                require(head.execution.baseCurrency == execution.baseCurrency) {
                    "Mixed base currencies for ${execution.ticker}: ${head.execution.baseCurrency} vs ${execution.baseCurrency}"
                }
                require(head.execution.multiplier.compareTo(execution.multiplier) == 0) {
                    "Mixed contract multipliers for ${execution.ticker}"
                }
            }

            val incoming = PositionDirection.openedBy(execution.side)
            if (head == null || head.direction == incoming) {
                lots.addLast(Lot(execution, execution.quantity))
                return null
            }

            val positionDirection = head.direction
            val entryTime = head.execution.executedAt // FIFO: head is the oldest open lot
            var toClose = execution.quantity
            var matched = BigDecimal.ZERO
            var entryValue = BigDecimal.ZERO
            var entryFees = BigDecimal.ZERO

            while (toClose.isPositive() && lots.isNotEmpty()) {
                val lot = lots.first()
                val qty = lot.remaining.min(toClose)
                entryValue = entryValue.add(lot.valueFor(qty))
                entryFees = entryFees.add(lot.feeFor(qty))
                lot.remaining = lot.remaining.subtract(qty)
                toClose = toClose.subtract(qty)
                matched = matched.add(qty)
                if (lot.remaining.isZero()) lots.removeFirst()
            }

            // Reversal: whatever was not used for closing opens a new lot in the opposite direction.
            if (toClose.isPositive()) lots.addLast(Lot(execution, toClose))

            val exitLot = Lot(execution, matched)
            val exitValue = exitLot.valueFor(matched)
            val exitFees = exitLot.feeFor(matched)
            val grossPnl = when (positionDirection) {
                PositionDirection.LONG -> exitValue.subtract(entryValue)
                PositionDirection.SHORT -> entryValue.subtract(exitValue)
            }
            val totalFees = entryFees.add(exitFees)
            val units = matched.multiply(execution.multiplier, FinancialMath.MC)

            return ClosedTrade(
                accountId = execution.accountId,
                broker = execution.broker,
                ticker = execution.ticker,
                direction = positionDirection,
                quantity = matched.toStorageScale(),
                entryTime = entryTime,
                exitTime = execution.executedAt,
                avgEntryPriceBase = entryValue.safeDivide(units).toStorageScale(),
                avgExitPriceBase = execution.priceBase.toStorageScale(),
                totalFeesBase = totalFees.toStorageScale(),
                realizedPnlBase = grossPnl.subtract(totalFees).toStorageScale(),
                baseCurrency = execution.baseCurrency,
                closingExecutionId = execution.externalId,
            )
        }

        fun toOpenPosition(): OpenPosition? {
            val first = lots.firstOrNull() ?: return null
            val quantity = lots.map { it.remaining }.sumDecimal()
            val value = lots.map { it.valueFor(it.remaining) }.sumDecimal()
            val fees = lots.map { it.feeFor(it.remaining) }.sumDecimal()
            val units = quantity.multiply(first.execution.multiplier, FinancialMath.MC)
            return OpenPosition(
                accountId = first.execution.accountId,
                broker = first.execution.broker,
                ticker = first.execution.ticker,
                assetClass = first.execution.assetClass,
                direction = first.direction,
                quantity = quantity.toStorageScale(),
                avgEntryPriceBase = value.safeDivide(units).toStorageScale(),
                costBasisBase = value.add(fees).toStorageScale(),
                multiplier = first.execution.multiplier,
                openedAt = first.execution.executedAt,
                openLots = lots.size,
                baseCurrency = first.execution.baseCurrency,
            )
        }
    }

    private companion object {
        val EXECUTION_ORDER: Comparator<Execution> = compareBy({ it.executedAt }, { it.externalId })
    }
}
