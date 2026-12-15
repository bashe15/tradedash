package com.tradedash.application.port.inbound

import com.tradedash.domain.valueobject.AccountId

interface RebuildClosedTradesUseCase {
    /** Re-runs FIFO matching over all executions of the account and replaces its closed trades. */
    suspend fun rebuild(accountId: AccountId): RebuildResult
}

data class RebuildResult(val executionsProcessed: Int, val closedTrades: Int, val openPositions: Int)
