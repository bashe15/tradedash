package com.tradedash.infrastructure.adapter.outbound.ibkr

import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * IBKR Flex Web Service (v3) protocol:
 *  1. SendRequest?t=TOKEN&q=QUERY_ID&v=3[&fd=yyyyMMdd&td=yyyyMMdd]  -> <ReferenceCode>
 *  2. GetStatement?q=REFERENCE_CODE&t=TOKEN&v=3, polled with exponential backoff while IBKR
 *     reports a retryable status (e.g. 1019 "generation in progress", 1018 "too many requests").
 */
/** What a Flex request needs from the stored credentials. toString() hides the token. */
data class FlexCredentials(val token: String, val queryId: String) {
    override fun toString() = "FlexCredentials(token=****, queryId=$queryId)"
}

private const val STATEMENT_NOT_AVAILABLE = 1003

class IbkrFlexClient(
    private val http: FlexHttpGateway,
    private val props: IbkrProperties,
    private val limiter: IbkrRateLimiter,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** Returns the raw <FlexQueryResponse> XML. Dates override the query's configured period (max 365 days). */
    suspend fun fetchStatement(credentials: FlexCredentials, fromDate: LocalDate? = null, toDate: LocalDate? = null): String {
        val sendParams = buildMap {
            put("t", credentials.token)
            put("q", credentials.queryId)
            put("v", "3")
            fromDate?.let { put("fd", it.format(DateTimeFormatter.BASIC_ISO_DATE)) }
            toDate?.let { put("td", it.format(DateTimeFormatter.BASIC_ISO_DATE)) }
        }
        val referenceCode = withRetries("SendRequest", props.maxSendAttempts) {
            when (val response = call("SendRequest", sendParams)) {
                is FlexResponse.Accepted -> response.referenceCode
                is FlexResponse.Failure -> throw if (response.code == STATEMENT_NOT_AVAILABLE) {
                    statementNotAvailable(fromDate, toDate)
                } else {
                    response.toException()
                }
                is FlexResponse.Statement -> throw IbkrFlexException(null, "SendRequest returned a statement instead of a reference code", false)
            }
        }
        log.info("IBKR Flex statement requested (reference {}, period {}..{})", referenceCode, fromDate ?: "query default", toDate ?: "")

        delay(props.initialPollDelay.toMillis())
        val pollParams = mapOf("q" to referenceCode, "t" to credentials.token, "v" to "3")
        return withRetries("GetStatement", props.maxPollAttempts) {
            when (val response = call("GetStatement", pollParams)) {
                is FlexResponse.Statement -> response.xml
                is FlexResponse.Failure -> throw response.toException()
                is FlexResponse.Accepted -> throw IbkrFlexException(null, "GetStatement returned an unexpected reference code", false)
            }
        }.also { log.info("IBKR Flex statement {} received ({} chars)", referenceCode, it.length) }
    }

    private fun statementNotAvailable(fromDate: LocalDate?, toDate: LocalDate?) = IbkrFlexException(
        STATEMENT_NOT_AVAILABLE,
        "IBKR Flex error 1003: Statement is not available for " +
            (if (fromDate != null) "$fromDate..$toDate" else "the Flex query's own period") +
            ". Check that: the Flex query or token wasn't created in the last ~15 minutes (IBKR needs time to activate them); " +
            "the query ID is right; the query's period and account have data. Periods ending today or later are not available yet.",
        retryable = false,
    )

    private suspend fun call(endpoint: String, params: Map<String, String>): FlexResponse {
        val body = limiter.withPermit { http.get("${props.baseUrl.trimEnd('/')}/$endpoint", params) }
        return FlexResponseParser.parse(body)
    }

    private suspend fun <T> withRetries(operation: String, maxAttempts: Int, block: suspend () -> T): T {
        var backoff = props.initialPollDelay.toMillis()
        var attempt = 1
        while (true) {
            try {
                return block()
            } catch (e: IbkrFlexException) {
                if (!e.retryable) throw e
                if (attempt >= maxAttempts) {
                    throw IbkrFlexException(e.code, "IBKR $operation did not succeed after $attempt attempts (last: ${e.message})", retryable = false)
                }
                log.debug("IBKR {} attempt {} failed ({}); retrying in {} ms", operation, attempt, e.message, backoff)
                delay(backoff)
                backoff = minOf(backoff * 3 / 2, props.maxRetryDelay.toMillis())
                attempt++
            }
        }
    }
}
