package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import java.time.Instant
import java.time.LocalDate

/** A broker API secret. Its toString() is masked, so it can't leak through logs or data-class printing. */
@JvmInline
value class SecretToken(val value: String) {
    init {
        require(value.isNotBlank()) { "Secret must not be blank" }
        require(value.length <= MAX_LENGTH) { "Secret must be at most $MAX_LENGTH characters" }
    }

    /** "****1234" for long secrets; short ones are fully hidden. */
    fun masked(): String = if (value.length >= 12) "****${value.takeLast(4)}" else "****"

    override fun toString(): String = masked()

    companion object {
        const val MAX_LENGTH = 512
    }
}

/**
 * How TradeDash signs in to a broker for one account. The keys of [secrets] and [settings] are the
 * [CredentialField] keys of the broker's [BrokerProfile], e.g. IBKR: secret `token`, setting `queryId`.
 */
data class BrokerCredentials(
    val accountId: AccountId,
    /** Encrypted at rest, never returned. */
    val secrets: Map<String, SecretToken>,
    /** Plain values that aren't secret. */
    val settings: Map<String, String>,
    /** Last day the credentials work, or null when the broker's credentials don't expire. */
    val expiresOn: LocalDate?,
    val updatedAt: Instant,
) {
    init {
        require(secrets.isNotEmpty()) { "Credentials need at least one secret" }
    }

    /** @throws IllegalStateException when the secret isn't stored (a broker adapter asking for a field its profile lacks). */
    fun secret(key: String): SecretToken = secrets[key] ?: throw IllegalStateException("No '$key' stored for account $accountId")

    fun setting(key: String): String? = settings[key]

    fun isExpired(today: LocalDate): Boolean = expiresOn != null && today.isAfter(expiresOn)

    override fun toString() =
        "BrokerCredentials(accountId=$accountId, secrets=${secrets.keys}, settings=$settings, expiresOn=$expiresOn, updatedAt=$updatedAt)"
}
