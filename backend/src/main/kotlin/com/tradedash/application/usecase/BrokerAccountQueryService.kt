package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.port.inbound.GetBrokerAccountsUseCase
import com.tradedash.application.port.inbound.GetSyncRunsUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.toList

class BrokerAccountQueryService(
    private val accounts: BrokerAccountRepositoryPort,
    private val syncRuns: SyncRunRepositoryPort,
) : GetBrokerAccountsUseCase, GetSyncRunsUseCase {

    override suspend fun list(): List<BrokerAccount> = accounts.findAll().toList().sortedBy { it.createdAt }

    override suspend fun get(id: AccountId): BrokerAccount = accounts.findById(id) ?: throw AccountNotFoundException(id)

    override suspend fun recent(accountId: AccountId, limit: Int): List<SyncRun> {
        require(limit in 1..MAX_LIMIT) { "limit must be between 1 and $MAX_LIMIT" }
        get(accountId)
        return syncRuns.findRecent(accountId, limit).toList()
    }

    companion object {
        const val MAX_LIMIT = 100
    }
}
