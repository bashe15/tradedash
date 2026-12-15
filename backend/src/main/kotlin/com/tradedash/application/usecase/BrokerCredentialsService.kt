package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.port.inbound.CredentialsStatus
import com.tradedash.application.port.inbound.ManageBrokerCredentialsUseCase
import com.tradedash.application.port.inbound.SaveBrokerCredentialsCommand
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class BrokerCredentialsService(
    private val accounts: BrokerAccountRepositoryPort,
    private val credentials: BrokerCredentialsRepositoryPort,
    private val clock: Clock,
) : ManageBrokerCredentialsUseCase {

    override suspend fun save(command: SaveBrokerCredentialsCommand): CredentialsStatus {
        val account = account(command.accountId)
        val queryId = command.queryId?.trim()?.takeIf { it.isNotEmpty() }
        if (account.brokerType == BrokerType.IBKR) {
            require(queryId != null) { "queryId (the Flex Query ID) is required for IBKR accounts" }
        }
        require(!command.tokenExpiresOn.isBefore(today())) { "tokenExpiresOn ${command.tokenExpiresOn} is in the past" }

        val saved = credentials.save(
            BrokerCredentials(
                accountId = account.id,
                token = SecretToken(command.token.trim()),
                queryId = queryId,
                tokenExpiresOn = command.tokenExpiresOn,
                updatedAt = clock.instant(),
            ),
        )
        return saved.toStatus()
    }

    override suspend fun status(accountId: AccountId): CredentialsStatus? {
        account(accountId)
        return credentials.findByAccount(accountId)?.toStatus()
    }

    override suspend fun delete(accountId: AccountId): Boolean {
        account(accountId)
        return credentials.delete(accountId)
    }

    private suspend fun account(id: AccountId): BrokerAccount = accounts.findById(id) ?: throw AccountNotFoundException(id)

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun BrokerCredentials.toStatus(): CredentialsStatus {
        val days = ChronoUnit.DAYS.between(today(), tokenExpiresOn)
        return CredentialsStatus(
            accountId = accountId,
            tokenHint = token.masked(),
            queryId = queryId,
            tokenExpiresOn = tokenExpiresOn,
            expired = isExpired(today()),
            daysUntilExpiry = days,
            expiresSoon = days <= CredentialsStatus.EXPIRY_WARNING_DAYS,
            updatedAt = updatedAt,
        )
    }
}
