package com.tradedash.application.usecase

import com.tradedash.application.port.inbound.SkipReason
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Side
import com.tradedash.support.FakeFxRates
import com.tradedash.support.InMemoryAccounts
import com.tradedash.support.InMemoryCashTransactions
import com.tradedash.support.InMemoryClosedTrades
import com.tradedash.support.InMemoryCredentials
import com.tradedash.support.InMemoryExecutions
import com.tradedash.support.InMemorySyncRuns
import com.tradedash.support.T0
import com.tradedash.support.credentials
import com.tradedash.support.day
import com.tradedash.support.dec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

class SyncAllAccountsServiceTest {
    private val accounts = InMemoryAccounts()
    private val executions = InMemoryExecutions()
    private val syncRuns = InMemorySyncRuns()
    private val creds = InMemoryCredentials()
    private val ranges = mutableListOf<Pair<AccountId, DateRange?>>()
    private val failFor = mutableSetOf<AccountId>()
    private var gate: CompletableDeferred<Unit>? = null

    private val ibkr = object : BrokerReportPort {
        override val broker = BrokerType.IBKR
        override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
            ranges += account.id to range
            gate?.await()
            if (account.id in failFor) error("IBKR down for ${account.alias}")
            return BrokerReport(
                executions = listOf(
                    BrokerExecution("${account.alias}-1", "SAP", null, AssetClass.STOCK, Side.BUY, dec("1"), dec("100"), dec("0"), "EUR", day(0)),
                ),
                cashTransactions = emptyList(),
            )
        }
    }

    private val t212Synced = mutableListOf<AccountId>()
    private val t212 = object : BrokerReportPort {
        override val broker = BrokerType.TRADING_212
        override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
            t212Synced += account.id
            return BrokerReport(emptyList(), emptyList())
        }
    }

    private fun syncBroker(vararg ports: BrokerReportPort) = SyncBrokerService(
        accounts, ports.toList(), executions, InMemoryCashTransactions(), syncRuns, creds, FakeFxRates(),
        RebuildClosedTradesService(accounts, executions, InMemoryClosedTrades()), Clock.fixed(T0, ZoneOffset.UTC),
        com.tradedash.support.InMemoryPositionMarks(),
    )

    private val ibkrOnly = syncBroker(ibkr)
    private val service = SyncAllAccountsService(accounts, ibkrOnly)

    private suspend fun account(n: Long, broker: BrokerType = BrokerType.IBKR, withCredentials: Boolean = true): AccountId {
        val id = accounts.save(BrokerAccount(AccountId(UUID(0, n)), broker, "acc$n", Currency.EUR, day(n))).id
        if (withCredentials) creds.save(credentials(id))
        return id
    }

    @Test fun `syncs every ready account in order, keeps going after a failure, reports the rest as skipped`() = runTest {
        val a = account(1)
        val t212Account = account(2, BrokerType.TRADING_212)
        val b = account(3)
        val noCreds = account(4, withCredentials = false)
        val expired = account(5).also { creds.save(credentials(it, expiresOn = LocalDate.of(2024, 12, 31))) }
        failFor += a
        val range = DateRange(day(0), day(7))

        val result = service.syncAll(range)

        assertEquals(listOf(a to range, b to range), ranges)
        assertEquals(listOf(SyncStatus.FAILED, SyncStatus.SUCCEEDED), result.runs.map { it.status })
        assertEquals(
            setOf(noCreds to SkipReason.NO_CREDENTIALS, expired to SkipReason.TOKEN_EXPIRED, t212Account to SkipReason.BROKER_NOT_SUPPORTED),
            result.skipped.map { it.accountId to it.reason }.toSet(),
        )
        assertEquals(1, executions.store.size)
    }

    @Test fun `an account that is already syncing is skipped, not failed`() = runTest {
        val a = account(1)
        gate = CompletableDeferred()
        val manual = async { ibkrOnly.sync(SyncBrokerCommand(a)) }
        while (ranges.isEmpty()) yield()

        val result = service.syncAll(null)
        assertEquals(listOf(a to SkipReason.ALREADY_RUNNING), result.skipped.map { it.accountId to it.reason })
        assertEquals(emptyList<Any>(), result.runs)

        gate!!.complete(Unit)
        assertEquals(SyncStatus.SUCCEEDED, manual.await().status)
    }

    @Test fun `different brokers sync in parallel coroutines`() = runTest {
        val ib = account(1)
        val t = account(2, BrokerType.TRADING_212)
        gate = CompletableDeferred()

        val all = async { SyncAllAccountsService(accounts, syncBroker(ibkr, t212)).syncAll(null) }
        while (ranges.isEmpty()) yield()
        while (t212Synced.isEmpty()) yield()
        // Trading 212 finished while IBKR is still blocked: they did not wait for each other.
        assertEquals(listOf(t), t212Synced)

        gate!!.complete(Unit)
        val result = all.await()
        assertEquals(setOf(ib, t), result.runs.map { it.accountId }.toSet())
        assertEquals(emptyList<Any>(), result.skipped)
    }
}
