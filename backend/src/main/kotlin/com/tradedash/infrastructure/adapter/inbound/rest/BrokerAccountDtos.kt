@file:UseSerializers(UuidSerializer::class, InstantSerializer::class, LocalDateSerializer::class)

package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.BrokerInfo
import com.tradedash.application.port.inbound.CredentialsStatus
import com.tradedash.application.port.inbound.SkipReason
import com.tradedash.application.port.inbound.SyncAllResult
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@Serializable
data class RegisterBrokerAccountRequest(
    val brokerType: BrokerType,
    val alias: String,
    /** ISO-4217 code, e.g. EUR. */
    val baseCurrency: String,
)

@Serializable
data class BrokerAccountResponse(
    val id: UUID,
    val brokerType: BrokerType,
    val alias: String,
    val baseCurrency: String,
    val createdAt: Instant,
) {
    companion object {
        fun of(a: BrokerAccount) = BrokerAccountResponse(a.id.value, a.brokerType, a.alias, a.baseCurrency.code, a.createdAt)
    }
}

/** Both dates inclusive, read as UTC calendar days. Leave both out to use the broker's default period. */
@Serializable
data class SyncRequest(val from: LocalDate? = null, val to: LocalDate? = null) {
    fun toRange(): DateRange? {
        if (from == null && to == null) return null
        require(from != null && to != null) { "Give both 'from' and 'to', or neither" }
        require(!to.isBefore(from)) { "'to' must not be before 'from'" }
        return DateRange(from.atStartOfDay(ZoneOffset.UTC).toInstant(), to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())
    }
}

@Serializable
data class SyncAllResponse(
    val runs: List<SyncRunResponse>,
    val skipped: List<SkippedSyncResponse>,
) {
    companion object {
        fun of(r: SyncAllResult) = SyncAllResponse(
            r.runs.map(SyncRunResponse::of),
            r.skipped.map { SkippedSyncResponse(it.accountId.value, it.reason, it.message) },
        )
    }
}

@Serializable
data class SkippedSyncResponse(val accountId: UUID, val reason: SkipReason, val message: String)

/** Field keys come from GET /api/brokers (the broker's credential fields). */
@Serializable
data class SaveCredentialsRequest(
    /** Secret fields, e.g. IBKR {"token": ...}, Trading 212 {"apiKey": ..., "apiSecret": ...}. Write-only: never returned. */
    val secrets: Map<String, String> = emptyMap(),
    /** Non-secret fields, e.g. IBKR {"queryId": ...}. */
    val settings: Map<String, String> = emptyMap(),
    /** Last day the credentials work. Required for brokers whose credentials expire (IBKR), else optional. */
    val expiresOn: LocalDate? = null,
) {
    override fun toString() = "SaveCredentialsRequest(secrets=${secrets.keys}, settings=$settings, expiresOn=$expiresOn)"
}

@Serializable
data class CredentialsResponse(
    val accountId: UUID,
    val brokerType: BrokerType,
    /** Masked hint per stored secret, e.g. {"token": "****ABCD"}. */
    val secretHints: Map<String, String>,
    val settings: Map<String, String>,
    val expiresOn: LocalDate?,
    val expired: Boolean,
    val daysUntilExpiry: Long?,
    val expiresSoon: Boolean,
    val updatedAt: Instant,
) {
    companion object {
        fun of(s: CredentialsStatus) = CredentialsResponse(
            s.accountId.value, s.brokerType, s.secretHints, s.settings, s.expiresOn,
            s.expired, s.daysUntilExpiry, s.expiresSoon, s.updatedAt,
        )
    }
}

@Serializable
data class CredentialFieldResponse(
    val key: String,
    val label: String,
    /** Secret fields go in `secrets` and are never returned; the others go in `settings`. */
    val secret: Boolean,
    val required: Boolean,
    val maxLength: Int,
    val help: String?,
)

@Serializable
data class BrokerResponse(
    val type: BrokerType,
    val displayName: String,
    val syncSupported: Boolean,
    val expiryRequired: Boolean,
    val expiryHelp: String?,
    val credentialFields: List<CredentialFieldResponse>,
) {
    companion object {
        fun of(b: BrokerInfo) = BrokerResponse(
            type = b.profile.broker,
            displayName = b.profile.displayName,
            syncSupported = b.syncSupported,
            expiryRequired = b.profile.expiryRequired,
            expiryHelp = b.profile.expiryHelp,
            credentialFields = b.profile.fields.map { CredentialFieldResponse(it.key, it.label, it.secret, it.required, it.maxLength, it.help) },
        )
    }
}

@Serializable
data class SyncRunResponse(
    val id: UUID,
    val accountId: UUID,
    val broker: BrokerType,
    val status: SyncStatus,
    val recordsFetched: Int,
    val recordsInserted: Int,
    val errorMessage: String?,
    val startedAt: Instant,
    val finishedAt: Instant?,
) {
    companion object {
        fun of(r: SyncRun) = SyncRunResponse(
            r.id.value, r.accountId.value, r.broker, r.status, r.recordsFetched, r.recordsInserted,
            r.errorMessage, r.startedAt, r.finishedAt,
        )
    }
}
