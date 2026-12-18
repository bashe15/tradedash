package com.tradedash.infrastructure.config

import com.tradedash.infrastructure.adapter.inbound.scheduler.SyncScheduleProperties
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrProperties
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212Properties
import com.tradedash.infrastructure.security.SecurityProperties
import io.ktor.server.config.ApplicationConfig

/** All settings, read once at startup from application.yaml (and the environment variables it names). */
data class AppConfig(
    val port: Int = 8080,
    val database: DatabaseProperties,
    val corsAllowedOrigins: List<String> = emptyList(),
    val security: SecurityProperties,
    val schedule: SyncScheduleProperties = SyncScheduleProperties(),
    val ibkr: IbkrProperties = IbkrProperties(),
    val trading212: Trading212Properties = Trading212Properties(),
) {
    companion object {
        fun from(config: ApplicationConfig): AppConfig {
            fun string(path: String): String? = config.propertyOrNull(path)?.getString()?.takeIf { it.isNotBlank() }
            fun required(path: String): String = string(path) ?: error("Missing setting '$path'")

            return AppConfig(
                port = string("server.port")?.toInt() ?: 8080,
                database = DatabaseProperties(
                    r2dbcUrl = required("database.r2dbc-url"),
                    jdbcUrl = required("database.jdbc-url"),
                    user = required("database.user"),
                    password = required("database.password"),
                    poolMaxSize = string("database.pool-max-size")?.toInt() ?: 10,
                ),
                corsAllowedOrigins = string("tradedash.cors-allowed-origins")
                    ?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty(),
                security = SecurityProperties(credentialsKey = string("tradedash.security.credentials-key").orEmpty()),
                schedule = SyncScheduleProperties().let { d ->
                    SyncScheduleProperties(
                        enabled = string("tradedash.sync.schedule.enabled")?.toBooleanStrict() ?: d.enabled,
                        cron = string("tradedash.sync.schedule.cron") ?: d.cron,
                        zone = string("tradedash.sync.schedule.zone") ?: d.zone,
                        lookbackDays = string("tradedash.sync.schedule.lookback-days")?.toLong() ?: d.lookbackDays,
                    )
                },
                ibkr = IbkrProperties().let { d ->
                    d.copy(
                        timezone = string("tradedash.ibkr.timezone") ?: d.timezone,
                        includeForexConversions = string("tradedash.ibkr.include-forex-conversions")?.toBooleanStrict()
                            ?: d.includeForexConversions,
                    )
                },
                trading212 = Trading212Properties().let { d ->
                    d.copy(baseUrl = string("tradedash.trading212.base-url") ?: d.baseUrl)
                },
            )
        }
    }
}

data class DatabaseProperties(
    val r2dbcUrl: String,
    val jdbcUrl: String,
    val user: String,
    val password: String,
    val poolMaxSize: Int = 10,
) {
    override fun toString() = "DatabaseProperties(r2dbcUrl=$r2dbcUrl, jdbcUrl=$jdbcUrl, user=$user, password=****, poolMaxSize=$poolMaxSize)"
}
