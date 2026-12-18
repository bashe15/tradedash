package com.tradedash.infrastructure.adapter.outbound.trading212

/**
 * Failure talking to the Trading 212 public API. Messages are safe to store in `sync_runs.error_message` and show
 * to the user: they never contain the API key, the secret, the Authorization header or a response body.
 *
 * [status] is the HTTP status when there was one; [retryable] marks transient failures (rate limit, 5xx, network).
 */
class Trading212Exception(
    message: String,
    val retryable: Boolean,
    val status: Int? = null,
) : RuntimeException(message)
