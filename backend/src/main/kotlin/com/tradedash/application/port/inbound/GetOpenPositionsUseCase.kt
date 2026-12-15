package com.tradedash.application.port.inbound

import com.tradedash.domain.model.OpenPosition
import com.tradedash.domain.valueobject.AccountId

interface GetOpenPositionsUseCase {
    /** [accountIds] null = all accounts. */
    suspend fun getOpenPositions(accountIds: Set<AccountId>? = null): List<OpenPosition>
}
