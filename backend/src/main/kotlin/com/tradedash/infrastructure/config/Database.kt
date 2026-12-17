package com.tradedash.infrastructure.config

import io.r2dbc.pool.ConnectionPool
import io.r2dbc.pool.ConnectionPoolConfiguration
import io.r2dbc.spi.ConnectionFactories
import io.r2dbc.spi.ConnectionFactoryOptions
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import java.time.Duration

/** Applies pending migrations from classpath:db/migration over JDBC. Runs before the app takes traffic. */
fun migrateDatabase(props: DatabaseProperties) {
    Flyway.configure()
        .dataSource(props.jdbcUrl, props.user, props.password)
        .locations("classpath:db/migration")
        .load()
        .migrate()
}

/** The R2DBC connection pool. Dispose it on shutdown (Koin does, see [persistenceModule]). */
fun createConnectionPool(props: DatabaseProperties): ConnectionPool {
    val options = connectionOptions(props)
    return ConnectionPool(
        ConnectionPoolConfiguration.builder(ConnectionFactories.get(options))
            .maxSize(props.poolMaxSize)
            .maxIdleTime(Duration.ofMinutes(10))
            .validationQuery("SELECT 1")
            .build(),
    )
}

/** Exposed on top of the pool: repositories run their queries through it inside suspendTransaction. */
fun connectDatabase(pool: ConnectionPool, props: DatabaseProperties): R2dbcDatabase =
    R2dbcDatabase.connect(
        connectionFactory = pool,
        databaseConfig = R2dbcDatabaseConfig.Builder().apply {
            explicitDialect = PostgreSQLDialect()
            connectionFactoryOptions = connectionOptions(props)
        },
    )

private fun connectionOptions(props: DatabaseProperties): ConnectionFactoryOptions =
    ConnectionFactoryOptions.parse(props.r2dbcUrl).mutate()
        .option(ConnectionFactoryOptions.USER, props.user)
        .option(ConnectionFactoryOptions.PASSWORD, props.password)
        .build()
