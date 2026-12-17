package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.IN_PROGRESS
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.CREDS
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.TOKEN
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.accepted
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.failure
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.props
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class IbkrFlexClientTest {
    private val statementXml = fixture("activity-statement.xml")

    private fun TestScope.client(maxPollAttempts: Int = 5, responder: (String, Map<String, String>) -> String): Pair<IbkrFlexClient, ScriptedFlexHttp> {
        val now = { testScheduler.currentTime }
        val http = ScriptedFlexHttp(now, responder)
        return IbkrFlexClient(http, props(maxPollAttempts = maxPollAttempts), IbkrRateLimiter(nowMillis = now)) to http
    }

    @Test fun `requests, polls through 1019 and returns the statement`() = runTest {
        var polls = 0
        val (client, http) = client { endpoint, _ ->
            if (endpoint == "SendRequest") accepted("REF42") else if (++polls < 3) IN_PROGRESS else statementXml
        }
        val xml = client.fetchStatement(CREDS, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31))

        assertEquals(statementXml, xml)
        assertEquals(listOf("SendRequest", "GetStatement", "GetStatement", "GetStatement"), http.calls.map { it.endpoint })
        assertEquals(mapOf("t" to TOKEN, "q" to "987654", "v" to "3", "fd" to "20240101", "td" to "20241231"), http.calls[0].params)
        assertEquals(mapOf("q" to "REF42", "t" to TOKEN, "v" to "3"), http.calls[1].params)
        // initial wait 5s, then backoff 5s, 7.5s
        assertEquals(listOf(0L, 5_000L, 10_000L, 17_500L), http.calls.map { it.atMillis })
    }

    @Test fun `no date params when no range is given`() = runTest {
        val (client, http) = client { endpoint, _ -> if (endpoint == "SendRequest") accepted() else statementXml }
        client.fetchStatement(CREDS)
        assertEquals(setOf("t", "q", "v"), http.calls[0].params.keys)
    }

    @Test fun `fatal errors fail fast without leaking the token`() = runTest {
        val (client, http) = client { _, _ -> failure(1015, "Token is invalid.") }
        val e = runCatching { client.fetchStatement(CREDS) }.exceptionOrNull() as IbkrFlexException
        assertEquals(1015, e.code)
        assertFalse(e.retryable)
        assertTrue(e.message!!.contains("Token is invalid"))
        assertFalse(e.message!!.contains(TOKEN))
        assertEquals(1, http.calls.size)
    }

    @Test fun `too many requests on SendRequest is retried`() = runTest {
        var sends = 0
        val (client, http) = client { endpoint, _ ->
            if (endpoint == "SendRequest") { if (++sends == 1) failure(1018, "Too many requests.") else accepted() } else statementXml
        }
        client.fetchStatement(CREDS)
        assertEquals(listOf("SendRequest", "SendRequest", "GetStatement"), http.calls.map { it.endpoint })
    }

    @Test fun `gives up after max poll attempts`() = runTest {
        val (client, http) = client(maxPollAttempts = 3) { endpoint, _ -> if (endpoint == "SendRequest") accepted() else IN_PROGRESS }
        val e = runCatching { client.fetchStatement(CREDS) }.exceptionOrNull() as IbkrFlexException
        assertEquals(1019, e.code)
        assertTrue(e.message!!.contains("after 3 attempts"))
        assertEquals(4, http.calls.size)
    }

    @Test fun `malformed responses are treated as transient`() = runTest {
        var polls = 0
        val (client, _) = client { endpoint, _ ->
            if (endpoint == "SendRequest") accepted() else if (++polls == 1) "<html>Maintenance</html" else statementXml
        }
        assertEquals(statementXml, client.fetchStatement(CREDS))
    }

    @Test fun `a CSV statement fails at once and says to switch the query to XML`() = runTest {
        val csv = "\"ClientAccountID\",\"Symbol\",\"Quantity\",\"TradePrice\"\n\"U1234567\",\"AAPL\",\"10\",\"190.5\"\n"
        val (client, http) = client { endpoint, _ -> if (endpoint == "SendRequest") accepted() else csv }
        val e = runCatching { client.fetchStatement(CREDS) }.exceptionOrNull() as IbkrFlexException
        assertFalse(e.retryable)
        assertTrue("set Format to XML" in e.message!!, e.message)
        assertFalse("U1234567" in e.message!!, "statement data must not end up in the error")
        assertEquals(listOf("SendRequest", "GetStatement"), http.calls.map { it.endpoint })
    }

    @Test fun `other non-XML bodies are retried`() = runTest {
        var polls = 0
        val (client, _) = client { endpoint, _ ->
            if (endpoint == "SendRequest") accepted() else if (++polls == 1) "Service temporarily unavailable" else statementXml
        }
        assertEquals(statementXml, client.fetchStatement(CREDS))
    }

    @Test fun `rate limiter enforces 1 per second and 10 per minute`() = runTest {
        val limiter = IbkrRateLimiter(nowMillis = { testScheduler.currentTime })
        val times = (1..12).map { async { limiter.withPermit { testScheduler.currentTime } } }.awaitAll().sorted()
        times.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= 1_100, "calls too close: $a, $b") }
        assertTrue(times[10] - times[0] >= 60_000, "11th call must wait for the 1-minute window: $times")
    }
}
