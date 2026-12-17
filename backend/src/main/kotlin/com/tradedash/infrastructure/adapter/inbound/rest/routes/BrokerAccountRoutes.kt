package com.tradedash.infrastructure.adapter.inbound.rest.routes

import com.tradedash.application.port.inbound.GetBrokerAccountsUseCase
import com.tradedash.application.port.inbound.RegisterBrokerAccountCommand
import com.tradedash.application.port.inbound.RegisterBrokerAccountUseCase
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.Currency
import com.tradedash.infrastructure.adapter.inbound.rest.BrokerAccountResponse
import com.tradedash.infrastructure.adapter.inbound.rest.RegisterBrokerAccountRequest
import com.tradedash.infrastructure.adapter.inbound.rest.uuidParam
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.brokerAccountRoutes(register: RegisterBrokerAccountUseCase, accounts: GetBrokerAccountsUseCase) {
    route("/api/accounts") {
        post {
            val request = call.receive<RegisterBrokerAccountRequest>()
            val account = register.register(
                RegisterBrokerAccountCommand(request.brokerType, request.alias, Currency.of(request.baseCurrency)),
            )
            call.respond(HttpStatusCode.Created, BrokerAccountResponse.of(account))
        }
        get {
            call.respond(accounts.list().map(BrokerAccountResponse.Companion::of))
        }
        get("/{accountId}") {
            call.respond(BrokerAccountResponse.of(accounts.get(AccountId(call.uuidParam("accountId")))))
        }
    }
}
