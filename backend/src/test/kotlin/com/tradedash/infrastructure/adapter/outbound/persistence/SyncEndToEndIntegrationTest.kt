package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.inbound.DashboardQuery
import com.tradedash.application.port.inbound.GetDashboardMetricsUseCase
import com.tradedash.application.port.inbound.GetOpenPositionsUseCase
import com.tradedash.application.port.inbound.GetTradesUseCase
import com.tradedash.application.port.inbound.RebuildClosedTradesUseCase
import com.tradedash.application.port.inbound.RegisterBrokerAccountCommand
import com.tradedash.application.port.inbound.RegisterBrokerAccountUseCase
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.usecase.SyncBrokerService
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.model.Trading212Fields
import com.tradedash.infrastructure.adapter.outbound.trading212.ScriptedTrading212Http
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212BrokerReportAdapter
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212Client
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212RateLimiter
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport
import com.tradedash.support.FakeBrokerReports
import com.tradedash.support.FakeFxRates
import com.tradedash.support.assertDecimal
import com.tradedash.support.credentials
import com.tradedash.support.day
import com.tradedash.support.dec
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant

/** Full ingestion path: use cases (Koin-wired) + real PostgreSQL repositories, fake broker/FX adapters. */
class SyncEndToEndIntegrationTest : PostgresTestBase() {

    private val register get() = koin.get<RegisterBrokerAccountUseCase>()
    private val rebuild get() = koin.get<RebuildClosedTradesUseCase>()
    private val dashboard get() = koin.get<GetDashboardMetricsUseCase>()
    private val trades get() = koin.get<GetTradesUseCase>()
    private val positions get() = koin.get<GetOpenPositionsUseCase>()
    private val accounts get() = koin.get<ExposedBrokerAccountRepository>()
    private val executions get() = koin.get<ExposedExecutionRepository>()
    private val cashTxs get() = koin.get<ExposedCashTransactionRepository>()
    private val syncRuns get() = koin.get<ExposedSyncRunRepository>()
    private val credentialsRepo get() = koin.get<BrokerCredentialsRepositoryPort>()

    private val broker = FakeBrokerReports(BrokerType.TRADING_212) {
        BrokerReport(
            executions = listOf(
                BrokerExecution("o1", "VUSA", null, AssetClass.ETF, Side.BUY, dec("10"), dec("100"), dec("0"), "USD", day(0)),
                BrokerExecution("o2", "VUSA", null, AssetClass.ETF, Side.SELL, dec("6"), dec("120"), dec("0"), "USD", day(4)),
            ),
            cashTransactions = listOf(
                BrokerCashTransaction("t1", CashTransactionType.DEPOSIT, null, dec("5000"), "EUR", day(0)),
                BrokerCashTransaction("t2", CashTransactionType.DIVIDEND, "VUSA", dec("3.5"), "EUR", day(2)),
            ),
            positionMarks = listOf(com.tradedash.application.port.outbound.BrokerPositionMark("VUSA", dec("130"), "USD", day(5))),
        )
    }

    @Test fun `sync persists everything and queries read it back`() = runBlocking {
        val sync = SyncBrokerService(
            accounts, listOf(broker), executions, cashTxs, syncRuns, credentialsRepo,
            FakeFxRates(mapOf((Currency.USD to Currency.EUR) to dec("0.9"))), rebuild, Clock.systemUTC(),
            koin.get<com.tradedash.application.port.outbound.PositionMarkRepositoryPort>(),
        )
        val account = register.register(RegisterBrokerAccountCommand(BrokerType.TRADING_212, "T212", Currency.EUR))
        credentialsRepo.save(credentials(account.id))

        val first = sync.sync(SyncBrokerCommand(account.id))
        val second = sync.sync(SyncBrokerCommand(account.id))
        assertEquals(SyncStatus.SUCCEEDED, first.status)
        assertEquals(4, first.recordsInserted)
        assertEquals(0, second.recordsInserted)
        assertEquals(2, syncRuns.findRecent(account.id, 10).toList().size)

        val trade = trades.getTrades(TradeFilter()).single()
        assertDecimal("108", trade.realizedPnlBase) // 6 * (120-100) * 0.9

        val valued = positions.getOpenPositions().single()
        val open = valued.position
        assertDecimal("4", open.quantity)
        assertDecimal("360", open.costBasisBase)
        assertDecimal("117", valued.mark!!.markPriceBase) // 130 USD * 0.9
        assertDecimal("468", valued.marketValueBase!!)
        assertDecimal("108", valued.unrealizedPnlBase!!)
        assertDecimal("30", valued.unrealizedPnlPercent!!)

        val metrics = dashboard.getMetrics(DashboardQuery())
        assertDecimal("111.5", metrics.totalPnl)
        assertDecimal("5000", metrics.cashFlows.netContributions)
        assertDecimal("1", metrics.trades.winRate)
    }

    @Test fun `trading 212 adapter end to end, a second sync inserts nothing`() = runBlocking {
        // A clock that jumps ahead on every read, so the client-side rate limits never make the test wait.
        var fakeNow = 0L
        val now = { fakeNow += 3_600_000; fakeNow }
        val http = ScriptedTrading212Http(now, Trading212TestSupport::fixtureResponder)
        val adapter = Trading212BrokerReportAdapter(
            Trading212Client(http, Trading212TestSupport.props(), Trading212RateLimiter(now), nowMillis = now),
        )
        // No FX provider: USD and GBP trades are converted with the rates Trading 212 reports.
        val sync = SyncBrokerService(
            accounts, listOf(adapter), executions, cashTxs, syncRuns, credentialsRepo, FakeFxRates(), rebuild, Clock.systemUTC(),
        )
        val account = register.register(RegisterBrokerAccountCommand(BrokerType.TRADING_212, "T212", Currency.EUR))
        credentialsRepo.save(
            BrokerCredentials(
                account.id,
                mapOf(Trading212Fields.API_KEY to SecretToken("T212-E2E-KEY-0001"), Trading212Fields.API_SECRET to SecretToken("T212-E2E-SECRET-0001")),
                emptyMap(), null, Instant.EPOCH,
            ),
        )

        val first = sync.sync(SyncBrokerCommand(account.id))
        assertEquals(SyncStatus.SUCCEEDED, first.status, first.errorMessage)
        assertEquals(9, first.recordsInserted) // 3 fills (one duplicate in the fixture) + 2 dividends + 4 transactions
        val second = sync.sync(SyncBrokerCommand(account.id))
        assertEquals(SyncStatus.SUCCEEDED, second.status, second.errorMessage)
        assertEquals(9, second.recordsFetched)
        assertEquals(0, second.recordsInserted)

        val trade = trades.getTrades(TradeFilter()).single()
        assertEquals("AAPL", trade.ticker.symbol)
        assertDecimal("4", trade.quantity)
        assertDecimal("6", positions.getOpenPositions().single { it.ticker.symbol == "AAPL" }.quantity)
    }
}
