@file:UseSerializers(UuidSerializer::class, InstantSerializer::class, LocalDateSerializer::class)

package com.tradedash.infrastructure.adapter.inbound.rest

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

@Serializable
data class SaveCredentialsRequest(
    /** IBKR: the Flex Web Service token. Write-only: never returned. */
    val token: String,
    /** IBKR: the Activity Flex Query ID (required for IBKR). */
    val queryId: String? = null,
    /** Last day the token works, as shown by IBKR when it was generated. */
    val tokenExpiresOn: LocalDate,
) {
    override fun toString() = "SaveCredentialsRequest(token=****, queryId=$queryId, tokenExpiresOn=$tokenExpiresOn)"
}

@Serializable
data class CredentialsResponse(
    val accountId: UUID,
    val tokenHint: String,
    val queryId: String?,
    val tokenExpiresOn: LocalDate,
    val expired: Boolean,
    val daysUntilExpiry: Long,
    val expiresSoon: Boolean,
    val updatedAt: Instant,
) {
    companion object {
        fun of(s: CredentialsStatus) = CredentialsResponse(
            s.accountId.value, s.tokenHint, s.queryId, s.tokenExpiresOn,
            s.expired, s.daysUntilExpiry, s.expiresSoon, s.updatedAt,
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
