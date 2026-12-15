package com.tradedash.infrastructure.adapter.outbound.persistence

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.await
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/** Boots the full Spring context (incl. Flyway migrations) against a throwaway PostgreSQL 16 container. */
@SpringBootTest
abstract class PostgresTestBase {

    @Autowired lateinit var db: DatabaseClient

    @BeforeEach
    fun cleanDatabase() = runBlocking {
        db.sql("TRUNCATE users, broker_credentials, sync_runs, closed_trades, cash_transactions, executions, broker_accounts CASCADE").await()
    }

    companion object {
        /** 32 zero bytes, Base64. Test-only. */
        const val TEST_CREDENTIALS_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        private val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine")).apply { start() }

        @JvmStatic
        @DynamicPropertySource
        fun datasource(registry: DynamicPropertyRegistry) {
            registry.add("spring.r2dbc.url") { "r2dbc:postgresql://${postgres.host}:${postgres.firstMappedPort}/${postgres.databaseName}" }
            registry.add("spring.r2dbc.username", postgres::getUsername)
            registry.add("spring.r2dbc.password", postgres::getPassword)
            registry.add("spring.flyway.url", postgres::getJdbcUrl)
            registry.add("spring.flyway.user", postgres::getUsername)
            registry.add("spring.flyway.password", postgres::getPassword)
            registry.add("tradedash.security.credentials-key") { TEST_CREDENTIALS_KEY }
        }
    }
}
