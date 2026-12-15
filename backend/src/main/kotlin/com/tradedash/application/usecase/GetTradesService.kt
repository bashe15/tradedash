package com.tradedash.application.usecase

import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.inbound.GetTradesUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.domain.model.ClosedTrade
import kotlinx.coroutines.flow.toList

class GetTradesService(
    accounts: BrokerAccountRepositoryPort,
    private val closedTrades: ClosedTradeRepositoryPort,
) : GetTradesUseCase {

    private val accountResolver = AccountResolver(accounts)

    override suspend fun getTrades(filter: TradeFilter): List<ClosedTrade> {
        val ids = accountResolver.resolve(filter.accountIds).map { it.id }.toSet()
        if (ids.isEmpty()) return emptyList()
        val limit = (filter.limit ?: DEFAULT_LIMIT).coerceAtMost(MAX_LIMIT)
        return closedTrades.find(filter.copy(accountIds = ids, limit = limit)).toList()
    }

    companion object {
        const val DEFAULT_LIMIT = 100
        const val MAX_LIMIT = 1000
    }
}
