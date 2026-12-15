package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.domain.valueobject.toStorageScale
import io.r2dbc.spi.Row
import org.springframework.r2dbc.core.DatabaseClient
import java.math.BigDecimal

internal inline fun <reified T : Any> Row.required(column: String): T =
    get(column, T::class.javaObjectType) ?: error("Column '$column' is unexpectedly NULL")

internal inline fun <reified T : Any> Row.optional(column: String): T? = get(column, T::class.javaObjectType)

internal inline fun <reified T : Any> DatabaseClient.GenericExecuteSpec.bindNullable(
    name: String,
    value: T?,
): DatabaseClient.GenericExecuteSpec = if (value == null) bindNull(name, T::class.javaObjectType) else bind(name, value)

/** Columns are NUMERIC(28,10); round in Kotlin with HALF_EVEN rather than letting Postgres round half-up. */
internal fun BigDecimal.forDb(): BigDecimal = toStorageScale()
