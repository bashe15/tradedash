package com.tradedash.infrastructure.config

import com.tradedash.application.port.inbound.GetBrokerAccountsUseCase
import com.tradedash.application.port.inbound.GetDashboardMetricsUseCase
import com.tradedash.application.port.inbound.GetOpenPositionsUseCase
import com.tradedash.application.port.inbound.GetSyncRunsUseCase
import com.tradedash.application.port.inbound.GetTradesUseCase
import com.tradedash.application.port.inbound.ListBrokersUseCase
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
import com.tradedash.application.port.outbound.PositionMarkRepositoryPort
import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.application.port.outbound.UserRepositoryPort
import com.tradedash.application.usecase.BrokerAccountQueryService
import com.tradedash.application.usecase.BrokerCatalogService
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
import com.tradedash.infrastructure.adapter.inbound.scheduler.BrokerSyncScheduler
import com.tradedash.infrastructure.adapter.outbound.fx.UnconfiguredFxRateAdapter
import com.tradedash.infrastructure.adapter.outbound.ibkr.FlexHttpGateway
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrActivityMapper
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrBrokerReportAdapter
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrFlexClient
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrFlexStatementParser
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrProperties
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrRateLimiter
import com.tradedash.infrastructure.adapter.outbound.ibkr.KtorFlexHttpGateway
import com.tradedash.infrastructure.adapter.outbound.ibkr.ibkrHttpClient
import com.tradedash.infrastructure.adapter.outbound.trading212.KtorTrading212HttpGateway
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212BrokerReportAdapter
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212Client
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212HttpGateway
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212RateLimiter
import com.tradedash.infrastructure.adapter.outbound.trading212.trading212HttpClient
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedBrokerAccountRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedBrokerCredentialsRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedCashTransactionRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedClosedTradeRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedExecutionRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedSyncRunRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedPositionMarkRepository
import com.tradedash.infrastructure.adapter.outbound.persistence.ExposedUserRepository
import com.tradedash.infrastructure.security.BCryptPasswordHasher
import com.tradedash.infrastructure.security.SecretCipher
import com.tradedash.infrastructure.security.SecurityProperties
import io.ktor.client.HttpClient
import io.r2dbc.pool.ConnectionPool
import org.koin.core.module.Module
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.onClose
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.withOptions
import org.koin.core.qualifier.named
import org.koin.dsl.binds
import org.koin.dsl.module
import java.time.Clock

/*
 * Dependency injection with Koin. This is the only place that knows which adapter implements which port:
 * the domain and application layers never see Koin, Ktor or Exposed.
 *
 *   appModules(config)                    production wiring
 *   appModules(config, brokers = listOf(myFakeBrokerModule))   tests swap the broker adapters
 */

fun appModules(config: AppConfig, brokers: List<Module> = defaultBrokerModules): List<Module> =
    listOf(configModule(config), persistenceModule, securityModule, applicationModule, schedulerModule) + brokers

/** Every broker with an adapter. Each module contributes one (qualified) [BrokerReportPort]. */
val defaultBrokerModules: List<Module> get() = listOf(ibkrModule, trading212Module)

fun configModule(config: AppConfig) = module {
    single { config }
    single { config.database }
    single { config.security }
    single { config.schedule }
    single { config.ibkr }
    single { config.trading212 }
    single<Clock> { Clock.systemUTC() }
}

val persistenceModule = module {
    single { createConnectionPool(get()) } withOptions { onClose { it?.dispose() } }
    single { connectDatabase(get<ConnectionPool>(), get()) }

    singleOf(::ExposedBrokerAccountRepository) { bind<BrokerAccountRepositoryPort>() }
    singleOf(::ExposedExecutionRepository) { bind<ExecutionRepositoryPort>() }
    singleOf(::ExposedCashTransactionRepository) { bind<CashTransactionRepositoryPort>() }
    singleOf(::ExposedClosedTradeRepository) { bind<ClosedTradeRepositoryPort>() }
    singleOf(::ExposedSyncRunRepository) { bind<SyncRunRepositoryPort>() }
    singleOf(::ExposedBrokerCredentialsRepository) { bind<BrokerCredentialsRepositoryPort>() }
    singleOf(::ExposedUserRepository) { bind<UserRepositoryPort>() }
    singleOf(::ExposedPositionMarkRepository) { bind<PositionMarkRepositoryPort>() }
}

/** The app refuses to start without a valid CREDENTIALS_ENCRYPTION_KEY (SecretCipher checks it). */
val securityModule = module {
    single { SecretCipher(get<SecurityProperties>().credentialsKey) }
    single<PasswordHasherPort> { BCryptPasswordHasher() }
}

/** Use cases (framework-free classes from application/) and the pure domain services they need. */
val applicationModule = module {
    singleOf(::FifoTradeMatcher)
    singleOf(::MetricsEngine)
    /** Replace with a real adapter (e.g. ECB rates). */
    single<FxRatePort> { UnconfiguredFxRateAdapter() }

    singleOf(::RegisterBrokerAccountService) { bind<RegisterBrokerAccountUseCase>() }
    single { BrokerAccountQueryService(get(), get()) } binds arrayOf(GetBrokerAccountsUseCase::class, GetSyncRunsUseCase::class)
    singleOf(::UserService) { bind<ManageUsersUseCase>() }
    singleOf(::RebuildClosedTradesService) { bind<RebuildClosedTradesUseCase>() }
    singleOf(::BrokerCredentialsService) { bind<ManageBrokerCredentialsUseCase>() }
    single<SyncBrokerUseCase> {
        // Every broker module contributes its BrokerReportPort; accounts of other brokers are skipped.
        SyncBrokerService(get(), getAll<BrokerReportPort>(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    singleOf(::SyncAllAccountsService) { bind<SyncAllAccountsUseCase>() }
    singleOf(::BrokerCatalogService) { bind<ListBrokersUseCase>() }
    singleOf(::GetDashboardMetricsService) { bind<GetDashboardMetricsUseCase>() }
    singleOf(::GetTradesService) { bind<GetTradesUseCase>() }
    singleOf(::GetOpenPositionsService) { bind<GetOpenPositionsUseCase>() }
}

/** Created always (so it can be run by hand); started only when tradedash.sync.schedule.enabled is true. */
val schedulerModule = module {
    singleOf(::BrokerSyncScheduler)
}

/** Interactive Brokers via the Flex Web Service. Credentials come from the database per account. */
val ibkrModule = module {
    single(named("ibkr")) { ibkrHttpClient(get()) } withOptions { onClose { it?.close() } }
    single<FlexHttpGateway> { KtorFlexHttpGateway(get<HttpClient>(named("ibkr")), get()) }
    /** One limiter: IBKR pacing limits apply per client, so all syncs share it. */
    single { IbkrRateLimiter() }
    singleOf(::IbkrFlexClient)
    single<BrokerReportPort>(named("ibkr")) {
        val props = get<IbkrProperties>()
        IbkrBrokerReportAdapter(
            get(), IbkrFlexStatementParser(), IbkrActivityMapper(props.zone, props.includeForexConversions), props, get(),
        )
    }
}

/** Trading 212 via its public API (v0). The API key and secret come from the database per account. */
val trading212Module = module {
    single(named("trading212")) { trading212HttpClient(get()) } withOptions { onClose { it?.close() } }
    single<Trading212HttpGateway> { KtorTrading212HttpGateway(get<HttpClient>(named("trading212")), get()) }
    /** One limiter: Trading 212 limits each endpoint per key, and all syncs share it. */
    single { Trading212RateLimiter() }
    single { Trading212Client(get(), get(), get()) }
    single<BrokerReportPort>(named("trading212")) { Trading212BrokerReportAdapter(get()) }
}
