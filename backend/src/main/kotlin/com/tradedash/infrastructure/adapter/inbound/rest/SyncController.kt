package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.GetSyncRunsUseCase
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.domain.valueobject.AccountId
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

/**
 * Manual trigger. The request waits for the sync to finish (an IBKR Flex sync usually takes 10–60 s) and returns
 * the stored run. Broker failures still give 200 with status FAILED; see errorMessage.
 */
@RestController
@RequestMapping("/api/accounts/{accountId}")
class SyncController(
    private val syncBroker: SyncBrokerUseCase,
    private val syncRuns: GetSyncRunsUseCase,
) {
    @PostMapping("/sync")
    suspend fun sync(@PathVariable accountId: UUID, @RequestBody(required = false) request: SyncRequest?): SyncRunResponse {
        val range = request?.toRange()
        return SyncRunResponse.of(syncBroker.sync(SyncBrokerCommand(AccountId(accountId), range)))
    }

    @GetMapping("/sync-runs")
    suspend fun recent(@PathVariable accountId: UUID, @RequestParam(defaultValue = "20") limit: Int): List<SyncRunResponse> =
        syncRuns.recent(AccountId(accountId), limit).map(SyncRunResponse::of)
}
