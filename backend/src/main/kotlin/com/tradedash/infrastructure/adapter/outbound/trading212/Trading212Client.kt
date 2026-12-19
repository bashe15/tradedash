package com.tradedash.infrastructure.adapter.outbound.trading212

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory

/**
 * The Trading 212 endpoints TradeDash reads, with Trading 212's published per-endpoint rate limits (as client-side
 * minimum intervals) and the API key permission each needs.
 */
enum class Trading212Endpoint(val path: String, val minIntervalMillis: Long, val permission: String, val what: String) {
    ORDERS("/api/v0/equity/history/orders", 10_000, "Orders history (history:orders)", "the order history"),
    DIVIDENDS("/api/v0/history/dividends", 10_000, "Dividends history (history:dividends)", "the dividend history"),
    TRANSACTIONS("/api/v0/history/transactions", 10_000, "Transactions history (history:transactions)", "the transaction history"),
    ACCOUNT_SUMMARY("/api/v0/equity/account/summary", 5_000, "Account data (account)", "the account currency"),
    ACCOUNT_INFO("/api/v0/equity/account/info", 30_000, "Account data (account)", "the account currency"),
    INSTRUMENTS("/api/v0/equity/metadata/instruments", 50_000, "Metadata (metadata)", "the instrument list"),
}

/**
 * Trading 212 public API (v0) protocol: HTTP Basic auth, cursor pagination via `nextPagePath`, strict per-endpoint
 * rate limits. Returns raw JSON items; mapping is done by [Trading212JsonParser] and [Trading212ActivityMapper].
 *
 * - 429 is retried after `Retry-After` (seconds) or `x-ratelimit-reset` (Unix seconds), bounded by
 *   [Trading212Properties.maxRetryDelay] per wait and [Trading212Properties.maxAttempts] in total.
 * - 408, 5xx and network errors are retried with exponential backoff, same bound.
 * - 401/403/404 fail at once with a message that says what to change.
 * - `nextPagePath` is only followed when it is a path on the same endpoint, so credentials never go to another host.
 */
class Trading212Client(
    private val http: Trading212HttpGateway,
    private val props: Trading212Properties,
    private val limiter: Trading212RateLimiter,
    private val parser: Trading212JsonParser = Trading212JsonParser(),
    /** Wall clock for `x-ratelimit-reset`; same clock as the limiter's. */
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * All items of a history [endpoint], newest first, following `nextPagePath`. Stops early when [stopAfter] returns
     * true for a page (used to stop once a page is entirely older than the requested range).
     */
    suspend fun history(
        endpoint: Trading212Endpoint,
        credentials: Trading212Credentials,
        stopAfter: (List<JsonObject>) -> Boolean = { false },
    ): List<JsonObject> {
        val items = mutableListOf<JsonObject>()
        val seen = mutableSetOf<String>()
        var path: String? = "${endpoint.path}?limit=${props.pageSize}"
        var pages = 0
        while (path != null) {
            if (!seen.add(path)) throw Trading212Exception("Trading 212 returned the same page twice for ${endpoint.what}", retryable = false)
            if (++pages > props.maxPages) {
                throw Trading212Exception("Trading 212 ${endpoint.what} has more than ${props.maxPages} pages; sync a shorter period", retryable = false)
            }
            val page = parser.page(get(endpoint, path, credentials))
            items += page.items
            path = if (page.items.isEmpty() || stopAfter(page.items)) null else page.nextPagePath?.let { checkedNextPath(endpoint, it) }
        }
        log.info("Trading 212 {}: {} items in {} pages", endpoint.name.lowercase(), items.size, pages)
        return items
    }

    /** The account currency (ISO code). Tries the account summary, then the older account info endpoint. */
    suspend fun accountCurrency(credentials: Trading212Credentials): String {
        val body = try {
            get(Trading212Endpoint.ACCOUNT_SUMMARY, Trading212Endpoint.ACCOUNT_SUMMARY.path, credentials)
        } catch (e: Trading212Exception) {
            if (e.status != 404) throw e
            get(Trading212Endpoint.ACCOUNT_INFO, Trading212Endpoint.ACCOUNT_INFO.path, credentials)
        }
        return parser.accountCurrency(body)
            ?: throw Trading212Exception("Trading 212 did not report the account currency", retryable = false)
    }

    suspend fun instruments(credentials: Trading212Credentials): Map<String, Trading212Instrument> =
        parser.instruments(get(Trading212Endpoint.INSTRUMENTS, Trading212Endpoint.INSTRUMENTS.path, credentials))

    private fun checkedNextPath(endpoint: Trading212Endpoint, next: String): String {
        val path = next.trim()
        val sameEndpoint = path.startsWith(endpoint.path) && path.getOrNull(endpoint.path.length).let { it == null || it == '?' }
        if (!sameEndpoint || "://" in path || path.startsWith("//")) {
            throw Trading212Exception("Trading 212 returned an unexpected next-page link for ${endpoint.what}", retryable = false)
        }
        return path
    }

    private suspend fun get(endpoint: Trading212Endpoint, path: String, credentials: Trading212Credentials): String {
        var attempt = 1
        var backoff = props.initialRetryDelay.toMillis()
        while (true) {
            val (failure, wait) = try {
                val response = limiter.withPermit(endpoint.name, endpoint.minIntervalMillis) { http.get(path, credentials) }
                if (response.status in 200..299) {
                    if (response.header("x-ratelimit-remaining") == "0") resetAt(response)?.let { pause(endpoint, it) }
                    return response.body
                }
                val error = errorFor(endpoint, response.status)
                if (!error.retryable) throw error
                val until = if (response.status == 429) resetAt(response) else null
                until?.let { pause(endpoint, it) }
                error to (until?.let { it - nowMillis() } ?: backoff)
            } catch (e: Trading212Exception) {
                if (!e.retryable) throw e
                e to backoff
            }
            if (attempt >= props.maxAttempts) {
                throw Trading212Exception(
                    "Trading 212 request for ${endpoint.what} did not succeed after $attempt attempts (last: ${failure.message})",
                    retryable = false, status = failure.status,
                )
            }
            val delayMillis = wait.coerceIn(MIN_WAIT_MILLIS, props.maxRetryDelay.toMillis())
            log.debug("Trading 212 {} attempt {} failed ({}); retrying in {} ms", endpoint.name, attempt, failure.message, delayMillis)
            delay(delayMillis)
            backoff = minOf(backoff * 2, props.maxRetryDelay.toMillis())
            attempt++
        }
    }

    /** Holds further calls to [endpoint] until [untilMillis], but never longer than maxRetryDelay. */
    private suspend fun pause(endpoint: Trading212Endpoint, untilMillis: Long) =
        limiter.pauseUntil(endpoint.name, minOf(untilMillis, nowMillis() + props.maxRetryDelay.toMillis()))

    /** When the rate limit resets, from `Retry-After` (seconds) or `x-ratelimit-reset` (Unix seconds), on [nowMillis]. */
    private fun resetAt(response: Trading212HttpResponse): Long? {
        response.header("retry-after")?.trim()?.toLongOrNull()?.let { return nowMillis() + it * 1_000 }
        val reset = response.header("x-ratelimit-reset")?.trim()?.toLongOrNull() ?: return null
        // A small number is a delay in seconds, a large one an epoch timestamp (seconds, or millis).
        return when {
            reset < 1_000_000_000L -> nowMillis() + reset * 1_000
            reset < 100_000_000_000L -> reset * 1_000
            else -> reset
        }
    }

    private fun errorFor(endpoint: Trading212Endpoint, status: Int): Trading212Exception = when (status) {
        401 -> Trading212Exception(
            "Trading 212 rejected the API key/secret; generate a new key in Trading 212 > Settings > API and update " +
                "the credentials (a key made for a demo account only works with TRADING212_BASE_URL set to demo, and vice versa)",
            retryable = false, status = status,
        )
        403 -> Trading212Exception(
            "The Trading 212 API key may not read ${endpoint.what}: generate a key in Trading 212 > Settings > API with " +
                "the '${endpoint.permission}' permission enabled and update the credentials",
            retryable = false, status = status,
        )
        404 -> Trading212Exception(
            "Trading 212 has no ${endpoint.path} (HTTP 404); check TRADING212_BASE_URL",
            retryable = false, status = status,
        )
        429 -> Trading212Exception("Trading 212 rate limit reached for ${endpoint.what}", retryable = true, status = status)
        408 -> Trading212Exception("Trading 212 timed out (HTTP 408)", retryable = true, status = status)
        in 300..399 -> Trading212Exception("Trading 212 answered with an unexpected redirect (HTTP $status); check TRADING212_BASE_URL", retryable = false, status = status)
        in 500..599 -> Trading212Exception("Trading 212 is unavailable (HTTP $status)", retryable = true, status = status)
        else -> Trading212Exception("Trading 212 refused the request for ${endpoint.what} (HTTP $status)", retryable = false, status = status)
    }

    private companion object {
        const val MIN_WAIT_MILLIS = 1_000L
    }
}
