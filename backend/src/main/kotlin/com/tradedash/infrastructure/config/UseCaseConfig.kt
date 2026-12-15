package com.tradedash.infrastructure.config

import com.tradedash.application.port.inbound.GetDashboardMetricsUseCase
import com.tradedash.application.port.inbound.GetOpenPositionsUseCase
import com.tradedash.application.port.inbound.GetTradesUseCase
import com.tradedash.application.port.inbound.ManageBrokerCredentialsUseCase
import com.tradedash.application.port.inbound.ManageUsersUseCase
import com.tradedash.application.port.inbound.RebuildClosedTradesUseCase
import com.tradedash.application.port.inbound.RegisterBrokerAccountUseCase
import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.application.port.outbound.CashTransactionRepositoryPort
import com.tradedash.application.port.outbound.ClosedTradeRepositoryPort
import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.application.port.outbound.FxRatePort
import com.tradedash.application.port.outbound.PasswordHasherPort
import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.application.port.outbound.UserRepositoryPort
import com.tradedash.application.usecase.BrokerAccountQueryService
import com.tradedash.application.usecase.BrokerCredentialsService
import com.tradedash.application.usecase.GetDashboardMetricsService
import com.tradedash.application.usecase.GetOpenPositionsService
import com.tradedash.application.usecase.GetTradesService
import com.tradedash.application.usecase.RebuildClosedTradesService
import com.tradedash.application.usecase.RegisterBrokerAccountService
import com.tradedash.application.usecase.SyncAllAccountsService
import com.tradedash.application.usecase.SyncBrokerService
import com.tradedash.application.usecase.UserService
import com.tradedash.domain.service.FifoTradeMatcher
import com.tradedash.domain.service.MetricsEngine
import com.tradedash.infrastructure.adapter.outbound.fx.UnconfiguredFxRateAdapter
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Wires framework-free use cases to their adapters. The only place application services become Spring beans. */
@Configuration(proxyBeanMethods = false)
class UseCaseConfig {

    @Bean fun clock(): Clock = Clock.systemUTC()
    @Bean fun fifoTradeMatcher(): FifoTradeMatcher = FifoTradeMatcher()
    @Bean fun metricsEngine(): MetricsEngine = MetricsEngine()

    /** Replace with a real adapter bean (e.g. ECB rates) — then delete this. */
    @Bean fun fxRatePort(): FxRatePort = UnconfiguredFxRateAdapter()

    @Bean
    fun registerBrokerAccountUseCase(accounts: BrokerAccountRepositoryPort, clock: Clock): RegisterBrokerAccountUseCase =
        RegisterBrokerAccountService(accounts, clock)

    @Bean
    fun brokerAccountQueryService(accounts: BrokerAccountRepositoryPort, syncRuns: SyncRunRepositoryPort): BrokerAccountQueryService =
        BrokerAccountQueryService(accounts, syncRuns)

    @Bean
    fun manageUsersUseCase(users: UserRepositoryPort, hasher: PasswordHasherPort, clock: Clock): ManageUsersUseCase =
        UserService(users, hasher, clock)

    @Bean
    fun rebuildClosedTradesUseCase(
        accounts: BrokerAccountRepositoryPort,
        executions: ExecutionRepositoryPort,
        closedTrades: ClosedTradeRepositoryPort,
        matcher: FifoTradeMatcher,
    ): RebuildClosedTradesUseCase = RebuildClosedTradesService(accounts, executions, closedTrades, matcher)

    @Bean
    fun syncBrokerUseCase(
        accounts: BrokerAccountRepositoryPort,
        brokerReports: ObjectProvider<BrokerReportPort>,
        executions: ExecutionRepositoryPort,
        cashTransactions: CashTransactionRepositoryPort,
        syncRuns: SyncRunRepositoryPort,
        credentials: BrokerCredentialsRepositoryPort,
        fxRates: FxRatePort,
        rebuild: RebuildClosedTradesUseCase,
        clock: Clock,
    ): SyncBrokerUseCase = SyncBrokerService(
        accounts, brokerReports.orderedStream().toList(), executions, cashTransactions, syncRuns, credentials, fxRates, rebuild, clock,
    )

    @Bean
    fun manageBrokerCredentialsUseCase(
        accounts: BrokerAccountRepositoryPort,
        credentials: BrokerCredentialsRepositoryPort,
        clock: Clock,
    ): ManageBrokerCredentialsUseCase = BrokerCredentialsService(accounts, credentials, clock)

    @Bean
    fun syncAllAccountsUseCase(accounts: BrokerAccountRepositoryPort, syncBroker: SyncBrokerUseCase): SyncAllAccountsUseCase =
        SyncAllAccountsService(accounts, syncBroker)

    @Bean
    fun getDashboardMetricsUseCase(
        accounts: BrokerAccountRepositoryPort,
        closedTrades: ClosedTradeRepositoryPort,
        cashTransactions: CashTransactionRepositoryPort,
        metricsEngine: MetricsEngine,
    ): GetDashboardMetricsUseCase = GetDashboardMetricsService(accounts, closedTrades, cashTransactions, metricsEngine)

    @Bean
    fun getTradesUseCase(accounts: BrokerAccountRepositoryPort, closedTrades: ClosedTradeRepositoryPort): GetTradesUseCase =
        GetTradesService(accounts, closedTrades)

    @Bean
    fun getOpenPositionsUseCase(
        accounts: BrokerAccountRepositoryPort,
        executions: ExecutionRepositoryPort,
        matcher: FifoTradeMatcher,
    ): GetOpenPositionsUseCase = GetOpenPositionsService(accounts, executions, matcher)
}
