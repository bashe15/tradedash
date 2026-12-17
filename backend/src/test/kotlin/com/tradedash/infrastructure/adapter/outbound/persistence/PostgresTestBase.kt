package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.infrastructure.adapter.inbound.scheduler.SyncScheduleProperties
import com.tradedash.infrastructure.config.AppConfig
import com.tradedash.infrastructure.config.DatabaseProperties
import com.tradedash.infrastructure.config.appModules
import com.tradedash.infrastructure.config.migrateDatabase
import com.tradedash.infrastructure.security.SecurityProperties
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcTransaction
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.junit.jupiter.api.BeforeEach
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/**
 * A throwaway PostgreSQL 16 container with all Flyway migrations applied, shared by every test class,
 * and a Koin container wired exactly like production (real repositories and IBKR adapter).
 * Every test starts with empty tables.
 */
abstract class PostgresTestBase {

    protected val koin: Koin get() = Companion.koin
    protected val db: R2dbcDatabase get() = koin.get()

    @BeforeEach
    fun cleanDatabase() = runBlocking {
        sql { exec("TRUNCATE users, broker_credentials, sync_runs, closed_trades, cash_transactions, executions, broker_accounts CASCADE") }
    }

    /** Runs [block] in a transaction, e.g. to look at what a test stored. */
    protected fun <T> sql(block: suspend R2dbcTransaction.() -> T): T = runBlocking { suspendTransaction(db) { block() } }

    companion object {
        /** 32 zero bytes, Base64. Test-only. */
        const val TEST_CREDENTIALS_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="

        private val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine")).apply { start() }

        private val database = DatabaseProperties(
            r2dbcUrl = "r2dbc:postgresql://${postgres.host}:${postgres.firstMappedPort}/${postgres.databaseName}",
            jdbcUrl = postgres.jdbcUrl,
            user = postgres.username,
            password = postgres.password,
            poolMaxSize = 5,
        )

        /** Settings for tests: the test database and key, scheduler off (tests call it directly). */
        fun testConfig() = AppConfig(
            port = 0,
            database = database,
            security = SecurityProperties(TEST_CREDENTIALS_KEY),
            schedule = SyncScheduleProperties(enabled = false),
        )

        private val koin: Koin by lazy {
            migrateDatabase(database)
            koinApplication { modules(appModules(testConfig())) }.koin
        }
    }
}
