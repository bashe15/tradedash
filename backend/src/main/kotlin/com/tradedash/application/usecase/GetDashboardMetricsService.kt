package com.tradedash.application.usecase

import com.tradedash.application.MixedBaseCurrencyException
import com.tradedash.application.NoBrokerAccountsException
import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.inbound.DashboardQuery
import com.tradedash.application.port.inbound.GetDashboardMetricsUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.CashTransactionRepositoryPort
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.domain.service.MetricsEngine
import com.tradedash.domain.service.PortfolioMetrics
import kotlinx.coroutines.flow.toList

class GetDashboardMetricsService(
    accounts: BrokerAccountRepositoryPort,
    private val closedTrades: ClosedTradeRepositoryPort,
    private val cashTransactions: CashTransactionRepositoryPort,
    private val metricsEngine: MetricsEngine = MetricsEngine(),
) : GetDashboardMetricsUseCase {

    private val accountResolver = AccountResolver(accounts)

    override suspend fun getMetrics(query: DashboardQuery): PortfolioMetrics {
        val selected = accountResolver.resolve(query.accountIds)
        if (selected.isEmpty()) throw NoBrokerAccountsException()
        val currencies = selected.map { it.baseCurrency }.toSet()
        if (currencies.size > 1) throw MixedBaseCurrencyException(currencies)

        val ids = selected.map { it.id }.toSet()
        val trades = closedTrades.find(TradeFilter(accountIds = ids, range = query.range)).toList()
        val cash = cashTransactions.find(ids, query.range).toList()
        return metricsEngine.compute(trades, cash, currencies.single(), query.zone)
    }
}
