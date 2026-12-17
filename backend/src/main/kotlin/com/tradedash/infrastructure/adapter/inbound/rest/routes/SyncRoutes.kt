package com.tradedash.infrastructure.adapter.inbound.rest.routes

import com.tradedash.application.port.inbound.GetSyncRunsUseCase
import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.infrastructure.adapter.inbound.rest.SyncAllResponse
import com.tradedash.infrastructure.adapter.inbound.rest.SyncRequest
import com.tradedash.infrastructure.adapter.inbound.rest.SyncRunResponse
import com.tradedash.infrastructure.adapter.inbound.rest.intQuery
import com.tradedash.infrastructure.adapter.inbound.rest.receiveOptional
import com.tradedash.infrastructure.adapter.inbound.rest.uuidParam
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

/**
 * Manual triggers for the same commands the scheduler runs. A request waits for its sync to finish (an IBKR
 * Flex sync usually takes 10–60 s). Broker failures still give 200 with status FAILED; see errorMessage.
 */
fun Route.syncRoutes(syncBroker: SyncBrokerUseCase, syncAll: SyncAllAccountsUseCase, syncRuns: GetSyncRunsUseCase) {
    post("/api/accounts/{accountId}/sync") {
        val accountId = AccountId(call.uuidParam("accountId"))
        val range = call.receiveOptional<SyncRequest>()?.toRange()
        call.respond(SyncRunResponse.of(syncBroker.sync(SyncBrokerCommand(accountId, range))))
    }
    get("/api/accounts/{accountId}/sync-runs") {
        val accountId = AccountId(call.uuidParam("accountId"))
        call.respond(syncRuns.recent(accountId, call.intQuery("limit", 20)).map(SyncRunResponse.Companion::of))
    }
    /** Syncs every account whose broker is supported and stores executions, cash transactions and closed trades. */
    post("/api/sync") {
        val range = call.receiveOptional<SyncRequest>()?.toRange()
        call.respond(SyncAllResponse.of(syncAll.syncAll(range)))
    }
}
