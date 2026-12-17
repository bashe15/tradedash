package com.tradedash.infrastructure.adapter.outbound.ibkr

import java.time.Duration
import java.time.ZoneId

/** tradedash.ibkr.* in application.yaml. Technical settings only. The token, query id and IBKR account come from the database per account. */
data class IbkrProperties(
    val baseUrl: String = "https://ndcdyn.interactivebrokers.com/AccountManagement/FlexWebService",
    /** Time zone of the timestamps in Flex statements (IBKR default: US/Eastern). */
    val timezone: String = "America/New_York",
    /** IBKR reports currency conversions as CASH trades (e.g. EUR.USD); excluded from trade stats by default. */
    val includeForexConversions: Boolean = false,
    val initialPollDelay: Duration = Duration.ofSeconds(5),
    val maxRetryDelay: Duration = Duration.ofSeconds(30),
    val maxSendAttempts: Int = 5,
    val maxPollAttempts: Int = 15,
    val requestTimeout: Duration = Duration.ofSeconds(60),
    /** Statements larger than this are refused (bytes). */
    val maxResponseBytes: Long = 64L * 1024 * 1024,
    val userAgent: String = "TradeDash/0.1",
) {
    init {
        require(maxSendAttempts > 0 && maxPollAttempts > 0) { "IBKR attempt limits must be positive" }
        ZoneId.of(timezone) // fail fast on invalid zone
    }

    val zone: ZoneId get() = ZoneId.of(timezone)
}
