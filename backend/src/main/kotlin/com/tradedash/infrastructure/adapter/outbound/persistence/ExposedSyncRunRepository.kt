package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.SyncRunId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.upsert

class ExposedSyncRunRepository(db: R2dbcDatabase) : ExposedRepository(db), SyncRunRepositoryPort {
    private val t = SyncRunsTable

    /** Insert at start, then update the same row with the outcome. */
    override suspend fun save(run: SyncRun): SyncRun = tx {
        t.upsert(t.id, onUpdateExclude = listOf(t.accountId, t.broker, t.startedAt)) {
            it[id] = run.id.value
            it[accountId] = run.accountId.value
            it[broker] = run.broker.name
            it[status] = run.status.name
            it[recordsFetched] = run.recordsFetched
            it[recordsInserted] = run.recordsInserted
            it[errorMessage] = run.errorMessage
            it[startedAt] = run.startedAt.forDb()
            it[finishedAt] = run.finishedAt?.forDb()
        }
        run
    }

    override fun findRecent(accountId: AccountId, limit: Int): Flow<SyncRun> {
        require(limit > 0) { "limit must be positive" }
        return flowOf {
            t.selectAll().where { t.accountId eq accountId.value }
                .orderBy(t.startedAt to SortOrder.DESC, t.id to SortOrder.ASC)
                .limit(limit)
                .map { it.toSyncRun() }
        }
    }

    private fun ResultRow.toSyncRun() = SyncRun(
        id = SyncRunId(this[t.id]),
        accountId = AccountId(this[t.accountId]),
        broker = BrokerType.valueOf(this[t.broker]),
        status = SyncStatus.valueOf(this[t.status]),
        recordsFetched = this[t.recordsFetched],
        recordsInserted = this[t.recordsInserted],
        errorMessage = this[t.errorMessage],
        startedAt = this[t.startedAt].toInstant(),
        finishedAt = this[t.finishedAt]?.toInstant(),
    )
}
