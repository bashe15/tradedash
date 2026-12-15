package com.tradedash.infrastructure.adapter.outbound.ibkr

import java.time.Duration

internal fun fixture(name: String): String =
    requireNotNull(IbkrTestSupport::class.java.getResource("/fixtures/ibkr/$name")) { "missing fixture $name" }.readText()

internal object IbkrTestSupport {
    const val TOKEN = "SECRET-TOKEN-123"

    val CREDS = FlexCredentials(TOKEN, "987654")

    fun props(timezone: String = "America/New_York", maxPollAttempts: Int = 5) = IbkrProperties(
        timezone = timezone,
        initialPollDelay = Duration.ofSeconds(5), maxRetryDelay = Duration.ofSeconds(30),
        maxSendAttempts = 3, maxPollAttempts = maxPollAttempts,
    )

    fun accepted(ref: String = "1234567890") = """
        <FlexStatementResponse timestamp="06 January, 2025 09:00 AM EST">
        <Status>Success</Status>
        <ReferenceCode>$ref</ReferenceCode>
        <Url>https://ndcdyn.interactivebrokers.com/AccountManagement/FlexWebService/GetStatement</Url>
        </FlexStatementResponse>
    """.trimIndent()

    fun failure(code: Int, message: String, status: String = "Fail") = """
        <FlexStatementResponse timestamp="06 January, 2025 09:00 AM EST">
        <Status>$status</Status>
        <ErrorCode>$code</ErrorCode>
        <ErrorMessage>$message</ErrorMessage>
        </FlexStatementResponse>
    """.trimIndent()

    val IN_PROGRESS = failure(1019, "Statement generation in progress. Please try again shortly.", status = "Warn")
}

/** Records every call (with virtual timestamp) and answers from a script. */
internal class ScriptedFlexHttp(
    private val now: () -> Long,
    private val responder: (endpoint: String, params: Map<String, String>) -> String,
) : FlexHttpGateway {
    data class Call(val endpoint: String, val params: Map<String, String>, val atMillis: Long)
    val calls = mutableListOf<Call>()

    override suspend fun get(url: String, params: Map<String, String>): String {
        val endpoint = url.substringAfterLast('/')
        calls += Call(endpoint, params, now())
        return responder(endpoint, params)
    }
}
