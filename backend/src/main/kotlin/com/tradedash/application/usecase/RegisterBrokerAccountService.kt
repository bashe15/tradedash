package com.tradedash.application.usecase

import com.tradedash.application.port.inbound.RegisterBrokerAccountCommand
import com.tradedash.application.port.inbound.RegisterBrokerAccountUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.valueobject.AccountId
import java.time.Clock

class RegisterBrokerAccountService(
    private val accounts: BrokerAccountRepositoryPort,
    private val clock: Clock,
) : RegisterBrokerAccountUseCase {

    override suspend fun register(command: RegisterBrokerAccountCommand): BrokerAccount =
        accounts.save(
            BrokerAccount(
                id = AccountId.random(),
                brokerType = command.brokerType,
                alias = command.alias.trim(),
                baseCurrency = command.baseCurrency,
                createdAt = clock.instant(),
            ),
        )
}
