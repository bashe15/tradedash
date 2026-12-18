package com.tradedash.infrastructure.logging

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.server.application.install
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.slf4j.MDC
import java.util.UUID

class CorrelationIdTest {

    /** The same plugins as ApplicationSetup; the route echoes what a log line in a handler would see in the MDC. */
    private fun app(block: suspend io.ktor.server.testing.ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            installCorrelationId()
            install(CallLogging) { callIdMdc(CORRELATION_ID_MDC_KEY) }
            routing {
                get("/api/echo") {
                    delay(10) // the MDC must survive a suspension, like a database call
                    call.respondText(MDC.get(CORRELATION_ID_MDC_KEY) ?: "none")
                }
            }
        }
        block()
    }

    @Test fun `a new id is generated, put in the MDC and returned in the header`() = app {
        val response = client.get("/api/echo")
        val id = response.headers[CORRELATION_ID_HEADER]
        assertNotNull(id)
        UUID.fromString(id)
        assertEquals(id, response.bodyAsText())
    }

    @Test fun `the caller's id is reused`() = app {
        val response = client.get("/api/echo") { header(CORRELATION_ID_HEADER, "frontend-123") }
        assertEquals("frontend-123", response.headers[CORRELATION_ID_HEADER])
        assertEquals("frontend-123", response.bodyAsText())
    }

    @Test fun `an unsafe id is replaced with a new one`() = app {
        val response = client.get("/api/echo") { header(CORRELATION_ID_HEADER, "evil value\" injected=1") }
        val id = response.headers[CORRELATION_ID_HEADER]!!
        assertFalse("evil" in id)
        UUID.fromString(id)
    }

    @Test fun `validation`() {
        assertTrue(isValidCorrelationId("abc-DEF_1.2:3"))
        assertFalse(isValidCorrelationId(""))
        assertFalse(isValidCorrelationId("a b"))
        assertFalse(isValidCorrelationId("a".repeat(129)))
    }

    @Test fun `background work gets a prefixed id that survives suspension and is removed afterwards`() = runTest {
        val seen = withNewCorrelationId("sync") {
            val before = MDC.get(CORRELATION_ID_MDC_KEY)
            yield()
            delay(10)
            assertEquals(before, MDC.get(CORRELATION_ID_MDC_KEY))
            before
        }
        assertTrue(seen.startsWith("sync-"), seen)
        assertNull(MDC.get(CORRELATION_ID_MDC_KEY))
    }
}
