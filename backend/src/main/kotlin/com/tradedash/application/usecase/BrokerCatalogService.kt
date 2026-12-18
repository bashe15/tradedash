package com.tradedash.application.usecase

import com.tradedash.application.port.inbound.BrokerInfo
import com.tradedash.application.port.inbound.ListBrokersUseCase
import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.domain.model.BrokerProfiles

class BrokerCatalogService(private val sync: SyncBrokerUseCase) : ListBrokersUseCase {
    override fun list(): List<BrokerInfo> = BrokerProfiles.all.map { BrokerInfo(it, sync.supports(it.broker)) }
}
