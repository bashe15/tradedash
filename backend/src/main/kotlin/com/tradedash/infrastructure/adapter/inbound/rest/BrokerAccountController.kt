package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.GetBrokerAccountsUseCase
import com.tradedash.application.port.inbound.RegisterBrokerAccountCommand
import com.tradedash.application.port.inbound.RegisterBrokerAccountUseCase
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.Currency
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/accounts")
class BrokerAccountController(
    private val register: RegisterBrokerAccountUseCase,
    private val accounts: GetBrokerAccountsUseCase,
) {
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    suspend fun register(@RequestBody request: RegisterBrokerAccountRequest): BrokerAccountResponse =
        BrokerAccountResponse.of(
            register.register(RegisterBrokerAccountCommand(request.brokerType, request.alias, Currency.of(request.baseCurrency))),
        )

    @GetMapping
    suspend fun list(): List<BrokerAccountResponse> = accounts.list().map(BrokerAccountResponse::of)

    @GetMapping("/{accountId}")
    suspend fun get(@PathVariable accountId: UUID): BrokerAccountResponse = BrokerAccountResponse.of(accounts.get(AccountId(accountId)))
}
