package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.port.inbound.RebuildClosedTradesUseCase
import com.tradedash.application.port.inbound.RebuildResult
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.domain.service.FifoTradeMatcher
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.toList

class RebuildClosedTradesService(
    private val accounts: BrokerAccountRepositoryPort,
    private val executions: ExecutionRepositoryPort,
    private val closedTrades: ClosedTradeRepositoryPort,
    private val matcher: FifoTradeMatcher = FifoTradeMatcher(),
) : RebuildClosedTradesUseCase {

    override suspend fun rebuild(accountId: AccountId): RebuildResult {
        accounts.findById(accountId) ?: throw AccountNotFoundException(accountId)
        val all = executions.findByAccount(accountId).toList()
        val result = matcher.match(all)
        closedTrades.replaceForAccount(accountId, result.closedTrades)
        return RebuildResult(all.size, result.closedTrades.size, result.openPositions.size)
    }
}
