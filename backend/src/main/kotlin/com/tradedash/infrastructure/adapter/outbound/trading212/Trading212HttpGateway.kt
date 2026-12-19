package com.tradedash.infrastructure.adapter.outbound.trading212

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray

/** Status, rate-limit headers (lower-case names) and, for 2xx only, the body of one Trading 212 response. */
class Trading212HttpResponse(
    val status: Int,
    val body: String = "",
    val headers: Map<String, String> = emptyMap(),
) {
    fun header(name: String): String? = headers[name.lowercase()]

    /** The body may hold account data: never print it. */
    override fun toString() = "Trading212HttpResponse(status=$status, ${body.length} chars)"
}

/** Minimal HTTP seam so the Trading 212 protocol logic (pagination, retries, errors) can be tested without a network. */
fun interface Trading212HttpGateway {
    /** GET [pathAndQuery] (e.g. `/api/v0/history/dividends?limit=50`) on the configured Trading 212 host. */
    suspend fun get(pathAndQuery: String, credentials: Trading212Credentials): Trading212HttpResponse
}

/**
 * Ktor HTTP client (CIO engine) for Trading 212. Close it on shutdown; Koin does (see trading212Module).
 * Redirects are not followed, so the Authorization header can never be sent to another host.
 */
fun trading212HttpClient(props: Trading212Properties): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    followRedirects = false
    install(UserAgent) { agent = props.userAgent }
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = props.requestTimeout.toMillis()
    }
}

class KtorTrading212HttpGateway(
    private val client: HttpClient,
    private val props: Trading212Properties,
) : Trading212HttpGateway {

    override suspend fun get(pathAndQuery: String, credentials: Trading212Credentials): Trading212HttpResponse {
        require(pathAndQuery.startsWith("/") && !pathAndQuery.startsWith("//")) { "Trading 212 path must be relative to the API host" }
        // Client exceptions may describe the request: only the exception type is passed on.
        val response = try {
            client.get(props.apiRoot + pathAndQuery) { header(HttpHeaders.Authorization, credentials.authorizationHeader()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw Trading212Exception("Could not reach Trading 212 (${e.javaClass.simpleName})", retryable = true)
        }
        val headers = RATE_LIMIT_HEADERS.mapNotNull { name -> response.headers[name]?.let { name to it } }.toMap()
        val status = response.status.value
        if (!response.status.isSuccess()) return Trading212HttpResponse(status, "", headers) // error bodies are never used

        val body = try {
            response.bodyAsChannel().readRemaining(props.maxResponseBytes + 1).readByteArray()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw Trading212Exception("Could not read the Trading 212 response (${e.javaClass.simpleName})", retryable = true)
        }
        if (body.size > props.maxResponseBytes) {
            throw Trading212Exception("Trading 212 response is larger than ${props.maxResponseBytes} bytes", retryable = false)
        }
        return Trading212HttpResponse(status, body.toString(Charsets.UTF_8), headers)
    }

    private companion object {
        val RATE_LIMIT_HEADERS = listOf("retry-after", "x-ratelimit-limit", "x-ratelimit-remaining", "x-ratelimit-reset", "x-ratelimit-period")
    }
}
