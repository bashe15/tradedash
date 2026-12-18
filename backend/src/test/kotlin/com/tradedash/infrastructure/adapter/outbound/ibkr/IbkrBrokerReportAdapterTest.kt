package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.TOKEN
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.accepted
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.failure
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.props
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class IbkrBrokerReportAdapterTest {
    private val account = BrokerAccount(AccountId.random(), BrokerType.IBKR, "IBKR", Currency.EUR, Instant.EPOCH)
    private val statementXml = fixture("activity-statement.xml")

    private val creds = BrokerCredentials(account.id, mapOf("token" to SecretToken(TOKEN)), mapOf("queryId" to "987654"), LocalDate.of(2099, 1, 1), Instant.EPOCH)

    /** "Now" for the adapter: 2025-07-01, so ranges ending before 2025-06-30 are complete. */
    private var clock: Clock = Clock.fixed(Instant.parse("2025-07-01T12:00:00Z"), ZoneOffset.UTC)

    private fun TestScope.adapter(xml: String = statementXml): Pair<IbkrBrokerReportAdapter, ScriptedFlexHttp> {
        val now = { testScheduler.currentTime }
        val props = props(timezone = "UTC")
        val http = ScriptedFlexHttp(now) { endpoint, _ -> if (endpoint == "SendRequest") accepted() else xml }
        val client = IbkrFlexClient(http, props, IbkrRateLimiter(nowMillis = now))
        return IbkrBrokerReportAdapter(client, IbkrFlexStatementParser(), IbkrActivityMapper(props.zone), props, clock) to http
    }

    @Test fun `fetches and maps a full report`() = runTest {
        val (adapter, _) = adapter()
        val report = adapter.fetchReport(account, creds, null)
        assertEquals(4, report.executions.size)
        assertEquals(7, report.cashTransactions.size)
    }

    @Test fun `long ranges are split into 365-day windows and merged without duplicates`() = runTest {
        val (adapter, http) = adapter()
        val range = DateRange(Instant.parse("2024-01-01T00:00:00Z"), Instant.parse("2025-06-01T00:00:00Z"))
        val report = adapter.fetchReport(account, creds, range)

        val sends = http.calls.filter { it.endpoint == "SendRequest" }.map { it.params["fd"] to it.params["td"] }
        assertEquals(listOf("20240101" to "20241230", "20241231" to "20250531"), sends)
        assertEquals(4, report.executions.size) // same fixture returned twice, deduplicated
    }

    @Test fun `records outside the requested range are dropped`() = runTest {
        val (adapter, _) = adapter()
        val range = DateRange(Instant.parse("2025-01-07T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z"))
        val report = adapter.fetchReport(account, creds, range)
        assertTrue(report.executions.none { it.executedAt.isBefore(range.from) })
        assertEquals(3, report.executions.size) // the Jan 6 buy is excluded
        assertTrue(report.cashTransactions.none { it.externalId in setOf("5003", "5005", "5006") })
    }

    @Test fun `a Flex query covering several IBKR accounts is rejected`() = runTest {
        val second = statementXml.replace("</FlexStatements>",
            """<FlexStatement accountId="U0000002"><Trades/><CashTransactions/></FlexStatement></FlexStatements>""")
        val (adapter, _) = adapter(second)
        val e = runCatching { adapter.fetchReport(account, creds, null) }.exceptionOrNull()
        assertTrue(e is IbkrFlexException && "limit it to one account" in e.message!!, e.toString())
    }

    @Test fun `the token and query id come from the stored credentials`() = runTest {
        val (adapter, http) = adapter()
        adapter.fetchReport(account, creds.copy(secrets = mapOf("token" to SecretToken("TOKEN-FROM-DB-0042")), settings = mapOf("queryId" to "555")), null)
        val send = http.calls.first { it.endpoint == "SendRequest" }.params
        assertEquals("TOKEN-FROM-DB-0042", send["t"])
        assertEquals("555", send["q"])
    }

    @Test fun `date windows`() {
        val utc = ZoneOffset.UTC
        assertEquals(listOf(LocalDate.of(2025, 1, 1) to LocalDate.of(2025, 1, 31)),
            IbkrBrokerReportAdapter.dateWindows(DateRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z")), utc, FAR_FUTURE))
        assertEquals(3, IbkrBrokerReportAdapter.dateWindows(DateRange(Instant.parse("2022-01-01T00:00:00Z"), Instant.parse("2024-12-01T00:00:00Z")), utc, FAR_FUTURE).size)
    }

    @Test fun `requests end on the last completed day, never today`() = runTest {
        clock = Clock.fixed(Instant.parse("2025-06-10T15:00:00Z"), ZoneOffset.UTC)
        val (adapter, http) = adapter()
        adapter.fetchReport(account, creds, DateRange(Instant.parse("2025-06-01T00:00:00Z"), Instant.parse("2025-06-12T00:00:00Z")))
        val send = http.calls.single { it.endpoint == "SendRequest" }.params
        assertEquals("20250601" to "20250609", send["fd"] to send["td"])
    }

    @Test fun `a period with no completed day makes no IBKR call`() = runTest {
        clock = Clock.fixed(Instant.parse("2025-06-10T15:00:00Z"), ZoneOffset.UTC)
        val (adapter, http) = adapter()
        val report = adapter.fetchReport(account, creds, DateRange(Instant.parse("2025-06-10T00:00:00Z"), Instant.parse("2025-06-10T15:00:00Z")))
        assertEquals(0, report.executions.size)
        assertEquals(emptyList<Any>(), http.calls)
    }

    @Test fun `error 1003 names the period and what to check`() = runTest {
        val now = { testScheduler.currentTime }
        val http = ScriptedFlexHttp(now) { _, _ -> failure(1003, "Statement is not available.") }
        val p = props(timezone = "UTC")
        val adapter = IbkrBrokerReportAdapter(
            IbkrFlexClient(http, p, IbkrRateLimiter(nowMillis = now)), IbkrFlexStatementParser(), IbkrActivityMapper(p.zone), p, clock,
        )
        val e = runCatching {
            adapter.fetchReport(account, creds, DateRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z")))
        }.exceptionOrNull() as IbkrFlexException
        assertEquals(1003, e.code)
        assertTrue("2025-01-01..2025-01-31" in e.message!! && "15 minutes" in e.message!!, e.message)
        assertEquals(1, http.calls.size, "1003 is not retried")
    }

    private companion object {
        val FAR_FUTURE: LocalDate = LocalDate.of(2100, 1, 1)
    }
}
