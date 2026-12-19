package com.tradedash.application.usecase

import com.tradedash.application.port.inbound.GetOpenPositionsUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.application.port.outbound.PositionMarkRepositoryPort
import com.tradedash.domain.model.ValuedPosition
import com.tradedash.domain.service.FifoTradeMatcher
import com.tradedash.domain.valueobject.AccountId
import kotlinx.coroutines.flow.toList

/**
 * Open positions are derived on demand from executions (the remaining FIFO lots) and valued at the mark
 * price the broker reported on the last sync.
 */
class GetOpenPositionsService(
    accounts: BrokerAccountRepositoryPort,
    private val executions: ExecutionRepositoryPort,
    private val marks: PositionMarkRepositoryPort,
    private val matcher: FifoTradeMatcher = FifoTradeMatcher(),
) : GetOpenPositionsUseCase {

    private val accountResolver = AccountResolver(accounts)

    override suspend fun getOpenPositions(accountIds: Set<AccountId>?): List<ValuedPosition> {
        val accounts = accountResolver.resolve(accountIds)
        val open = accounts.flatMap { account -> matcher.match(executions.findByAccount(account.id).toList()).openPositions }
        val markByInstrument = marks.findByAccounts(accounts.map { it.id }).associateBy { it.accountId to it.ticker }
        return open.map { ValuedPosition(it, markByInstrument[it.accountId to it.ticker]) }
    }
}
