package com.tradedash.application.port.inbound

import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId

interface GetSyncRunsUseCase {
    /** Most recent first. @throws com.tradedash.application.AccountNotFoundException */
    suspend fun recent(accountId: AccountId, limit: Int): List<SyncRun>
}
