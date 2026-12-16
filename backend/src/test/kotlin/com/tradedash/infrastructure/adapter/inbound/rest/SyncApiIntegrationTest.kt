package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.SkipReason
import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Side
import com.tradedash.infrastructure.adapter.inbound.scheduler.BrokerSyncScheduler
import com.tradedash.infrastructure.adapter.outbound.persistence.BrokerCredentialsTable
import com.tradedash.infrastructure.adapter.outbound.persistence.PostgresTestBase
import com.tradedash.support.ApiClient
import com.tradedash.support.apiTest
import com.tradedash.support.bean
import com.tradedash.support.day
import com.tradedash.support.dec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** REST + scheduler inbound adapters over the real use cases and PostgreSQL, with a fake IBKR report adapter. */
class SyncApiIntegrationTest : PostgresTestBase() {

    class RecordingBroker : BrokerReportPort {
        override val broker = BrokerType.IBKR
        val ranges: MutableList<DateRange?> = CopyOnWriteArrayList()
        val tokens: MutableList<String> = CopyOnWriteArrayList()
        @Volatile var gate: CompletableDeferred<Unit>? = null
        @Volatile var started: CompletableDeferred<Unit>? = null

        override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
            ranges += range
            tokens += credentials.token.value
            started?.complete(Unit)
            gate?.await()
            return BrokerReport(
                executions = listOf(
                    BrokerExecution("x1", "SAP", null, AssetClass.STOCK, Side.BUY, dec("10"), dec("100"), dec("1"), "EUR", day(0)),
                    BrokerExecution("x2", "SAP", null, AssetClass.STOCK, Side.SELL, dec("10"), dec("110"), dec("1"), "EUR", day(1)),
                ),
                cashTransactions = listOf(
                    BrokerCashTransaction("d1", CashTransactionType.DIVIDEND, "SAP", dec("2.2"), "EUR", day(2)),
                ),
            )
        }
    }

    private val ibkr = RecordingBroker()
    private lateinit var scheduler: BrokerSyncScheduler

    private fun api(block: suspend ApiClient.() -> Unit) =
        apiTest(brokers = listOf(module { single<BrokerReportPort> { ibkr } }), onStart = { scheduler = bean() }, block = block)

    private suspend fun ApiClient.register(broker: String = "IBKR", alias: String = "IBKR main", currency: String = "eur") =
        post("/api/accounts", """{"brokerType":"$broker","alias":"$alias","baseCurrency":"$currency"}""")

    private suspend fun ApiClient.registerId(broker: String = "IBKR", withCredentials: Boolean = true): String {
        val id = register(broker).expect(201).str("id")!!
        if (withCredentials) putCredentials(id).expect(200)
        return id
    }

    private suspend fun ApiClient.putCredentials(id: Any, token: String = TOKEN, expiresOn: String = "2099-12-31", queryId: String? = "987654") =
        put("/api/accounts/$id/credentials", """{"token":"$token","queryId":${queryId?.let { "\"$it\"" }},"tokenExpiresOn":"$expiresOn"}""")

    private fun storedTokenBytes(id: String): ByteArray = sql {
        BrokerCredentialsTable.selectAll().where { BrokerCredentialsTable.accountId eq UUID.fromString(id) }
            .single()[BrokerCredentialsTable.tokenCiphertext]
    }

    private fun count(table: org.jetbrains.exposed.v1.core.Table, accountId: String): Long = sql {
        val column = table.columns.single { it.name == "account_id" }
        @Suppress("UNCHECKED_CAST")
        val accountColumn = column as org.jetbrains.exposed.v1.core.Column<UUID>
        table.selectAll().where { accountColumn eq UUID.fromString(accountId) }.count()
    }

    @Test fun `register, list and fetch accounts`() = api {
        val created = register().expect(201)
        assertEquals("IBKR", created.str("brokerType"))
        assertEquals("EUR", created.str("baseCurrency"))

        val list = get("/api/accounts").expect(200)
        assertEquals(1, list.size())
        assertEquals("IBKR main", list.str("[0].alias"))
        get("/api/accounts/${UUID.randomUUID()}").expect(404)
        get("/api/accounts/not-a-uuid").expect(400)
    }

    @Test fun `invalid registrations are 400 problem responses`() = api {
        val problem = register(currency = "EURO").expect(400)
        assertTrue(problem.str("detail")!!.contains("currency"), problem.body)
        assertEquals("application/problem+json", problem.contentType?.substringBefore(';'))
        assertEquals(400, problem.int("status"))
        assertEquals("/api/accounts", problem.str("instance"))
        register(alias = " ").expect(400)
        register(broker = "SCHWAB").expect(400)
        post("/api/accounts", "{not json").expect(400)
    }

    @Test fun `manual sync stores trades and shows up in the sync history`() = api {
        val id = registerId()

        val run = post("/api/accounts/$id/sync", """{"from":"2025-01-01","to":"2025-01-31"}""").expect(200)
        assertEquals("SUCCEEDED", run.str("status"))
        assertEquals(3, run.int("recordsFetched"))
        assertEquals(3, run.int("recordsInserted"))
        assertEquals(DateRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z")), ibkr.ranges.single())

        // Without a body the broker's default period is used; nothing new is inserted the second time.
        assertEquals(0, post("/api/accounts/$id/sync").expect(200).int("recordsInserted"))
        assertEquals(null, ibkr.ranges.last())

        val history = get("/api/accounts/$id/sync-runs?limit=5").expect(200)
        assertEquals(2, history.size())
        assertEquals(0, history.int("[0].recordsInserted"))
        assertEquals(3, history.int("[1].recordsInserted"))
    }

    @Test fun `trades, positions and dashboard read the synced data`() = api {
        get("/api/dashboard").expect(422) // no accounts yet
        val id = registerId()
        post("/api/accounts/$id/sync").expect(200)

        val trades = get("/api/trades?accountId=$id").expect(200)
        assertEquals(1, trades.size())
        assertEquals("SAP", trades.str("[0].ticker"))
        assertEquals("LONG", trades.str("[0].direction"))
        assertEquals("EUR", trades.str("[0].currency"))
        assertEquals("WIN", trades.str("[0].outcome"))
        assertEquals(0, get("/api/trades?ticker=AAPL").expect(200).size())
        assertEquals(0, get("/api/trades?from=2099-01-01").expect(200).size())

        assertEquals(0, get("/api/positions").expect(200).size())

        val dashboard = get("/api/dashboard?accountId=$id&zone=Europe/Berlin").expect(200)
        assertEquals("EUR", dashboard.str("currency"))
        assertEquals(1, dashboard.int("trades.totalTrades"))
        assertEquals(1, dashboard.int("trades.winningTrades"))
        assertEquals(dec("2.2"), dec(dashboard.str("cashFlows.dividends")!!))
        assertTrue(dashboard.size("equityCurve") > 0, dashboard.body)

        get("/api/trades?accountId=nope").expect(400)
        get("/api/trades?from=2025-13-01").expect(400)
        get("/api/trades?from=2025-02-01&to=2025-01-01").expect(400)
        get("/api/dashboard?zone=Mars/Base").expect(400)
        get("/api/positions?accountId=${UUID.randomUUID()}").expect(404)
    }

    @Test fun `sync errors map to 4xx`() = api {
        val id = registerId()
        val t212 = registerId("TRADING_212", withCredentials = false)
        val noCreds = registerId(withCredentials = false)
        assertTrue("No broker credentials" in post("/api/accounts/$noCreds/sync").expect(422).str("detail")!!)
        post("/api/accounts/${UUID.randomUUID()}/sync").expect(404)
        post("/api/accounts/$t212/sync").expect(422)
        post("/api/accounts/$id/sync", """{"from":"2025-02-01","to":"2025-01-01"}""").expect(400)
        post("/api/accounts/$id/sync", """{"from":"2025-02-01"}""").expect(400)
        post("/api/accounts/$id/sync", """{"from":"yesterday","to":"2025-01-01"}""").expect(400)
        get("/api/accounts/$id/sync-runs?limit=0").expect(400)
        get("/api/accounts/$id/sync-runs?limit=abc").expect(400)
    }

    @Test fun `a second sync while one is running is 409`() = api {
        val id = registerId()
        ibkr.gate = CompletableDeferred()
        ibkr.started = CompletableDeferred()

        coroutineScope {
            val first = async { post("/api/accounts/$id/sync") }
            ibkr.started!!.await()
            post("/api/accounts/$id/sync").expect(409)
            ibkr.gate!!.complete(Unit)
            assertEquals("SUCCEEDED", first.await().expect(200).str("status"))
        }
    }

    @Test fun `scheduled run syncs every enabled account over the lookback window`() = api {
        val ibkrAccount = registerId()
        registerId("TRADING_212", withCredentials = false)

        val result = scheduler.runOnce()

        assertEquals(listOf(ibkrAccount), result.runs.map { it.accountId.toString() })
        assertEquals(listOf(SkipReason.BROKER_NOT_SUPPORTED), result.skipped.map { it.reason })
        val range = ibkr.ranges.single()!!
        assertEquals(7L, java.time.Duration.between(range.from, range.toExclusive).toDays())
    }

    @Test fun `POST api-sync syncs every enabled account and stores the data in the database`() = api {
        val ibkrAccount = registerId()
        val t212 = registerId("TRADING_212", withCredentials = false)

        val all = post("/api/sync", """{"from":"2025-01-01","to":"2025-01-31"}""").expect(200)
        assertEquals(1, all.size("runs"))
        assertEquals(ibkrAccount, all.str("runs[0].accountId"))
        assertEquals("SUCCEEDED", all.str("runs[0].status"))
        assertEquals(3, all.int("runs[0].recordsInserted"))
        assertEquals(t212, all.str("skipped[0].accountId"))
        assertEquals("BROKER_NOT_SUPPORTED", all.str("skipped[0].reason"))

        assertEquals(2, count(com.tradedash.infrastructure.adapter.outbound.persistence.ExecutionsTable, ibkrAccount))
        assertEquals(1, count(com.tradedash.infrastructure.adapter.outbound.persistence.CashTransactionsTable, ibkrAccount))
        assertEquals(1, count(com.tradedash.infrastructure.adapter.outbound.persistence.ClosedTradesTable, ibkrAccount)) // FIFO rebuilt
        assertEquals(1, count(com.tradedash.infrastructure.adapter.outbound.persistence.SyncRunsTable, ibkrAccount))
        assertEquals(0, count(com.tradedash.infrastructure.adapter.outbound.persistence.SyncRunsTable, t212))

        // Running it again stores nothing twice.
        assertEquals(0, post("/api/sync").expect(200).int("runs[0].recordsInserted"))
        assertEquals(2, count(com.tradedash.infrastructure.adapter.outbound.persistence.ExecutionsTable, ibkrAccount))
        assertEquals(2, count(com.tradedash.infrastructure.adapter.outbound.persistence.SyncRunsTable, ibkrAccount))
    }

    @Test fun `credentials are stored encrypted and never returned`() = api {
        val id = registerId(withCredentials = false)
        get("/api/accounts/$id/credentials").expect(404)

        val saved = putCredentials(id).expect(200)
        assertTrue(TOKEN !in saved.body, saved.body)
        val status = get("/api/accounts/$id/credentials").expect(200)
        assertEquals("****" + TOKEN.takeLast(4), status.str("tokenHint"))
        assertEquals("987654", status.str("queryId"))
        assertEquals("2099-12-31", status.str("tokenExpiresOn"))
        assertEquals(false, status.bool("expired"))
        assertEquals(null, status.at("token"))
        assertEquals(null, status.at("externalAccountId"))

        val stored = storedTokenBytes(id)
        assertTrue(TOKEN !in String(stored, Charsets.ISO_8859_1), "token must not be in the database in plain text")

        // The sync reads the token from the database.
        post("/api/accounts/$id/sync").expect(200)
        assertEquals(listOf(TOKEN), ibkr.tokens.toList())

        // Replacing it takes effect on the next sync.
        putCredentials(id, token = "SECOND-TOKEN-0000000000").expect(200)
        post("/api/accounts/$id/sync").expect(200)
        assertEquals("SECOND-TOKEN-0000000000", ibkr.tokens.last())

        delete("/api/accounts/$id/credentials").expect(204)
        delete("/api/accounts/$id/credentials").expect(404)
        post("/api/accounts/$id/sync").expect(422)
    }

    @Test fun `invalid credentials are 400 and an expired token blocks the sync`() = api {
        val id = registerId(withCredentials = false)
        putCredentials(id, queryId = null).expect(400)
        putCredentials(id, expiresOn = "2020-01-01").expect(400)
        putCredentials(id, token = " ").expect(400)
        putCredentials(UUID.randomUUID()).expect(404)

        putCredentials(id).expect(200)
        sql {
            BrokerCredentialsTable.update({ BrokerCredentialsTable.accountId eq UUID.fromString(id) }) {
                it[tokenExpiresOn] = LocalDate.of(2020, 1, 1)
            }
        }
        assertEquals(true, get("/api/accounts/$id/credentials").bool("expired"))
        assertTrue("expired on 2020-01-01" in post("/api/accounts/$id/sync").expect(422).str("detail")!!)
        assertEquals("TOKEN_EXPIRED", post("/api/sync").expect(200).str("skipped[0].reason"))
        assertEquals(emptyList<String>(), ibkr.tokens.toList())
    }

    companion object {
        const val TOKEN = "FLEX-TOKEN-1234567890-ABCD"
    }
}
