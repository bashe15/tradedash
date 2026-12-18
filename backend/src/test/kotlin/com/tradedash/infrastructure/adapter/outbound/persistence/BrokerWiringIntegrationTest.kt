package com.tradedash.infrastructure.adapter.outbound.persistence

import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrBrokerReportAdapter
import com.tradedash.infrastructure.adapter.outbound.trading212.Trading212BrokerReportAdapter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The production Koin modules resolve completely, with one adapter per broker and no env credentials. */
class BrokerWiringIntegrationTest : PostgresTestBase() {

    @Test fun `ibkr and trading 212 adapters are registered`() {
        val adapters = koin.getAll<BrokerReportPort>().associateBy { it.broker }
        assertEquals(setOf(BrokerType.IBKR, BrokerType.TRADING_212), adapters.keys)
        assertTrue(adapters[BrokerType.IBKR] is IbkrBrokerReportAdapter)
        assertTrue(adapters[BrokerType.TRADING_212] is Trading212BrokerReportAdapter)
        val sync = koin.get<SyncBrokerUseCase>()
        BrokerType.entries.forEach { assertTrue(sync.supports(it), "$it") }
    }
}
