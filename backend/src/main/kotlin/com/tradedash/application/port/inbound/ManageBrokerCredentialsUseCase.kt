package com.tradedash.application.port.inbound

import com.tradedash.domain.valueobject.AccountId
import java.time.Instant
import java.time.LocalDate

/** Store, inspect and remove broker credentials. The token is write-only: nothing here returns it. */
interface ManageBrokerCredentialsUseCase {
    suspend fun save(command: SaveBrokerCredentialsCommand): CredentialsStatus

    /** null when the account has no credentials. @throws com.tradedash.application.AccountNotFoundException */
    suspend fun status(accountId: AccountId): CredentialsStatus?

    /** @return true if credentials existed. @throws com.tradedash.application.AccountNotFoundException */
    suspend fun delete(accountId: AccountId): Boolean
}

data class SaveBrokerCredentialsCommand(
    val accountId: AccountId,
    val token: String,
    val queryId: String?,
    val tokenExpiresOn: LocalDate,
) {
    override fun toString() =
        "SaveBrokerCredentialsCommand(accountId=$accountId, token=****, queryId=$queryId, tokenExpiresOn=$tokenExpiresOn)"
}

data class CredentialsStatus(
    val accountId: AccountId,
    /** e.g. "****1234" */
    val tokenHint: String,
    val queryId: String?,
    val tokenExpiresOn: LocalDate,
    val expired: Boolean,
    /** Negative once expired. */
    val daysUntilExpiry: Long,
    /** True within [EXPIRY_WARNING_DAYS] of the expiry date (and once expired). */
    val expiresSoon: Boolean,
    val updatedAt: Instant,
) {
    companion object {
        const val EXPIRY_WARNING_DAYS = 14L
    }
}
