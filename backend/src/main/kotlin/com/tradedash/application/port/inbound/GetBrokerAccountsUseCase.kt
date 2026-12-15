package com.tradedash.application.port.inbound

import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId

interface GetBrokerAccountsUseCase {
    suspend fun list(): List<BrokerAccount>

    /** @throws com.tradedash.application.AccountNotFoundException */
    suspend fun get(id: AccountId): BrokerAccount
}
