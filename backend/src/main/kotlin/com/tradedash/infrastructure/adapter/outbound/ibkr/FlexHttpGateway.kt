package com.tradedash.infrastructure.adapter.outbound.ibkr

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray

/** Minimal HTTP seam so the Flex protocol logic can be tested without a network. */
fun interface FlexHttpGateway {
    suspend fun get(url: String, params: Map<String, String>): String
}

/** Ktor HTTP client (CIO engine). Close it on shutdown; Koin does (see ibkrModule). */
fun ibkrHttpClient(props: IbkrProperties): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    install(UserAgent) { agent = props.userAgent } // IBKR rejects requests without a User-Agent
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = props.requestTimeout.toMillis()
    }
}

class KtorFlexHttpGateway(
    private val client: HttpClient,
    private val props: IbkrProperties,
) : FlexHttpGateway {

    override suspend fun get(url: String, params: Map<String, String>): String {
        // Client exception messages include the request URL (and thus the token): never propagate them.
        val response = try {
            client.get(url) { params.forEach { (k, v) -> parameter(k, v) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IbkrFlexException(null, "Could not reach IBKR (${e.javaClass.simpleName})", retryable = true)
        }
        val status = response.status.value
        if (!response.status.isSuccess()) {
            throw IbkrFlexException(null, "IBKR responded with HTTP $status", retryable = status == 429 || status >= 500)
        }
        val body = try {
            response.bodyAsChannel().readRemaining(props.maxResponseBytes + 1).readByteArray()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IbkrFlexException(null, "Could not read the IBKR response (${e.javaClass.simpleName})", retryable = true)
        }
        if (body.size > props.maxResponseBytes) {
            throw IbkrFlexException(null, "IBKR response is larger than ${props.maxResponseBytes} bytes", retryable = false)
        }
        return body.toString(Charsets.UTF_8).ifEmpty { throw IbkrFlexException(null, "Empty response from IBKR", retryable = true) }
    }
}
