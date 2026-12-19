package com.tradedash.application.usecase

import com.tradedash.application.MixedBaseCurrencyException
import com.tradedash.application.NoBrokerAccountsException
import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.inbound.DashboardQuery
import com.tradedash.application.port.inbound.RegisterBrokerAccountCommand
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.PositionDirection
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.support.InMemoryAccounts
import com.tradedash.support.InMemoryCashTransactions
import com.tradedash.support.InMemoryClosedTrades
import com.tradedash.support.InMemoryExecutions
import com.tradedash.support.T0
import com.tradedash.support.assertDecimal
import com.tradedash.support.cash
import com.tradedash.support.day
import com.tradedash.support.execution
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.ZoneOffset

class QueryServicesTest {
    private val accounts = InMemoryAccounts()
    private val executions = InMemoryExecutions()
    private val cashTxs = InMemoryCashTransactions()
    private val closedTrades = InMemoryClosedTrades()
    private val register = RegisterBrokerAccountService(accounts, Clock.fixed(T0, ZoneOffset.UTC))
    private val rebuild = RebuildClosedTradesService(accounts, executions, closedTrades)
    private val dashboard = GetDashboardMetricsService(accounts, closedTrades, cashTxs)
    private val trades = GetTradesService(accounts, closedTrades)
    private val positions = GetOpenPositionsService(accounts, executions, com.tradedash.support.InMemoryPositionMarks())

    private suspend fun seededAccount() = register.register(RegisterBrokerAccountCommand(BrokerType.IBKR, "  Main ", Currency.EUR)).also { acc ->
        executions.insertIfAbsent(listOf(
            execution("b1", Side.BUY, "10", "100", day(0), account = acc.id),
            execution("s1", Side.SELL, "4", "110", day(1), account = acc.id),
            execution("s2", Side.SELL, "4", "90", day(10), account = acc.id),
            execution("m1", Side.BUY, "3", "50", day(2), ticker = "MSFT", account = acc.id),
        ))
        cashTxs.insertIfAbsent(listOf(cash("div", CashTransactionType.DIVIDEND, "7", day(3)).copy(accountId = acc.id)))
        rebuild.rebuild(acc.id)
    }

    @Test fun `register trims alias`() = runTest {
        assertEquals("Main", seededAccount().alias)
    }

    @Test fun `dashboard aggregates trades and income`() = runTest {
        seededAccount()
        val m = dashboard.getMetrics(DashboardQuery())
        assertEquals(2, m.trades.totalTrades)
        assertDecimal("0", m.trades.netRealizedPnl) // +40 then -40
        assertDecimal("7", m.totalPnl)
        assertDecimal("40", m.drawdown.maxDrawdown) // peak 47 (after dividend) -> 7

        val firstWeek = dashboard.getMetrics(DashboardQuery(range = DateRange(day(0), day(5))))
        assertEquals(1, firstWeek.trades.totalTrades)
        assertDecimal("47", firstWeek.totalPnl)
    }

    @Test fun `dashboard rejects empty or mixed currency selections`() = runTest {
        assertThrows<NoBrokerAccountsException> { dashboard.getMetrics(DashboardQuery()) }
        register.register(RegisterBrokerAccountCommand(BrokerType.IBKR, "EUR acc", Currency.EUR))
        register.register(RegisterBrokerAccountCommand(BrokerType.TRADING_212, "USD acc", Currency.USD))
        assertThrows<MixedBaseCurrencyException> { dashboard.getMetrics(DashboardQuery()) }
    }

    @Test fun `trades can be filtered and paged`() = runTest {
        seededAccount()
        assertEquals(2, trades.getTrades(TradeFilter()).size)
        assertEquals(listOf("s2"), trades.getTrades(TradeFilter(offset = 1, limit = 5)).map { it.closingExecutionId })
        assertEquals(0, trades.getTrades(TradeFilter(ticker = Ticker.of("MSFT"))).size)
    }

    @Test fun `open positions are the remaining lots`() = runTest {
        seededAccount()
        val open = positions.getOpenPositions().map { it.position }.associateBy { it.ticker.symbol }
        assertDecimal("2", open.getValue("AAPL").quantity)
        assertEquals(PositionDirection.LONG, open.getValue("AAPL").direction)
        assertDecimal("150", open.getValue("MSFT").costBasisBase)
    }

    @Test fun `rebuild is repeatable`() = runTest {
        val acc = seededAccount()
        val again = rebuild.rebuild(acc.id)
        assertEquals(4, again.executionsProcessed)
        assertEquals(2, again.closedTrades)
        assertEquals(2, again.openPositions)
        assertEquals(2, closedTrades.store.getValue(acc.id).size)
    }
}
