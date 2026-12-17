package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.domain.valueobject.toStorageScale
import io.r2dbc.spi.R2dbcDataIntegrityViolationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcTransaction
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Base for repositories: every query runs in a transaction on the shared [db]. */
abstract class ExposedRepository(protected val db: R2dbcDatabase) {

    protected suspend fun <T> tx(block: suspend R2dbcTransaction.() -> T): T = suspendTransaction(db) { block() }

    /**
     * A [Flow] for a port that returns one. The rows are read inside one short transaction and then emitted,
     * so a slow collector never holds a database connection.
     */
    protected fun <T> flowOf(block: suspend R2dbcTransaction.() -> Flow<T>): Flow<T> = flow {
        tx { block().toList() }.forEach { emit(it) }
    }
}

/** Columns are NUMERIC(28,10); round in Kotlin with HALF_EVEN rather than letting Postgres round half-up. */
internal fun BigDecimal.forDb(): BigDecimal = toStorageScale()

internal fun Instant.forDb(): OffsetDateTime = atOffset(ZoneOffset.UTC)

/** True when the database refused a write because of a constraint (unique, foreign key, not null). */
internal fun Throwable.isIntegrityViolation(): Boolean =
    generateSequence(this) { it.cause }.any { it is R2dbcDataIntegrityViolationException }
