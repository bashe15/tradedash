package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.application.port.inbound.SkipReason
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Side
import com.tradedash.infrastructure.adapter.inbound.scheduler.BrokerSyncScheduler
import com.tradedash.infrastructure.adapter.outbound.persistence.PostgresTestBase
import com.tradedash.support.day
import com.tradedash.support.dec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.reactive.server.expectBody
import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** REST + scheduler inbound adapters over the real use cases and PostgreSQL, with a fake IBKR report adapter. */
@AutoConfigureWebTestClient(timeout = "30s")
@Import(SyncApiIntegrationTest.FakeIbkr::class)
@TestPropertySource(properties = ["tradedash.ibkr.enabled=false"]) // the fake below replaces the real IBKR adapter
class SyncApiIntegrationTest : PostgresTestBase() {

    @Autowired lateinit var web: WebTestClient
    @Autowired lateinit var scheduler: BrokerSyncScheduler
    @Autowired lateinit var ibkr: RecordingBroker

    @TestConfiguration
    class FakeIbkr {
        @Bean fun recordingIbkr() = RecordingBroker()
    }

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

    @BeforeEach fun reset() {
        ibkr.ranges.clear()
        ibkr.tokens.clear()
        ibkr.gate = null
        ibkr.started = null
    }

    private fun register(broker: String = "IBKR", alias: String = "IBKR main", currency: String = "eur") =
        web.post().uri("/api/accounts").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"brokerType":"$broker","alias":"$alias","baseCurrency":"$currency"}""")
            .exchange()

    private fun registerId(broker: String = "IBKR", withCredentials: Boolean = true): String {
        val id = register(broker).expectStatus().isCreated.expectBody<Map<String, Any>>().returnResult().responseBody!!["id"] as String
        if (withCredentials) putCredentials(id).expectStatus().isOk
        return id
    }

    private fun putCredentials(id: Any, token: String = TOKEN, expiresOn: String = "2099-12-31", queryId: String? = "987654") =
        web.put().uri("/api/accounts/{id}/credentials", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(
                mapOf("token" to token, "queryId" to queryId, "tokenExpiresOn" to expiresOn),
            )
            .exchange()

    private fun storedTokenBytes(id: String): ByteArray = runBlocking {
        db.sql("SELECT token_ciphertext FROM broker_credentials WHERE account_id = :id").bind("id", UUID.fromString(id))
            .map { row -> row.get("token_ciphertext", ByteBuffer::class.java)!!.let { b -> ByteArray(b.remaining()).also(b::get) } }
            .one().awaitSingle()
    }

    @Test fun `register, list and fetch accounts`() {
        register().expectStatus().isCreated
            .expectBody().jsonPath("$.brokerType").isEqualTo("IBKR").jsonPath("$.baseCurrency").isEqualTo("EUR")

        web.get().uri("/api/accounts").exchange().expectStatus().isOk
            .expectBody().jsonPath("$.length()").isEqualTo(1).jsonPath("$[0].alias").isEqualTo("IBKR main")
        web.get().uri("/api/accounts/{id}", UUID.randomUUID()).exchange().expectStatus().isNotFound
    }

    @Test fun `invalid registrations are 400`() {
        register(currency = "EURO").expectStatus().isBadRequest
            .expectBody().jsonPath("$.detail").value<String> { assert(it.contains("currency")) }
        register(alias = " ").expectStatus().isBadRequest
        register(broker = "SCHWAB").expectStatus().isBadRequest
    }

    @Test fun `manual sync stores trades and shows up in the sync history`() {
        val id = registerId()

        web.post().uri("/api/accounts/{id}/sync", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"from":"2025-01-01","to":"2025-01-31"}""")
            .exchange().expectStatus().isOk
            .expectBody()
            .jsonPath("$.status").isEqualTo("SUCCEEDED")
            .jsonPath("$.recordsFetched").isEqualTo(3)
            .jsonPath("$.recordsInserted").isEqualTo(3)
        assertEquals(DateRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z")), ibkr.ranges.single())

        // Without a body the broker's default period is used; nothing new is inserted the second time.
        web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isOk
            .expectBody().jsonPath("$.recordsInserted").isEqualTo(0)
        assertEquals(null, ibkr.ranges.last())

        web.get().uri("/api/accounts/{id}/sync-runs?limit=5", id).exchange().expectStatus().isOk
            .expectBody().jsonPath("$.length()").isEqualTo(2)
            .jsonPath("$[0].recordsInserted").isEqualTo(0)
            .jsonPath("$[1].recordsInserted").isEqualTo(3)
    }

    @Test fun `sync errors map to 4xx`() {
        val id = registerId()
        val t212 = registerId("TRADING_212", withCredentials = false)
        val noCreds = registerId(withCredentials = false)
        web.post().uri("/api/accounts/{id}/sync", noCreds).exchange().expectStatus().isEqualTo(422)
            .expectBody().jsonPath("$.detail").value<String> { assert("No broker credentials" in it) }
        web.post().uri("/api/accounts/{id}/sync", UUID.randomUUID()).exchange().expectStatus().isNotFound
        web.post().uri("/api/accounts/{id}/sync", t212).exchange().expectStatus().isEqualTo(422)
        web.post().uri("/api/accounts/{id}/sync", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"from":"2025-02-01","to":"2025-01-01"}""").exchange().expectStatus().isBadRequest
        web.post().uri("/api/accounts/{id}/sync", id).contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"from":"2025-02-01"}""").exchange().expectStatus().isBadRequest
        web.get().uri("/api/accounts/{id}/sync-runs?limit=0", id).exchange().expectStatus().isBadRequest
    }

    @Test fun `a second sync while one is running is 409`() = runBlocking {
        val id = registerId()
        ibkr.gate = CompletableDeferred()
        ibkr.started = CompletableDeferred()

        val first = async(Dispatchers.IO) {
            web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isOk
                .expectBody().jsonPath("$.status").isEqualTo("SUCCEEDED")
        }
        withTimeout(20_000) { ibkr.started!!.await() }

        web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isEqualTo(409)
        ibkr.gate!!.complete(Unit)
        first.await()
        Unit
    }

    @Test fun `scheduled run syncs every enabled account over the lookback window`() = runBlocking {
        val ibkrAccount = registerId()
        registerId("TRADING_212", withCredentials = false)

        val result = scheduler.runOnce()

        assertEquals(listOf(ibkrAccount), result.runs.map { it.accountId.toString() })
        assertEquals(listOf(SkipReason.BROKER_NOT_SUPPORTED), result.skipped.map { it.reason })
        val range = ibkr.ranges.single()!!
        assertEquals(7L, java.time.Duration.between(range.from, range.toExclusive).toDays())
    }

    private fun count(table: String, accountId: String): Long = runBlocking {
        db.sql("SELECT COUNT(*) AS n FROM $table WHERE account_id = :id").bind("id", UUID.fromString(accountId))
            .map { row -> (row.get("n") as Number).toLong() }.one().awaitSingle()
    }

    @Test fun `POST api-sync syncs every enabled account and stores the data in the database`() {
        val ibkrAccount = registerId()
        val t212 = registerId("TRADING_212", withCredentials = false)

        web.post().uri("/api/sync").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""{"from":"2025-01-01","to":"2025-01-31"}""")
            .exchange().expectStatus().isOk
            .expectBody()
            .jsonPath("$.runs.length()").isEqualTo(1)
            .jsonPath("$.runs[0].accountId").isEqualTo(ibkrAccount)
            .jsonPath("$.runs[0].status").isEqualTo("SUCCEEDED")
            .jsonPath("$.runs[0].recordsInserted").isEqualTo(3)
            .jsonPath("$.skipped[0].accountId").isEqualTo(t212)
            .jsonPath("$.skipped[0].reason").isEqualTo("BROKER_NOT_SUPPORTED")

        assertEquals(2, count("executions", ibkrAccount))
        assertEquals(1, count("cash_transactions", ibkrAccount))
        assertEquals(1, count("closed_trades", ibkrAccount)) // FIFO rebuilt from the buy + sell
        assertEquals(1, count("sync_runs", ibkrAccount))
        assertEquals(0, count("sync_runs", t212))

        // Running it again stores nothing twice.
        web.post().uri("/api/sync").exchange().expectStatus().isOk
            .expectBody().jsonPath("$.runs[0].recordsInserted").isEqualTo(0)
        assertEquals(2, count("executions", ibkrAccount))
        assertEquals(2, count("sync_runs", ibkrAccount))
    }

    @Test fun `credentials are stored encrypted and never returned`() {
        val id = registerId(withCredentials = false)
        web.get().uri("/api/accounts/{id}/credentials", id).exchange().expectStatus().isNotFound

        val body = putCredentials(id).expectStatus().isOk.expectBody(String::class.java).returnResult().responseBody!!
        assert(TOKEN !in body) { body }
        web.get().uri("/api/accounts/{id}/credentials", id).exchange().expectStatus().isOk
            .expectBody()
            .jsonPath("$.tokenHint").isEqualTo("****" + TOKEN.takeLast(4))
            .jsonPath("$.queryId").isEqualTo("987654")
            .jsonPath("$.externalAccountId").doesNotExist()
            .jsonPath("$.tokenExpiresOn").isEqualTo("2099-12-31")
            .jsonPath("$.expired").isEqualTo(false)
            .jsonPath("$.token").doesNotExist()

        val stored = storedTokenBytes(id)
        assert(TOKEN !in String(stored, Charsets.ISO_8859_1)) { "token must not be in the database in plain text" }

        // The sync reads the token from the database.
        web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isOk
        assertEquals(listOf(TOKEN), ibkr.tokens)

        // Replacing it takes effect on the next sync.
        putCredentials(id, token = "SECOND-TOKEN-0000000000").expectStatus().isOk
        web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isOk
        assertEquals("SECOND-TOKEN-0000000000", ibkr.tokens.last())

        web.delete().uri("/api/accounts/{id}/credentials", id).exchange().expectStatus().isNoContent
        web.delete().uri("/api/accounts/{id}/credentials", id).exchange().expectStatus().isNotFound
        web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isEqualTo(422)
    }

    @Test fun `invalid credentials are 400 and an expired token blocks the sync`() {
        val id = registerId(withCredentials = false)
        putCredentials(id, queryId = null).expectStatus().isBadRequest
        putCredentials(id, expiresOn = "2020-01-01").expectStatus().isBadRequest
        putCredentials(id, token = " ").expectStatus().isBadRequest
        putCredentials(UUID.randomUUID()).expectStatus().isNotFound

        putCredentials(id).expectStatus().isOk
        runBlocking {
            db.sql("UPDATE broker_credentials SET token_expires_on = DATE '2020-01-01' WHERE account_id = :id")
                .bind("id", UUID.fromString(id)).fetch().rowsUpdated().awaitSingle()
        }
        web.get().uri("/api/accounts/{id}/credentials", id).exchange().expectBody().jsonPath("$.expired").isEqualTo(true)
        web.post().uri("/api/accounts/{id}/sync", id).exchange().expectStatus().isEqualTo(422)
            .expectBody().jsonPath("$.detail").value<String> { assert("expired on 2020-01-01" in it) }
        web.post().uri("/api/sync").exchange().expectStatus().isOk
            .expectBody().jsonPath("$.skipped[0].reason").isEqualTo("TOKEN_EXPIRED")
        assertEquals(emptyList<String>(), ibkr.tokens)
    }

    companion object {
        const val TOKEN = "FLEX-TOKEN-1234567890-ABCD"
    }
}
