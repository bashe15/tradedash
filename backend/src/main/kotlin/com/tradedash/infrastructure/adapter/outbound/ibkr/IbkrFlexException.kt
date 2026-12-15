package com.tradedash.infrastructure.adapter.outbound.ibkr

/**
 * Failure talking to the IBKR Flex Web Service. Messages are safe to persist/display:
 * they never contain the Flex token (which IBKR requires in the query string).
 */
class IbkrFlexException(
    val code: Int?,
    message: String,
    val retryable: Boolean,
) : RuntimeException(message)

internal object IbkrErrorCodes {
    /**
     * 1001 could not generate, 1004 incomplete, 1005-1008 data not ready, 1009 heavy load,
     * 1018 too many requests, 1019 generation in progress, 1021 could not retrieve.
     */
    val RETRYABLE: Set<Int> = setOf(1001, 1004, 1005, 1006, 1007, 1008, 1009, 1018, 1019, 1021)
}
