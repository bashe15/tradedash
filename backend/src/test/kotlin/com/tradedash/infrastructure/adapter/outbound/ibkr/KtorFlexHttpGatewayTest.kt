package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.sun.net.httpserver.HttpServer
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrTestSupport.TOKEN
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress

/** Exercises the real Ktor client gateway against an in-process HTTP server. */
class KtorFlexHttpGatewayTest {
    private var lastQuery: String? = null
    private var lastUserAgent: String? = null
    private var status = 200
    private var responseBody = "<FlexStatementResponse/>"
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/FlexWebService/SendRequest") { exchange ->
            lastQuery = exchange.requestURI.rawQuery
            lastUserAgent = exchange.requestHeaders.getFirst("User-Agent")
            val body = responseBody.toByteArray()
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val baseUrl = "http://127.0.0.1:${server.address.port}/FlexWebService"
    private val props = IbkrTestSupport.props()
    private val client = ibkrHttpClient(props)
    private val gateway = KtorFlexHttpGateway(client, props)

    @AfterEach fun stop() {
        server.stop(0)
        client.close()
    }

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
        assertEquals(null, e.cause)
    }

    @Test fun `responses over the size limit are refused`() = runBlocking {
        responseBody = "x".repeat(2_000)
        val small = KtorFlexHttpGateway(client, props.copy(maxResponseBytes = 1_000))
        val e = runCatching { small.get("$baseUrl/SendRequest", mapOf("t" to TOKEN)) }.exceptionOrNull() as IbkrFlexException
        assertFalse(e.retryable)
        assertTrue("larger than 1000 bytes" in e.message!!, e.message)
    }
}
