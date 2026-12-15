package com.tradedash.application.port.inbound

import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange

interface SyncBrokerUseCase {
    /** Never throws for broker/ingestion failures — they are recorded in the returned FAILED [SyncRun]. */
    suspend fun sync(command: SyncBrokerCommand): SyncRun

    /** True when a report adapter is configured for [broker], i.e. [sync] can run for its accounts. */
    fun supports(broker: BrokerType): Boolean
}

/** [range] null = broker adapter's default window (e.g. whatever the Flex query is configured for). */
data class SyncBrokerCommand(val accountId: AccountId, val range: DateRange? = null)
