package com.tradedash.infrastructure.adapter.outbound.persistence

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.java.javaUUID
import org.jetbrains.exposed.v1.javatime.date
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/*
 * Exposed mappings of the tables Flyway creates (src/main/resources/db/migration).
 * The migrations own the schema; these objects only describe it to the compiler, so a typo in a
 * column name or a wrong type fails the build instead of a query at runtime.
 */

internal object BrokerAccountsTable : Table("broker_accounts") {
    val id = javaUUID("id")
    val brokerType = varchar("broker_type", 32)
    val alias = varchar("account_alias", 128)
    val baseCurrency = varchar("base_currency", 3)
    val createdAt = timestampWithTimeZone("created_at")
    override val primaryKey = PrimaryKey(id)
}

internal object ExecutionsTable : Table("executions") {
    val id = javaUUID("id").databaseGenerated() // DEFAULT gen_random_uuid()
    val accountId = javaUUID("account_id")
    val broker = varchar("broker", 32)
    val externalId = varchar("external_execution_id", 128)
    val ticker = varchar("ticker", 32)
    val isin = varchar("isin", 12).nullable()
    val assetClass = varchar("asset_class", 32)
    val side = varchar("side", 8)
    val quantity = decimal("quantity", 28, 10)
    /** Per-unit price in base currency. */
    val price = decimal("price", 28, 10)
    /** Fee in base currency. */
    val fee = decimal("fee", 28, 10)
    val originalCurrency = varchar("original_currency", 3)
    val originalPrice = decimal("original_price", 28, 10)
    val originalFee = decimal("original_fee", 28, 10)
    val fxRateToBase = decimal("fx_rate_to_base", 28, 10)
    val baseCurrency = varchar("base_currency", 3)
    val multiplier = decimal("multiplier", 28, 10)
    val executedAt = timestampWithTimeZone("executed_at")
    override val primaryKey = PrimaryKey(id)
}

internal object CashTransactionsTable : Table("cash_transactions") {
    val id = javaUUID("id").databaseGenerated() // DEFAULT gen_random_uuid()
    val accountId = javaUUID("account_id")
    val broker = varchar("broker", 32)
    val externalId = varchar("external_tx_id", 128)
    val type = varchar("tx_type", 32)
    val ticker = varchar("ticker", 32).nullable()
    val amountOriginal = decimal("amount_original", 28, 10)
    val currency = varchar("currency", 3)
    val amountBase = decimal("amount_base", 28, 10)
    val fxRateToBase = decimal("fx_rate_to_base", 28, 10)
    val baseCurrency = varchar("base_currency", 3)
    val settledAt = timestampWithTimeZone("settled_at")
    override val primaryKey = PrimaryKey(id)
}

internal object ClosedTradesTable : Table("closed_trades") {
    val id = javaUUID("id").databaseGenerated() // DEFAULT gen_random_uuid()
    val accountId = javaUUID("account_id")
    val broker = varchar("broker", 32)
    val ticker = varchar("ticker", 32)
    val direction = varchar("direction", 8)
    val entryTime = timestampWithTimeZone("entry_time")
    val exitTime = timestampWithTimeZone("exit_time")
    val quantity = decimal("quantity", 28, 10)
    val avgEntryPrice = decimal("avg_entry_price", 28, 10)
    val avgExitPrice = decimal("avg_exit_price", 28, 10)
    val totalFeesBase = decimal("total_fees_base", 28, 10)
    val realizedPnlBase = decimal("realized_pnl_base", 28, 10)
    val holdingDurationSeconds = long("holding_duration_seconds")
    val baseCurrency = varchar("base_currency", 3)
    val closingExecutionId = varchar("closing_execution_id", 128)
    override val primaryKey = PrimaryKey(id)
}

internal object SyncRunsTable : Table("sync_runs") {
    val id = javaUUID("id")
    val accountId = javaUUID("account_id")
    val broker = varchar("broker", 32)
    val status = varchar("status", 16)
    val recordsFetched = integer("records_fetched")
    val recordsInserted = integer("records_inserted")
    val errorMessage = text("error_message").nullable()
    val startedAt = timestampWithTimeZone("started_at")
    val finishedAt = timestampWithTimeZone("finished_at").nullable()
    override val primaryKey = PrimaryKey(id)
}

internal object BrokerCredentialsTable : Table("broker_credentials") {
    val accountId = javaUUID("account_id")
    /** AES-256-GCM output of SecretCipher over a JSON object of all secret fields. Never plain text. */
    val secretsCiphertext = binary("secrets_ciphertext")
    /** JSON object of the non-secret fields. */
    val settings = text("settings")
    val expiresOn = date("expires_on").nullable()
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    override val primaryKey = PrimaryKey(accountId)
}

internal object UsersTable : Table("users") {
    val id = javaUUID("id")
    val username = varchar("username", 50)
    val passwordHash = varchar("password_hash", 100)
    val firstName = varchar("first_name", 100)
    val lastName = varchar("last_name", 100)
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    override val primaryKey = PrimaryKey(id)
}

internal object PositionMarksTable : Table("position_marks") {
    val accountId = javaUUID("account_id")
    val ticker = varchar("ticker", 32)
    val markPrice = decimal("mark_price", 28, 10)
    val currency = varchar("currency", 3)
    val markPriceBase = decimal("mark_price_base", 28, 10)
    val markedAt = timestampWithTimeZone("marked_at")
    override val primaryKey = PrimaryKey(accountId, ticker)
}
