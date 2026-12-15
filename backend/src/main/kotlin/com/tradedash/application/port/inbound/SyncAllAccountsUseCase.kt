package com.tradedash.application.port.inbound

import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.DateRange

/** Syncs every registered account that can be synced; the rest are reported as skipped with a reason. */
interface SyncAllAccountsUseCase {
    suspend fun syncAll(range: DateRange?): SyncAllResult
}

data class SyncAllResult(
    /** One run per account that was synced (SUCCEEDED or FAILED). */
    val runs: List<SyncRun>,
    val skipped: List<SkippedSync>,
)

data class SkippedSync(val accountId: AccountId, val reason: SkipReason, val message: String)

enum class SkipReason {
    /** No report adapter for the broker yet (e.g. Trading 212). */
    BROKER_NOT_SUPPORTED,
    NO_CREDENTIALS,
    TOKEN_EXPIRED,
    CREDENTIALS_UNREADABLE,
    ALREADY_RUNNING,
}
