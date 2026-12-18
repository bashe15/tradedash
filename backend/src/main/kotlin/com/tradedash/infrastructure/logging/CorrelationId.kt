package com.tradedash.infrastructure.logging

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.callid.CallId
import kotlinx.coroutines.slf4j.MDCContext
import kotlinx.coroutines.withContext
import org.slf4j.MDC
import java.util.UUID

/**
 * Correlation IDs tie together every log line written for one HTTP request or one scheduled sync.
 * They are in the MDC under [CORRELATION_ID_MDC_KEY], which logback.xml prints on each line.
 */
const val CORRELATION_ID_MDC_KEY = "correlationId"

/** Read from the request when a caller (proxy, frontend, script) already has one, and always echoed in the response. */
const val CORRELATION_ID_HEADER = "X-Request-Id"

private const val MAX_LENGTH = 128
private val ALLOWED = Regex("[A-Za-z0-9._:-]+")

fun newCorrelationId(): String = UUID.randomUUID().toString()

/** An ID taken from a request header goes into every log line, so only short, plain values are accepted. */
fun isValidCorrelationId(id: String): Boolean = id.length <= MAX_LENGTH && ALLOWED.matches(id)

/**
 * Gives each call a correlation ID: the caller's `X-Request-Id` if it is valid, otherwise a new UUID.
 * The ID is returned in the `X-Request-Id` response header; CallLogging puts it in the MDC (see `callIdMdc`).
 */
fun Application.installCorrelationId() {
    install(CallId) {
        retrieveFromHeader(CORRELATION_ID_HEADER)
        generate { newCorrelationId() }
        verify(::isValidCorrelationId)
        replyToHeader(CORRELATION_ID_HEADER)
    }
}

/** Runs [block] with a fresh correlation ID (with a [prefix] saying where it came from) in the MDC, also across suspension points. */
suspend fun <T> withNewCorrelationId(prefix: String, block: suspend () -> T): T {
    val context = (MDC.getCopyOfContextMap() ?: emptyMap()) + (CORRELATION_ID_MDC_KEY to "$prefix-${newCorrelationId()}")
    return withContext(MDCContext(context)) { block() }
}
