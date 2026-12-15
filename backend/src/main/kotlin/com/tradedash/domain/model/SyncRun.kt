package com.tradedash.domain.model

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.SyncRunId
import java.time.Instant

enum class SyncStatus { RUNNING, SUCCEEDED, FAILED }

/** Audit record of one ingestion run. Immutable; state transitions return new instances. */
data class SyncRun(
    val id: SyncRunId,
    val accountId: AccountId,
    val broker: BrokerType,
    val status: SyncStatus,
    val recordsFetched: Int,
    val recordsInserted: Int,
    val errorMessage: String?,
    val startedAt: Instant,
    val finishedAt: Instant?,
) {
    fun succeed(recordsFetched: Int, recordsInserted: Int, at: Instant): SyncRun {
        check(status == SyncStatus.RUNNING) { "Cannot complete sync run $id in status $status" }
        require(recordsFetched >= 0 && recordsInserted in 0..recordsFetched) { "Invalid record counts" }
        return copy(status = SyncStatus.SUCCEEDED, recordsFetched = recordsFetched, recordsInserted = recordsInserted, finishedAt = at)
    }

    fun fail(message: String, at: Instant): SyncRun {
        check(status == SyncStatus.RUNNING) { "Cannot fail sync run $id in status $status" }
        return copy(status = SyncStatus.FAILED, errorMessage = message.take(2000), finishedAt = at)
    }

    companion object {
        fun start(accountId: AccountId, broker: BrokerType, at: Instant): SyncRun = SyncRun(
            id = SyncRunId.random(), accountId = accountId, broker = broker, status = SyncStatus.RUNNING,
            recordsFetched = 0, recordsInserted = 0, errorMessage = null, startedAt = at, finishedAt = null,
        )
    }
}
