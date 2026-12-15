package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import java.time.Instant
import java.time.LocalDate

/** A broker API secret. Its toString() is masked, so it can't leak through logs or data-class printing. */
@JvmInline
value class SecretToken(val value: String) {
    init {
        require(value.isNotBlank()) { "Token must not be blank" }
        require(value.length <= 512) { "Token must be at most 512 characters" }
    }

    /** "****1234" for long tokens; short tokens are fully hidden. */
    fun masked(): String = if (value.length >= 12) "****${value.takeLast(4)}" else "****"

    override fun toString(): String = masked()
}

/**
 * How TradeDash signs in to a broker for one account.
 * IBKR: [token] = Flex Web Service token, [queryId] = Activity Flex Query id (covering one IBKR account).
 */
data class BrokerCredentials(
    val accountId: AccountId,
    val token: SecretToken,
    val queryId: String?,
    /** Last day the token works (IBKR shows this date when the token is generated). */
    val tokenExpiresOn: LocalDate,
    val updatedAt: Instant,
) {
    init {
        queryId?.let { require(it.isNotBlank() && it.length <= 64) { "Query id must be 1-64 characters" } }
    }

    fun isExpired(today: LocalDate): Boolean = today.isAfter(tokenExpiresOn)
}
