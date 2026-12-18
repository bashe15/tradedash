package com.tradedash.infrastructure.adapter.outbound.trading212

import com.sun.net.httpserver.HttpServer
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.API_KEY
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.API_SECRET
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212TestSupport.CREDS
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.Base64

/** Exercises the real Ktor client gateway against an in-process HTTP server. */
class KtorTrading212HttpGatewayTest {
    private var lastPath: String? = null
    private var lastAuth: String? = null
    private var status = 200
    private var responseBody = """{"items":[],"nextPagePath":null}"""
    private var extraHeaders = mapOf<String, String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/v0/") { exchange ->
            lastPath = exchange.requestURI.toString()
            lastAuth = exchange.requestHeaders.getFirst("Authorization")
            extraHeaders.forEach { (k, v) -> exchange.responseHeaders.add(k, v) }
            val body = responseBody.toByteArray()
            exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val props = Trading212TestSupport.props().copy(baseUrl = "http://127.0.0.1:${server.address.port}/api/v0")
    private val client = trading212HttpClient(props)
    private val gateway = KtorTrading212HttpGateway(client, props)

    @AfterEach fun stop() {
        server.stop(0)
        client.close()
    }

    @Test fun `sends HTTP Basic auth to the configured host`() = runBlocking {
        val response = gateway.get("/api/v0/history/dividends?limit=50", CREDS)
        assertEquals(200, response.status)
        assertEquals(responseBody, response.body)
        assertEquals("/api/v0/history/dividends?limit=50", lastPath, "a base URL ending in /api/v0 is not doubled")
        assertEquals("Basic " + Base64.getEncoder().encodeToString("$API_KEY:$API_SECRET".toByteArray()), lastAuth)
    }

    @Test fun `error statuses return status and rate limit headers, never the body`() = runBlocking {
        status = 429
        responseBody = "secret body $API_KEY"
        extraHeaders = mapOf("Retry-After" to "12", "x-ratelimit-reset" to "1760000000")
        val response = gateway.get("/api/v0/history/dividends", CREDS)
        assertEquals(429, response.status)
        assertEquals("", response.body)
        assertEquals("12", response.header("Retry-After"))
        assertEquals("1760000000", response.header("x-ratelimit-reset"))
    }

    @Test fun `redirects are not followed`() = runBlocking {
        status = 302
        responseBody = ""
        extraHeaders = mapOf("Location" to "http://127.0.0.2:1/steal")
        assertEquals(302, gateway.get("/api/v0/history/dividends", CREDS).status)
    }

    @Test fun `connection failures are retryable and sanitized`() = runBlocking {
        server.stop(0)
        val e = runCatching { gateway.get("/api/v0/history/dividends", CREDS) }.exceptionOrNull() as Trading212Exception
        assertTrue(e.retryable)
        assertFalse(API_KEY in e.message!! || API_SECRET in e.message!!)
        assertEquals(null, e.cause)
    }
}
