package com.tradedash.application.port.outbound

import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.Flow

interface BrokerAccountRepositoryPort {
    suspend fun save(account: BrokerAccount): BrokerAccount
    suspend fun findById(id: AccountId): BrokerAccount?
    fun findAll(): Flow<BrokerAccount>
}
