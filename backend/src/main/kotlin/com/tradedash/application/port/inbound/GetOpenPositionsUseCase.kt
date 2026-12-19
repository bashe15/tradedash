package com.tradedash.application.port.inbound

import com.tradedash.domain.model.ValuedPosition
import com.tradedash.domain.valueobject.AccountId

interface GetOpenPositionsUseCase {
    /** Open positions with the broker's latest mark price, when it reported one. [accountIds] null = all accounts. */
    suspend fun getOpenPositions(accountIds: Set<AccountId>? = null): List<ValuedPosition>
}
