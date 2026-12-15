package com.tradedash.application.port.outbound

import com.tradedash.domain.model.CashTransaction
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.flow.Flow

interface CashTransactionRepositoryPort {
    /** Idempotent on (broker, externalId); returns the number of rows actually inserted. */
    suspend fun insertIfAbsent(transactions: List<CashTransaction>): Int
    fun find(accountIds: Set<AccountId>, range: DateRange?): Flow<CashTransaction>
}
