package com.tradedash.infrastructure.adapter.outbound.trading212

import java.time.Duration

internal fun t212Fixture(name: String): String =
    requireNotNull(Trading212TestSupport::class.java.getResource("/fixtures/trading212/$name")) { "missing fixture $name" }.readText()

internal object Trading212TestSupport {
    const val API_KEY = "T212-TEST-KEY-0000000001"
    const val API_SECRET = "T212-TEST-SECRET-00000001"
    val CREDS = Trading212Credentials(API_KEY, API_SECRET)

    fun props(maxAttempts: Int = 4) = Trading212Properties(
        maxAttempts = maxAttempts,
        initialRetryDelay = Duration.ofSeconds(2),
        maxRetryDelay = Duration.ofSeconds(70),
    )

    /** Answers the history endpoints from the fixtures (orders in two pages) and the account summary. */
    fun fixtureResponder(path: String): Trading212HttpResponse = Trading212HttpResponse(
        200,
        when {
            path.startsWith("/api/v0/equity/history/orders") ->
                if ("cursor=" in path) t212Fixture("orders-page-2.json") else t212Fixture("orders-page-1.json")
            path.startsWith("/api/v0/history/dividends") -> t212Fixture("dividends.json")
            path.startsWith("/api/v0/history/transactions") -> t212Fixture("transactions.json")
            path.startsWith("/api/v0/equity/account/summary") -> t212Fixture("account-summary.json")
            path.startsWith("/api/v0/equity/metadata/instruments") -> t212Fixture("instruments.json")
            else -> error("unexpected path $path")
        },
    )
}

/** Records every call (with virtual timestamp) and answers from a script. */
internal class ScriptedTrading212Http(
    private val now: () -> Long = { 0 },
    private val responder: (path: String) -> Trading212HttpResponse,
) : Trading212HttpGateway {
    data class Call(val path: String, val credentials: Trading212Credentials, val atMillis: Long)
    val calls = mutableListOf<Call>()

    override suspend fun get(pathAndQuery: String, credentials: Trading212Credentials): Trading212HttpResponse {
        synchronized(calls) { calls += Call(pathAndQuery, credentials, now()) }
        return responder(pathAndQuery)
    }

    fun paths() = synchronized(calls) { calls.map { it.path } }
}
