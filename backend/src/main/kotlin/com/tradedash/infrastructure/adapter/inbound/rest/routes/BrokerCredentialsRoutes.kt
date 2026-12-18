package com.tradedash.infrastructure.adapter.inbound.rest.routes

import com.tradedash.application.port.inbound.ManageBrokerCredentialsUseCase
import com.tradedash.application.port.inbound.SaveBrokerCredentialsCommand
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.infrastructure.adapter.inbound.rest.CredentialsResponse
import com.tradedash.infrastructure.adapter.inbound.rest.SaveCredentialsRequest
import com.tradedash.infrastructure.adapter.inbound.rest.uuidParam
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/** Secrets go in, never out: responses only carry masked hints. Fields per broker: GET /api/brokers. */
fun Route.brokerCredentialsRoutes(credentials: ManageBrokerCredentialsUseCase) {
    route("/api/accounts/{accountId}/credentials") {
        put {
            val accountId = AccountId(call.uuidParam("accountId"))
            val request = call.receive<SaveCredentialsRequest>()
            val saved = credentials.save(SaveBrokerCredentialsCommand(accountId, request.secrets, request.settings, request.expiresOn))
            call.respond(CredentialsResponse.of(saved))
        }
        get {
            val accountId = AccountId(call.uuidParam("accountId"))
            val status = credentials.status(accountId) ?: throw NotFoundException("No credentials stored for account ${accountId.value}")
            call.respond(CredentialsResponse.of(status))
        }
        delete {
            val accountId = AccountId(call.uuidParam("accountId"))
            if (!credentials.delete(accountId)) throw NotFoundException("No credentials stored for account ${accountId.value}")
            call.respond(HttpStatusCode.NoContent)
        }
    }
}
