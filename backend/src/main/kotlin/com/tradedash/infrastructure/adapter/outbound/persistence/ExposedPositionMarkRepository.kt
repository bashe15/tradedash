package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.outbound.PositionMarkRepositoryPort
import com.tradedash.domain.model.PositionMark
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Ticker
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.batchInsert
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.selectAll

class ExposedPositionMarkRepository(db: R2dbcDatabase) : ExposedRepository(db), PositionMarkRepositoryPort {
    private val t = PositionMarksTable

    /** Delete and re-insert in one transaction: readers see the old marks or the new ones, never a mix. */
    override suspend fun replaceForAccount(accountId: AccountId, marks: List<PositionMark>) {
        require(marks.all { it.accountId == accountId }) { "All marks must belong to account $accountId" }
        // A broker can list the same instrument twice (e.g. per lot); keep the last one.
        val unique = marks.associateBy { it.ticker }.values.toList()
        tx {
            t.deleteWhere { t.accountId eq accountId.value }
            if (unique.isNotEmpty()) {
                t.batchInsert(unique, shouldReturnGeneratedValues = false) { mark ->
                    this[t.accountId] = mark.accountId.value
                    this[t.ticker] = mark.ticker.symbol
                    this[t.markPrice] = mark.markPrice.forDb()
                    this[t.currency] = mark.currency.code
                    this[t.markPriceBase] = mark.markPriceBase.forDb()
                    this[t.markedAt] = mark.markedAt.forDb()
                }
            }
        }
    }

    override suspend fun findByAccounts(accountIds: Collection<AccountId>): List<PositionMark> {
        if (accountIds.isEmpty()) return emptyList()
        return tx {
            t.selectAll().where { t.accountId inList accountIds.map { it.value } }.map { it.toMark() }.toList()
        }
    }

    private fun ResultRow.toMark() = PositionMark(
        accountId = AccountId(this[t.accountId]),
        ticker = Ticker.of(this[t.ticker]),
        markPrice = this[t.markPrice],
        currency = Currency.of(this[t.currency]),
        markPriceBase = this[t.markPriceBase],
        markedAt = this[t.markedAt].toInstant(),
    )
}
