package com.tradedash.application.port.outbound

import com.tradedash.domain.model.Execution
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.Flow

interface ExecutionRepositoryPort {
    /** Idempotent on (broker, externalId); returns the number of rows actually inserted. */
    suspend fun insertIfAbsent(executions: List<Execution>): Int
    fun findByAccount(accountId: AccountId): Flow<Execution>
}
