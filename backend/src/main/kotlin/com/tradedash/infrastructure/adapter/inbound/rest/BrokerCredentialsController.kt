package com.tradedash.infrastructure.adapter.inbound.rest

import com.tradedash.application.port.inbound.ManageBrokerCredentialsUseCase
import com.tradedash.application.port.inbound.SaveBrokerCredentialsCommand
import com.tradedash.domain.valueobject.AccountId
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

/** The token goes in, never out: responses only carry a masked hint. */
@RestController
@RequestMapping("/api/accounts/{accountId}/credentials")
class BrokerCredentialsController(private val credentials: ManageBrokerCredentialsUseCase) {

    @PutMapping
    suspend fun save(@PathVariable accountId: UUID, @RequestBody request: SaveCredentialsRequest): CredentialsResponse =
        CredentialsResponse.of(
            credentials.save(
                SaveBrokerCredentialsCommand(AccountId(accountId), request.token, request.queryId, request.tokenExpiresOn),
            ),
        )

    @GetMapping
    suspend fun status(@PathVariable accountId: UUID): CredentialsResponse =
        credentials.status(AccountId(accountId))?.let(CredentialsResponse::of)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "No credentials stored for account $accountId")

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    suspend fun delete(@PathVariable accountId: UUID) {
        if (!credentials.delete(AccountId(accountId))) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "No credentials stored for account $accountId")
        }
    }
}
