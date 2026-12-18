package com.tradedash.infrastructure.adapter.outbound.trading212

import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.model.Trading212Fields
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.fixtureResponder
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.props
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class Trading212BrokerReportAdapterTest {
    private val account = BrokerAccount(AccountId.random(), BrokerType.TRADING_212, "T212", Currency.EUR, Instant.EPOCH)
    private val creds = BrokerCredentials(
        account.id,
        mapOf(Trading212Fields.API_KEY to SecretToken("KEY-FROM-DB-0042"), Trading212Fields.API_SECRET to SecretToken("SECRET-FROM-DB-0042")),
        emptyMap(), null, Instant.EPOCH,
    )

    private fun TestScope.adapter(responder: (String) -> Trading212HttpResponse = ::fixtureResponder): Pair<Trading212BrokerReportAdapter, ScriptedTrading212Http> {
        val now = { testScheduler.currentTime }
        val http = ScriptedTrading212Http(now, responder)
        return Trading212BrokerReportAdapter(Trading212Client(http, props(), Trading212RateLimiter(now), nowMillis = now)) to http
    }

    @Test fun `fetches, maps and dedupes a full report`() = runTest {
        val (adapter, http) = adapter()
        val report = adapter.fetchReport(account, creds, null)

        assertEquals(listOf("fill-50000000004", "fill-50000000002", "fill-50000000001"), report.executions.map { it.externalId })
        assertEquals(6, report.cashTransactions.size)
        assertTrue(report.executions.first().fee.signum() > 0, "the first occurrence (with its fee) is kept")
        // one account summary call: a dividend and a deposit have no currency; no instrument list needed
        assertEquals(1, http.paths().count { it.contains("account/summary") })
        assertEquals(0, http.paths().count { it.contains("instruments") })
    }

    @Test fun `the key and secret come from the stored credentials`() = runTest {
        val (adapter, http) = adapter()
        adapter.fetchReport(account, creds, null)
        assertTrue(http.calls.all { it.credentials.apiKey == "KEY-FROM-DB-0042" && it.credentials.apiSecret == "SECRET-FROM-DB-0042" })
    }

    @Test fun `the account currency is cached per account`() = runTest {
        val (adapter, http) = adapter()
        adapter.fetchReport(account, creds, null)
        adapter.fetchReport(account, creds, null)
        assertEquals(1, http.paths().count { it.contains("account/summary") })
    }

    @Test fun `records outside the range are dropped and paging stops at older pages`() = runTest {
        val (adapter, http) = adapter()
        val range = DateRange(Instant.parse("2025-03-01T00:00:00Z"), Instant.parse("2025-04-01T00:00:00Z"))
        val report = adapter.fetchReport(account, creds, range)

        assertEquals(listOf("fill-50000000004"), report.executions.map { it.externalId })
        assertEquals(listOf("tx-TX-REF-0004"), report.cashTransactions.map { it.externalId })
        // page 1 still has a March fill, so page 2 is fetched; nothing older is requested
        assertEquals(2, http.paths().count { it.contains("history/orders") })
    }

    @Test fun `a range after all activity fetches only the first page of each endpoint`() = runTest {
        val (adapter, http) = adapter()
        val range = DateRange(Instant.parse("2030-01-01T00:00:00Z"), Instant.parse("2030-02-01T00:00:00Z"))
        val report = adapter.fetchReport(account, creds, range)
        assertEquals(0, report.executions.size + report.cashTransactions.size)
        assertEquals(1, http.paths().count { it.contains("history/orders") })
    }

    @Test fun `legacy orders without a currency use the instrument list`() = runTest {
        val (adapter, http) = adapter { path ->
            if (path.startsWith("/api/v0/equity/history/orders")) Trading212HttpResponse(200, t212Fixture("orders-legacy.json")) else fixtureResponder(path)
        }
        val report = adapter.fetchReport(account, creds, null)
        assertEquals(setOf("order-30000000003", "fill-31000000001"), report.executions.map { it.externalId }.toSet())
        assertEquals(1, http.paths().count { it.contains("instruments") })
    }

    @Test fun `an auth failure surfaces as a safe Trading212Exception`() = runTest {
        val (adapter, _) = adapter { Trading212HttpResponse(401) }
        val e = runCatching { adapter.fetchReport(account, creds, null) }.exceptionOrNull()
        assertTrue(e is Trading212Exception && "rejected the API key/secret" in e.message!!, e.toString())
        assertTrue("KEY-FROM-DB-0042" !in e!!.message!! && "SECRET-FROM-DB-0042" !in e.message!!)
    }
}
