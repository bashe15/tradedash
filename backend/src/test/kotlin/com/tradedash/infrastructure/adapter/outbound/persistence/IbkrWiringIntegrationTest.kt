package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrBrokerReportAdapter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The production Koin modules resolve completely, with the IBKR adapter as the only broker. */
class IbkrWiringIntegrationTest : PostgresTestBase() {

    @Test fun `ibkr adapter is registered without any env credentials`() {
        val ibkr = koin.getAll<BrokerReportPort>().single()
        assertTrue(ibkr is IbkrBrokerReportAdapter)
        assertEquals(BrokerType.IBKR, ibkr.broker)
        assertTrue(koin.get<SyncBrokerUseCase>().supports(BrokerType.IBKR))
    }
}
