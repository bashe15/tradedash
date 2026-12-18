package com.tradedash.application.port.inbound

import com.tradedash.domain.model.BrokerProfile

/** The brokers TradeDash knows, with the credential fields each needs, so clients can build forms for any broker. */
interface ListBrokersUseCase {
    fun list(): List<BrokerInfo>
}

data class BrokerInfo(
    val profile: BrokerProfile,
    /** False until a sync adapter for this broker is installed; accounts can still be registered. */
    val syncSupported: Boolean,
)
