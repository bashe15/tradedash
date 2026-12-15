package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.sun.net.httpserver.HttpServer
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.TOKEN
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.web.reactive.function.client.WebClient
import java.net.InetSocketAddress

/** Exercises the real WebClient gateway against an in-process HTTP server. */
class WebClientFlexHttpGatewayTest {
    private var lastQuery: String? = null
    private var lastUserAgent: String? = null
    private var status = 200
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/FlexWebService/SendRequest") { exchange ->
            lastQuery = exchange.requestURI.rawQuery
            lastUserAgent = exchange.requestHeaders.getFirst("User-Agent")
            val body = "<FlexStatementResponse/>".toByteArray()
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val baseUrl = "http://127.0.0.1:${server.address.port}/FlexWebService"
    private val gateway = WebClientFlexHttpGateway(WebClient.builder(), IbkrTestSupport.props())

    @AfterEach fun stop() = server.stop(0)

    @Test fun `sends params and user agent`() = runBlocking {
        val body = gateway.get("$baseUrl/SendRequest", mapOf("t" to TOKEN, "q" to "987654", "v" to "3"))
        assertEquals("<FlexStatementResponse/>", body)
        assertEquals("t=$TOKEN&q=987654&v=3", lastQuery)
        assertEquals("TradeDash/0.1", lastUserAgent)
    }

    @Test fun `http errors are mapped without leaking the token`() = runBlocking {
        status = 503
        val e = runCatching { gateway.get("$baseUrl/SendRequest", mapOf("t" to TOKEN)) }.exceptionOrNull() as IbkrFlexException
        assertTrue(e.retryable)
        assertTrue(e.message!!.contains("503"))
        assertFalse(e.message!!.contains(TOKEN))
        assertEquals(null, e.cause)
    }

    @Test fun `connection failures are retryable and sanitized`() = runBlocking {
        server.stop(0)
        val e = runCatching { gateway.get("$baseUrl/SendRequest", mapOf("t" to TOKEN)) }.exceptionOrNull() as IbkrFlexException
        assertTrue(e.retryable)
        assertFalse(e.message!!.contains(TOKEN))
    }
}
