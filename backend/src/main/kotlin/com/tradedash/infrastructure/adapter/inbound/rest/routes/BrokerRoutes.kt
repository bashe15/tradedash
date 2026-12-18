package com.tradedash.infrastructure.adapter.inbound.rest.routes

import com.tradedash.application.port.inbound.ListBrokersUseCase
import com.tradedash.infrastructure.adapter.inbound.rest.BrokerResponse
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/** Supported brokers and the credential fields each needs; clients build their account and credential forms from it. */
fun Route.brokerRoutes(brokers: ListBrokersUseCase) {
    get("/api/brokers") {
        call.respond(brokers.list().map(BrokerResponse::of))
    }
}
