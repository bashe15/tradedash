package com.tradedash.application.port.inbound

import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency

interface RegisterBrokerAccountUseCase {
    suspend fun register(command: RegisterBrokerAccountCommand): BrokerAccount
}

data class RegisterBrokerAccountCommand(val brokerType: BrokerType, val alias: String, val baseCurrency: Currency)
