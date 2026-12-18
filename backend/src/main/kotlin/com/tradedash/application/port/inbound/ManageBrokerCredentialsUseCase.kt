package com.tradedash.application.port.inbound

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import java.time.Instant
import java.time.LocalDate

/** Store, inspect and remove broker credentials. Secrets are write-only: nothing here returns them. */
interface ManageBrokerCredentialsUseCase {
    /** Replaces whatever was stored. @throws IllegalArgumentException when the fields don't match the broker's profile */
    suspend fun save(command: SaveBrokerCredentialsCommand): CredentialsStatus

    /** null when the account has no credentials. @throws com.tradedash.application.AccountNotFoundException */
    suspend fun status(accountId: AccountId): CredentialsStatus?

    /** @return true if credentials existed. @throws com.tradedash.application.AccountNotFoundException */
    suspend fun delete(accountId: AccountId): Boolean
}

/** Field keys come from the broker's [com.tradedash.domain.model.BrokerProfile]. */
data class SaveBrokerCredentialsCommand(
    val accountId: AccountId,
    val secrets: Map<String, String>,
    val settings: Map<String, String> = emptyMap(),
    val expiresOn: LocalDate? = null,
) {
    override fun toString() =
        "SaveBrokerCredentialsCommand(accountId=$accountId, secrets=${secrets.keys}, settings=$settings, expiresOn=$expiresOn)"
}

data class CredentialsStatus(
    val accountId: AccountId,
    val brokerType: BrokerType,
    /** Masked hint per stored secret, e.g. token -> "****1234". */
    val secretHints: Map<String, String>,
    val settings: Map<String, String>,
    val expiresOn: LocalDate?,
    val expired: Boolean,
    /** Negative once expired; null when the credentials don't expire. */
    val daysUntilExpiry: Long?,
    /** True within [EXPIRY_WARNING_DAYS] of the expiry date (and once expired). */
    val expiresSoon: Boolean,
    val updatedAt: Instant,
) {
    companion object {
        const val EXPIRY_WARNING_DAYS = 14L
    }
}
