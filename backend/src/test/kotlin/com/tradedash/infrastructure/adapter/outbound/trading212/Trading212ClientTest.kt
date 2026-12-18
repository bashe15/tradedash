package com.tradedash.infrastructure.adapter.outbound.trading212

import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.API_KEY
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.API_SECRET
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.CREDS
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.fixtureResponder
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.props
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class Trading212ClientTest {

    private fun TestScope.client(maxAttempts: Int = 4, responder: (String) -> Trading212HttpResponse): Pair<Trading212Client, ScriptedTrading212Http> {
        val now = { testScheduler.currentTime }
        val http = ScriptedTrading212Http(now, responder)
        return Trading212Client(http, props(maxAttempts), Trading212RateLimiter(now), nowMillis = now) to http
    }

    private fun ok(body: String) = Trading212HttpResponse(200, body)

    @Test fun `follows nextPagePath until the last page, spaced by the endpoint rate limit`() = runTest {
        val (client, http) = client(responder = ::fixtureResponder)
        val items = client.history(Trading212Endpoint.ORDERS, CREDS)

        assertEquals(5, items.size)
        assertEquals(
            listOf("/api/v0/equity/history/orders?limit=50", "/api/v0/equity/history/orders?limit=50&cursor=40000000003"),
            http.paths(),
        )
        assertEquals(listOf(0L, 10_000L), http.calls.map { it.atMillis }, "6 requests/minute per history endpoint")
    }

    @Test fun `the credentials are passed to the gateway and the auth header is HTTP Basic key colon secret`() = runTest {
        val (client, http) = client(responder = ::fixtureResponder)
        client.history(Trading212Endpoint.DIVIDENDS, CREDS)
        val creds = http.calls.single().credentials
        val expected = "Basic " + Base64.getEncoder().encodeToString("$API_KEY:$API_SECRET".toByteArray())
        assertEquals(expected, creds.authorizationHeader())
        assertFalse(API_KEY in creds.toString() || API_SECRET in creds.toString())
    }

    @Test fun `paging stops early when asked`() = runTest {
        val (client, http) = client(responder = ::fixtureResponder)
        client.history(Trading212Endpoint.ORDERS, CREDS) { true }
        assertEquals(1, http.calls.size)
    }

    @Test fun `a next page link to another host is refused`() = runTest {
        val (client, http) = client { path ->
            if ("cursor" in path) error("must not be called") else ok("""{"items":[{"id":1}],"nextPagePath":"https://evil.example/api/v0/equity/history/orders?cursor=1"}""")
        }
        val e = runCatching { client.history(Trading212Endpoint.ORDERS, CREDS) }.exceptionOrNull() as Trading212Exception
        assertTrue("unexpected next-page link" in e.message!!, e.message)
        assertEquals(1, http.calls.size)
    }

    @Test fun `a next page link that repeats is refused instead of looping`() = runTest {
        val (client, _) = client { ok("""{"items":[{"id":1}],"nextPagePath":"/api/v0/history/dividends?limit=50"}""") }
        val e = runCatching { client.history(Trading212Endpoint.DIVIDENDS, CREDS) }.exceptionOrNull() as Trading212Exception
        assertTrue("same page twice" in e.message!!, e.message)
    }

    @Test fun `429 is retried after Retry-After`() = runTest {
        var calls = 0
        val (client, http) = client { path ->
            if (++calls == 1) Trading212HttpResponse(429, headers = mapOf("retry-after" to "30")) else fixtureResponder(path)
        }
        client.history(Trading212Endpoint.TRANSACTIONS, CREDS)
        assertEquals(listOf(0L, 30_000L), http.calls.map { it.atMillis })
    }

    @Test fun `429 is retried at x-ratelimit-reset (Unix seconds)`() = runTest {
        var calls = 0
        val (client, http) = client { path ->
            // virtual clock starts at 0, so a reset at epoch second 2_000_000_000 is far away: capped at maxRetryDelay
            if (++calls == 1) Trading212HttpResponse(429, headers = mapOf("x-ratelimit-reset" to "2000000000")) else fixtureResponder(path)
        }
        client.history(Trading212Endpoint.TRANSACTIONS, CREDS)
        assertEquals(listOf(0L, 70_000L), http.calls.map { it.atMillis })
    }

    @Test fun `429 retries are bounded`() = runTest {
        val (client, http) = client(maxAttempts = 3) { Trading212HttpResponse(429) }
        val e = runCatching { client.history(Trading212Endpoint.ORDERS, CREDS) }.exceptionOrNull() as Trading212Exception
        assertEquals(3, http.calls.size)
        assertEquals(429, e.status)
        assertFalse(e.retryable)
        assertTrue("after 3 attempts" in e.message!!, e.message)
    }

    @Test fun `5xx and network errors are retried`() = runTest {
        var calls = 0
        val (client, http) = client { path ->
            when (++calls) {
                1 -> Trading212HttpResponse(503)
                2 -> throw Trading212Exception("Could not reach Trading 212 (ConnectException)", retryable = true)
                else -> fixtureResponder(path)
            }
        }
        assertEquals(2, client.history(Trading212Endpoint.DIVIDENDS, CREDS).size)
        assertEquals(3, http.calls.size)
    }

    @Test fun `401 fails at once with a message that says what to do and leaks nothing`() = runTest {
        val (client, http) = client { Trading212HttpResponse(401, body = "{\"apiKey\":\"$API_KEY\"}") }
        val e = runCatching { client.history(Trading212Endpoint.ORDERS, CREDS) }.exceptionOrNull() as Trading212Exception
        assertEquals(1, http.calls.size)
        assertEquals(401, e.status)
        assertTrue("rejected the API key/secret" in e.message!! && "Settings > API" in e.message!!, e.message)
        listOf(API_KEY, API_SECRET, CREDS.authorizationHeader(), "Basic ").forEach { assertFalse(it in e.message!!, "leaked $it") }
    }

    @Test fun `403 names the permission to enable`() = runTest {
        val (client, _) = client { Trading212HttpResponse(403) }
        val e = runCatching { client.history(Trading212Endpoint.DIVIDENDS, CREDS) }.exceptionOrNull() as Trading212Exception
        assertTrue("Dividends history (history:dividends)" in e.message!!, e.message)
    }

    @Test fun `account currency falls back to the account info endpoint`() = runTest {
        val (client, http) = client { path ->
            if (path.endsWith("summary")) Trading212HttpResponse(404) else ok("""{"currencyCode":"GBP","id":1}""")
        }
        assertEquals("GBP", client.accountCurrency(CREDS))
        assertEquals(listOf("/api/v0/equity/account/summary", "/api/v0/equity/account/info"), http.paths())
    }

    @Test fun `different endpoints are not throttled by each other`() = runTest {
        val (client, http) = client(responder = ::fixtureResponder)
        listOf(Trading212Endpoint.DIVIDENDS, Trading212Endpoint.TRANSACTIONS).map { async { client.history(it, CREDS) } }.awaitAll()
        assertEquals(listOf(0L, 0L), http.calls.map { it.atMillis })
    }

    @Test fun `rate limiter spaces calls to the same key`() = runTest {
        val limiter = Trading212RateLimiter { testScheduler.currentTime }
        val times = (1..4).map { async { limiter.withPermit("k", 10_000) { testScheduler.currentTime } } }.awaitAll().sorted()
        assertEquals(listOf(0L, 10_000L, 20_000L, 30_000L), times)
    }
}
