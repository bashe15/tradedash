package com.tradedash.infrastructure.adapter.outbound.trading212

import java.time.Duration

/**
 * tradedash.trading212.* in application.yaml. Technical settings only: the API key and secret come from the
 * database per account (encrypted), never from configuration.
 */
data class Trading212Properties(
    /** `https://live.trading212.com` (real money) or `https://demo.trading212.com` (practice). A trailing `/api/v0` is ignored. */
    val baseUrl: String = "https://live.trading212.com",
    val requestTimeout: Duration = Duration.ofSeconds(60),
    /** Responses larger than this are refused (bytes). The instrument list is a few MB. */
    val maxResponseBytes: Long = 64L * 1024 * 1024,
    /** Attempts per request, for 429 (rate limited), 408/5xx and network errors. */
    val maxAttempts: Int = 5,
    /** Backoff for 5xx/network errors, and for 429 when Trading 212 sends no reset header. */
    val initialRetryDelay: Duration = Duration.ofSeconds(2),
    /** Upper bound for one wait between attempts, whatever the reset headers say. */
    val maxRetryDelay: Duration = Duration.ofSeconds(70),
    /** Items per history page; Trading 212 allows at most 50. */
    val pageSize: Int = 50,
    /** Safety stop for history pagination (pages per endpoint per sync). */
    val maxPages: Int = 2_000,
    val userAgent: String = "TradeDash/0.1",
) {
    init {
        require(baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) {
            "Trading 212 base URL must start with https:// (got '$baseUrl')"
        }
        require(maxAttempts > 0) { "Trading 212 maxAttempts must be positive" }
        require(pageSize in 1..50) { "Trading 212 page size must be between 1 and 50" }
        require(maxPages > 0) { "Trading 212 maxPages must be positive" }
    }

    /** Scheme and host only, e.g. `https://live.trading212.com`; API paths (`/api/v0/...`) are appended to it. */
    val apiRoot: String get() = baseUrl.trimEnd('/').removeSuffix("/api/v0").trimEnd('/')
}
