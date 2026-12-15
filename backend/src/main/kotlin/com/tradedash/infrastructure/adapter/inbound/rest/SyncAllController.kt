package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Manual trigger for the same command the scheduler runs: syncs every account whose broker is enabled and
 * stores the new executions, cash transactions and rebuilt closed trades. Waits until all syncs finish.
 */
@RestController
@RequestMapping("/api/sync")
class SyncAllController(private val syncAll: SyncAllAccountsUseCase) {

    @PostMapping
    suspend fun syncAll(@RequestBody(required = false) request: SyncRequest?): SyncAllResponse =
        SyncAllResponse.of(syncAll.syncAll(request?.toRange()))
}
