package com.tradedash.application.port.outbound

import com.tradedash.application.port.TradeFilter
import com.tradedash.domain.model.ClosedTrade
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.Flow

interface ClosedTradeRepositoryPort {
    /** Atomically replaces all closed trades of an account (FIFO results are recomputed as a whole). */
    suspend fun replaceForAccount(accountId: AccountId, trades: List<ClosedTrade>)

    /** Ordered by exitTime ascending. [TradeFilter.accountIds] is always resolved (non-null) here. */
    fun find(filter: TradeFilter): Flow<ClosedTrade>
}
