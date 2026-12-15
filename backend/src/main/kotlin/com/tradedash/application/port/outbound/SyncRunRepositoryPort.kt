package com.tradedash.application.port.outbound

import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.Flow

interface SyncRunRepositoryPort {
    /** Upsert by id. */
    suspend fun save(run: SyncRun): SyncRun
    /** Most recent first. */
    fun findRecent(accountId: AccountId, limit: Int): Flow<SyncRun>
}
