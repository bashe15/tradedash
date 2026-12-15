package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.SyncRunId
import io.r2dbc.spi.Row
import kotlinx.coroutines.flow.Flow
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.r2dbc.core.awaitRowsUpdated
import org.springframework.r2dbc.core.flow
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
class R2dbcSyncRunRepository(private val db: DatabaseClient) : SyncRunRepositoryPort {

    override suspend fun save(run: SyncRun): SyncRun {
        db.sql(
            """
            INSERT INTO sync_runs (id, account_id, broker, status, records_fetched, records_inserted, error_message, started_at, finished_at)
            VALUES (:id, :accountId, :broker, :status, :fetched, :inserted, :error, :startedAt, :finishedAt)
            ON CONFLICT (id) DO UPDATE SET
                status = EXCLUDED.status,
                records_fetched = EXCLUDED.records_fetched,
                records_inserted = EXCLUDED.records_inserted,
                error_message = EXCLUDED.error_message,
                finished_at = EXCLUDED.finished_at
            """.trimIndent(),
        )
            .bind("id", run.id.value)
            .bind("accountId", run.accountId.value)
            .bind("broker", run.broker.name)
            .bind("status", run.status.name)
            .bind("fetched", run.recordsFetched)
            .bind("inserted", run.recordsInserted)
            .bindNullable("error", run.errorMessage)
            .bind("startedAt", run.startedAt)
            .bindNullable("finishedAt", run.finishedAt)
            .fetch().awaitRowsUpdated()
        return run
    }

    override fun findRecent(accountId: AccountId, limit: Int): Flow<SyncRun> {
        require(limit > 0) { "limit must be positive" }
        return db.sql("SELECT * FROM sync_runs WHERE account_id = :accountId ORDER BY started_at DESC, id LIMIT :limit")
            .bind("accountId", accountId.value)
            .bind("limit", limit)
            .map { row, _ -> row.toSyncRun() }
            .flow()
    }

    private fun Row.toSyncRun() = SyncRun(
        id = SyncRunId(required<UUID>("id")),
        accountId = AccountId(required<UUID>("account_id")),
        broker = BrokerType.valueOf(required("broker")),
        status = SyncStatus.valueOf(required("status")),
        recordsFetched = required<Int>("records_fetched"),
        recordsInserted = required<Int>("records_inserted"),
        errorMessage = optional("error_message"),
        startedAt = required<Instant>("started_at"),
        finishedAt = optional<Instant>("finished_at"),
    )
}
