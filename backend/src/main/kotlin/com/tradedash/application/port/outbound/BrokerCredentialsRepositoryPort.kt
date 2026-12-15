package com.tradedash.application.port.outbound

import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.valueobject.AccountId

/** Implementations must keep the token encrypted at rest. */
interface BrokerCredentialsRepositoryPort {
    /** Upsert by account. */
    suspend fun save(credentials: BrokerCredentials): BrokerCredentials
    suspend fun findByAccount(accountId: AccountId): BrokerCredentials?
    /** @return true if something was deleted. */
    suspend fun delete(accountId: AccountId): Boolean
}
