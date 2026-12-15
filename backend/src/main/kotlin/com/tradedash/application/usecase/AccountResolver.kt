package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.toList

/** Resolves an optional account selection (null = all) into concrete, existing accounts. */
internal class AccountResolver(private val accounts: BrokerAccountRepositoryPort) {
    suspend fun resolve(accountIds: Set<AccountId>?): List<BrokerAccount> =
        accountIds?.map { id -> accounts.findById(id) ?: throw AccountNotFoundException(id) }
            ?: accounts.findAll().toList()
}
