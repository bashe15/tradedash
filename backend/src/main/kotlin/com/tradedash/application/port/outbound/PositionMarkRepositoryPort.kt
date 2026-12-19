package com.tradedash.application.port.outbound

import com.tradedash.domain.model.PositionMark
import com.tradedash.domain.valueobject.AccountId

/** The latest broker mark price per held instrument. */
interface PositionMarkRepositoryPort {
    /** Replaces every stored mark of [accountId] with [marks] in one transaction. */
    suspend fun replaceForAccount(accountId: AccountId, marks: List<PositionMark>)

    suspend fun findByAccounts(accountIds: Collection<AccountId>): List<PositionMark>
}
