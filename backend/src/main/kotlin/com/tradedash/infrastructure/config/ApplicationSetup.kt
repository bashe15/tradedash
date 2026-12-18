package com.tradedash.infrastructure.config

import com.tradedash.infrastructure.adapter.inbound.rest.ApiJson
import com.tradedash.infrastructure.adapter.inbound.rest.routes.brokerAccountRoutes
import com.tradedash.infrastructure.adapter.inbound.rest.routes.brokerCredentialsRoutes
import com.tradedash.infrastructure.adapter.inbound.rest.routes.brokerRoutes
import com.tradedash.infrastructure.adapter.inbound.rest.routes.healthRoutes
import com.tradedash.infrastructure.adapter.inbound.rest.routes.statsRoutes
import com.tradedash.infrastructure.adapter.inbound.rest.problems
import com.tradedash.infrastructure.adapter.inbound.rest.routes.syncRoutes
import com.tradedash.infrastructure.adapter.inbound.rest.routes.userRoutes
import com.tradedash.infrastructure.adapter.inbound.scheduler.BrokerSyncScheduler
import com.tradedash.infrastructure.logging.CORRELATION_ID_HEADER
import com.tradedash.infrastructure.logging.CORRELATION_ID_MDC_KEY
import com.tradedash.infrastructure.logging.installCorrelationId
import kotlinx.coroutines.flow.firstOrNull
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.install
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.callid.callIdMdc
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.request.path
import io.ktor.server.routing.routing
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.koin.core.module.Module
import org.koin.ktor.ext.get
import org.koin.ktor.plugin.KoinIsolated
import org.koin.logger.slf4jLogger
import org.slf4j.event.Level

/**
 * Builds the whole application: migrations, dependency injection, HTTP plugins, routes and the scheduler.
 * [brokers] replaces the broker adapter modules (tests pass fakes).
 */
fun Application.configureApplication(config: AppConfig, brokers: List<Module> = defaultBrokerModules) {
    migrateDatabase(config.database)

    // An isolated Koin container per application: closed (pool, HTTP client) when the application stops.
    install(KoinIsolated) {
        slf4jLogger()
        modules(appModules(config, brokers))
    }

    install(ContentNegotiation) { json(ApiJson) }
    install(StatusPages) { problems() }
    installCorrelationId()
    install(CallLogging) {
        level = Level.INFO
        // Every log line written while handling the call carries its correlation ID, not only the access log line.
        callIdMdc(CORRELATION_ID_MDC_KEY)
        filter { it.request.path().startsWith("/api") }
    }
    if (config.corsAllowedOrigins.isNotEmpty()) {
        install(CORS) {
            config.corsAllowedOrigins.forEach { origin ->
                val (scheme, host) = origin.split("://", limit = 2).let { it.first() to it.last() }
                allowHost(host, schemes = listOf(scheme))
            }
            listOf(HttpMethod.Put, HttpMethod.Delete).forEach(::allowMethod)
            allowHeader(HttpHeaders.ContentType)
            allowHeader(CORRELATION_ID_HEADER)
            exposeHeader(CORRELATION_ID_HEADER)
        }
    }

    val db = get<R2dbcDatabase>()
    routing {
        healthRoutes { suspendTransaction(db) { exec("SELECT 1") { true }?.firstOrNull() == true } }
        brokerRoutes(get())
        brokerAccountRoutes(get(), get())
        brokerCredentialsRoutes(get())
        syncRoutes(get(), get(), get())
        statsRoutes(get(), get(), get())
        userRoutes(get())
        swaggerUI(path = "swagger-ui", swaggerFile = "openapi.yaml")
    }

    configureScheduler(get(), config.schedule.enabled)
}

private fun Application.configureScheduler(scheduler: BrokerSyncScheduler, enabled: Boolean) {
    if (!enabled) {
        environment.log.info("Scheduled broker sync is off (SYNC_SCHEDULE_ENABLED=false)")
        return
    }
    monitor.subscribe(ApplicationStarted) { scheduler.start() }
    monitor.subscribe(ApplicationStopping) { scheduler.stop() }
}
