package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.TradeFilter
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.service.FifoTradeMatcher
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.support.ACCOUNT
import com.tradedash.support.T0
import com.tradedash.support.assertDecimal
import com.tradedash.support.cash
import com.tradedash.support.day
import com.tradedash.support.execution
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlinx.coroutines.flow.single
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.selectAll

class RepositoriesIntegrationTest : PostgresTestBase() {

    private val accounts get() = koin.get<ExposedBrokerAccountRepository>()
    private val executions get() = koin.get<ExposedExecutionRepository>()
    private val cashTxs get() = koin.get<ExposedCashTransactionRepository>()
    private val closedTrades get() = koin.get<ExposedClosedTradeRepository>()
    private val syncRuns get() = koin.get<ExposedSyncRunRepository>()

    private suspend fun account(id: AccountId = ACCOUNT, alias: String = "Main") =
        accounts.save(BrokerAccount(id, BrokerType.IBKR, alias, Currency.EUR, T0))

    @Test fun `accounts round-trip and upsert alias`() = runBlocking {
        account()
        account(alias = "Renamed")
        val loaded = accounts.findById(ACCOUNT)!!
        assertEquals("Renamed", loaded.alias)
        assertEquals(Currency.EUR, loaded.baseCurrency)
        assertEquals(T0, loaded.createdAt)
        assertEquals(1, accounts.findAll().toList().size)
        assertNull(accounts.findById(AccountId.random()))
    }

    @Test fun `executions insert idempotently and round-trip all fields`() = runBlocking {
        account()
        val usd = execution("e1", Side.BUY, "2.5", "101.123456789", day(0), fee = "0.35",
            currency = Currency.USD, fx = "0.9123", multiplier = "100").copy(isin = "US0378331005")
        val eur = execution("e2", Side.SELL, "1", "50", day(1))

        assertEquals(2, executions.insertIfAbsent(listOf(usd, eur)))
        assertEquals(0, executions.insertIfAbsent(listOf(usd, eur)))
        assertEquals(1, executions.insertIfAbsent(listOf(eur, execution("e3", Side.BUY, "1", "1", day(2)))))

        val loaded = executions.findByAccount(ACCOUNT).toList()
        assertEquals(listOf("e1", "e2", "e3"), loaded.map { it.externalId })
        val e1 = loaded.first()
        assertEquals(Side.BUY, e1.side)
        assertEquals(Currency.USD, e1.currency)
        assertEquals("US0378331005", e1.isin)
        assertDecimal("2.5", e1.quantity)
        assertDecimal("101.123456789", e1.price)
        assertDecimal("0.35", e1.fee)
        assertDecimal("0.9123", e1.fxRateToBase)
        assertDecimal("100", e1.multiplier)
        assertEquals(day(0), e1.executedAt)

        val basePrice = sql {
            ExecutionsTable.selectAll().where { ExecutionsTable.externalId eq "e1" }.single()[ExecutionsTable.price]
        }
        assertDecimal("92.2549296286", basePrice) // 101.123456789 * 0.9123, HALF_EVEN at 10dp
    }

    @Test fun `execution insert batch is atomic`() {
        runBlocking { account() }
        val orphan = execution("x2", Side.BUY, "1", "1", day(0), account = AccountId.random()) // FK violation
        val e = assertThrows<Exception> {
            runBlocking { executions.insertIfAbsent(listOf(execution("x1", Side.BUY, "1", "1", day(0)), orphan)) }
        }
        assertTrue(e.isIntegrityViolation(), "foreign key violation, got $e")
        assertTrue(runBlocking { executions.findByAccount(ACCOUNT).toList() }.isEmpty())
    }

    @Test fun `closed trades are replaced per account and filtered`() = runBlocking {
        account()
        val other = account(AccountId.random(), "Other").id
        val all = listOf(
            execution("b1", Side.BUY, "10", "100", day(0)),
            execution("s1", Side.SELL, "5", "110", day(1)),
            execution("s2", Side.SELL, "5", "90", day(5)),
            execution("m1", Side.BUY, "1", "10", day(0), ticker = "MSFT"),
            execution("m2", Side.SELL, "1", "12", day(3), ticker = "MSFT"),
        )
        val trades = FifoTradeMatcher().match(all).closedTrades
        closedTrades.replaceForAccount(ACCOUNT, trades)
        closedTrades.replaceForAccount(ACCOUNT, trades) // replace, not append
        closedTrades.replaceForAccount(other, emptyList())

        val ids = setOf(ACCOUNT, other)
        val loaded = closedTrades.find(TradeFilter(accountIds = ids)).toList()
        assertEquals(listOf("s1", "m2", "s2"), loaded.map { it.closingExecutionId })
        assertEquals(trades.sortedBy { it.exitTime }.map { it.realizedPnlBase.toPlainString() }, loaded.map { it.realizedPnlBase.toPlainString() })
        assertEquals(java.time.Duration.ofDays(5), loaded.last().holdingDuration)

        assertEquals(listOf("m2"), closedTrades.find(TradeFilter(ids, ticker = Ticker.of("MSFT"))).toList().map { it.closingExecutionId })
        assertEquals(listOf("s1", "m2"), closedTrades.find(TradeFilter(ids, range = DateRange(day(1), day(4)))).toList().map { it.closingExecutionId })
        assertEquals(listOf("m2"), closedTrades.find(TradeFilter(ids, limit = 1, offset = 1)).toList().map { it.closingExecutionId })
        assertTrue(closedTrades.find(TradeFilter(setOf(other))).toList().isEmpty())
    }

    @Test fun `cash transactions insert idempotently and filter by range`() = runBlocking {
        account()
        val txs = listOf(
            cash("d1", CashTransactionType.DEPOSIT, "1000", day(0)),
            cash("div1", CashTransactionType.DIVIDEND, "10", day(3), Currency.USD, fx = "0.9").copy(ticker = Ticker.of("AAPL")),
        )
        assertEquals(2, cashTxs.insertIfAbsent(txs))
        assertEquals(0, cashTxs.insertIfAbsent(txs))

        val inRange = cashTxs.find(setOf(ACCOUNT), DateRange(day(1), day(10))).toList().single()
        assertEquals(CashTransactionType.DIVIDEND, inRange.type)
        assertEquals("AAPL", inRange.ticker?.symbol)
        assertDecimal("9", inRange.amountBase.amount)
        assertEquals(2, cashTxs.find(setOf(ACCOUNT), null).toList().size)
    }

    @Test fun `sync runs upsert and list most recent first`() = runBlocking {
        account()
        val first = syncRuns.save(SyncRun.start(ACCOUNT, BrokerType.IBKR, day(0)))
        syncRuns.save(first.succeed(10, 4, day(0).plusSeconds(5)))
        syncRuns.save(SyncRun.start(ACCOUNT, BrokerType.IBKR, day(1)).let { it.fail("boom", day(1)) })

        val recent = syncRuns.findRecent(ACCOUNT, 10).toList()
        assertEquals(listOf(SyncStatus.FAILED, SyncStatus.SUCCEEDED), recent.map { it.status })
        assertEquals("boom", recent[0].errorMessage)
        assertEquals(4, recent[1].recordsInserted)
        assertEquals(day(0).plusSeconds(5), recent[1].finishedAt)
        assertEquals(1, syncRuns.findRecent(ACCOUNT, 1).toList().size)
    }
}
