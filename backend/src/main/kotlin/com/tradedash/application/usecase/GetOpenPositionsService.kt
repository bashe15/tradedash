package com.tradedash.application.usecase

import com.tradedash.application.port.inbound.GetOpenPositionsUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.domain.model.OpenPosition
import com.tradedash.domain.service.FifoTradeMatcher
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.toList

/** Open positions are derived on demand from executions (the remaining FIFO lots). */
class GetOpenPositionsService(
    accounts: BrokerAccountRepositoryPort,
    private val executions: ExecutionRepositoryPort,
    private val matcher: FifoTradeMatcher = FifoTradeMatcher(),
) : GetOpenPositionsUseCase {

    private val accountResolver = AccountResolver(accounts)

    override suspend fun getOpenPositions(accountIds: Set<AccountId>?): List<OpenPosition> =
        accountResolver.resolve(accountIds).flatMap { account ->
            matcher.match(executions.findByAccount(account.id).toList()).openPositions
        }
}
