package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.BrokerNotConfiguredException
import com.tradedash.application.CredentialsExpiredException
import com.tradedash.application.CredentialsMissingException
import com.tradedash.application.SyncAlreadyRunningException
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerPositionMark
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Side
import com.tradedash.support.ACCOUNT
import com.tradedash.support.FakeBrokerReports
import com.tradedash.support.FakeFxRates
import com.tradedash.support.InMemoryAccounts
import com.tradedash.support.InMemoryCashTransactions
import com.tradedash.support.InMemoryClosedTrades
import com.tradedash.support.InMemoryCredentials
import com.tradedash.support.credentials
import com.tradedash.support.InMemoryExecutions
import com.tradedash.support.InMemoryPositionMarks
import com.tradedash.support.InMemorySyncRuns
import com.tradedash.support.T0
import com.tradedash.support.assertDecimal
import com.tradedash.support.day
import com.tradedash.support.dec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

class SyncBrokerServiceTest {
    private val accounts = InMemoryAccounts()
    private val executions = InMemoryExecutions()
    private val cash = InMemoryCashTransactions()
    private val closedTrades = InMemoryClosedTrades()
    private val syncRuns = InMemorySyncRuns()
    private val fx = FakeFxRates(mapOf((Currency.USD to Currency.EUR) to dec("0.9")))
    private val ibkr = FakeBrokerReports(BrokerType.IBKR) { report() }
    private val clock = Clock.fixed(T0, ZoneOffset.UTC)

    private val creds = InMemoryCredentials()
    private val marks = InMemoryPositionMarks()
    private val service = SyncBrokerService(
        accounts, listOf(ibkr), executions, cash, syncRuns, creds, fx,
        RebuildClosedTradesService(accounts, executions, closedTrades), clock, marks,
    )

    private fun report() = BrokerReport(
        executions = listOf(
            BrokerExecution("e1", "aapl", "US0378331005", AssetClass.STOCK, Side.BUY, dec("10"), dec("100"), dec("1"), "USD", day(0)),
            BrokerExecution("e2", "AAPL", "US0378331005", AssetClass.STOCK, Side.SELL, dec("10"), dec("110"), dec("1"), "USD", day(1)),
            BrokerExecution("e3", "SAP", null, AssetClass.STOCK, Side.BUY, dec("5"), dec("200"), dec("0"), "EUR", day(1)),
        ),
        cashTransactions = listOf(
            BrokerCashTransaction("c1", CashTransactionType.DIVIDEND, "AAPL", dec("5"), "USD", day(2), fxRateToBase = dec("0.95")),
        ),
    )

    private suspend fun givenAccount(broker: BrokerType = BrokerType.IBKR, withCredentials: Boolean = true) =
        accounts.save(BrokerAccount(ACCOUNT, broker, "Main", Currency.EUR, T0)).also {
            if (withCredentials) creds.save(credentials(ACCOUNT))
        }

    @Test fun `sync ingests, converts fx and builds closed trades`() = runTest {
        givenAccount()
        val run = service.sync(SyncBrokerCommand(ACCOUNT))

        assertEquals(SyncStatus.SUCCEEDED, run.status)
        assertEquals(4, run.recordsFetched)
        assertEquals(4, run.recordsInserted)
        assertEquals(3, executions.store.size)

        val aapl = executions.store.values.first { it.externalId == "e1" }
        assertDecimal("0.9", aapl.fxRateToBase)
        assertEquals("AAPL", aapl.ticker.symbol)
        assertDecimal("1", executions.store.values.first { it.externalId == "e3" }.fxRateToBase)
        assertDecimal("0.95", cash.store.values.single().fxRateToBase) // broker-provided rate wins
        assertEquals(2, fx.calls) // one lookup per (currency, day): e1 on day0, e2 on day1

        val trade = closedTrades.store.getValue(ACCOUNT).single()
        assertDecimal("88.2", trade.realizedPnlBase) // (1100-1000)*0.9 - 2*0.9
    }

    @Test fun `marks replace the stored ones only when the broker reports positions`() = runTest {
        givenAccount()
        service.sync(SyncBrokerCommand(ACCOUNT))
        assertTrue(ACCOUNT !in marks.store, "no position data: nothing stored")

        ibkr.report = { report().copy(positionMarks = listOf(BrokerPositionMark("sap", dec("210"), "USD", day(3)))) }
        service.sync(SyncBrokerCommand(ACCOUNT))
        val mark = marks.store.getValue(ACCOUNT).single()
        assertEquals("SAP", mark.ticker.symbol)
        assertDecimal("189", mark.markPriceBase) // 210 USD * 0.9

        ibkr.report = { report() }
        service.sync(SyncBrokerCommand(ACCOUNT))
        assertEquals(1, marks.store.getValue(ACCOUNT).size, "kept when the report has no position data")

        ibkr.report = { report().copy(positionMarks = emptyList()) }
        service.sync(SyncBrokerCommand(ACCOUNT))
        assertEquals(0, marks.store.getValue(ACCOUNT).size, "cleared when the account holds nothing")
    }

    @Test fun `re-running a sync is idempotent`() = runTest {
        givenAccount()
        service.sync(SyncBrokerCommand(ACCOUNT))
        val second = service.sync(SyncBrokerCommand(ACCOUNT))

        assertEquals(SyncStatus.SUCCEEDED, second.status)
        assertEquals(4, second.recordsFetched)
        assertEquals(0, second.recordsInserted)
        assertEquals(3, executions.store.size)
        assertEquals(2, syncRuns.store.size)
    }

    @Test fun `broker failure is recorded as a failed run`() = runTest {
        givenAccount()
        ibkr.report = { error("IBKR 1019: Statement generation in progress") }
        val run = service.sync(SyncBrokerCommand(ACCOUNT))

        assertEquals(SyncStatus.FAILED, run.status)
        assertTrue(run.errorMessage!!.contains("1019"))
        assertEquals(run, syncRuns.store.values.single())
        assertTrue(executions.store.isEmpty())
    }

    @Test fun `invalid broker data fails the run without partial writes`() = runTest {
        givenAccount()
        ibkr.report = {
            BrokerReport(listOf(BrokerExecution("bad", "X", null, AssetClass.STOCK, Side.BUY, dec("-1"), dec("1"), dec("0"), "EUR", day(0))), emptyList())
        }
        val run = service.sync(SyncBrokerCommand(ACCOUNT))
        assertEquals(SyncStatus.FAILED, run.status)
        assertTrue(executions.store.isEmpty())
    }

    @Test fun `unknown account and unconfigured broker are rejected`() = runTest {
        assertThrows<AccountNotFoundException> { service.sync(SyncBrokerCommand(AccountId.random())) }
        givenAccount(BrokerType.TRADING_212)
        assertThrows<BrokerNotConfiguredException> { service.sync(SyncBrokerCommand(ACCOUNT)) }
        assertTrue(syncRuns.store.isEmpty())
    }

    @Test fun `supports only brokers with a configured adapter`() {
        assertTrue(service.supports(BrokerType.IBKR))
        assertFalse(service.supports(BrokerType.TRADING_212))
    }

    @Test fun `a second sync of the same account is rejected while the first runs`() = runTest {
        givenAccount()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        ibkr.report = { started.complete(Unit); release.await(); report() }

        val first = async { service.sync(SyncBrokerCommand(ACCOUNT)) }
        started.await()
        assertThrows<SyncAlreadyRunningException> { service.sync(SyncBrokerCommand(ACCOUNT)) }
        assertEquals(1, syncRuns.store.size, "the rejected attempt must not create a sync run")

        release.complete(Unit)
        assertEquals(SyncStatus.SUCCEEDED, first.await().status)
        // The lock is released afterwards, also after a failure.
        ibkr.report = { error("boom") }
        assertEquals(SyncStatus.FAILED, service.sync(SyncBrokerCommand(ACCOUNT)).status)
        ibkr.report = { report() }
        assertEquals(SyncStatus.SUCCEEDED, service.sync(SyncBrokerCommand(ACCOUNT)).status)
    }

    @Test fun `the token stored for the account is passed to the broker`() = runTest {
        givenAccount()
        creds.save(credentials(ACCOUNT, token = "FROM-THE-DATABASE-42"))
        service.sync(SyncBrokerCommand(ACCOUNT))
        assertEquals(listOf("FROM-THE-DATABASE-42"), ibkr.usedTokens)
    }

    @Test fun `missing or expired credentials stop the sync before it starts`() = runTest {
        givenAccount(withCredentials = false)
        assertThrows<CredentialsMissingException> { service.sync(SyncBrokerCommand(ACCOUNT)) }

        // The clock is at T0 (2025-01-06): a token valid through Jan 6 still works, one that ended Jan 5 doesn't.
        creds.save(credentials(ACCOUNT, expiresOn = LocalDate.of(2025, 1, 6)))
        assertEquals(SyncStatus.SUCCEEDED, service.sync(SyncBrokerCommand(ACCOUNT)).status)
        creds.save(credentials(ACCOUNT, expiresOn = LocalDate.of(2025, 1, 5)))
        val e = assertThrows<CredentialsExpiredException> { service.sync(SyncBrokerCommand(ACCOUNT)) }
        assertEquals(LocalDate.of(2025, 1, 5), e.expiredOn)

        assertEquals(1, syncRuns.store.size, "no run is recorded for a sync that never started")
        assertEquals(1, ibkr.usedTokens.size)
    }
}
