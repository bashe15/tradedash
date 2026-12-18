package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.port.inbound.CredentialsStatus
import com.tradedash.application.port.inbound.ManageBrokerCredentialsUseCase
import com.tradedash.application.port.inbound.SaveBrokerCredentialsCommand
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.BrokerProfiles
import com.tradedash.domain.model.SecretToken
import com.tradedash.domain.valueobject.AccountId
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Validates credentials against the account's [com.tradedash.domain.model.BrokerProfile], so it works for every broker. */
class BrokerCredentialsService(
    private val accounts: BrokerAccountRepositoryPort,
    private val credentials: BrokerCredentialsRepositoryPort,
    private val clock: Clock,
) : ManageBrokerCredentialsUseCase {

    override suspend fun save(command: SaveBrokerCredentialsCommand): CredentialsStatus {
        val account = account(command.accountId)
        val profile = BrokerProfiles.of(account.brokerType)
        // Blank values count as "not given", so an optional field can be left empty in a form.
        val secrets = command.secrets.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }
        val settings = command.settings.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }
        profile.validate(secrets, settings, command.expiresOn)
        command.expiresOn?.let { require(!it.isBefore(today())) { "expiresOn $it is in the past" } }

        val saved = credentials.save(
            BrokerCredentials(
                accountId = account.id,
                secrets = secrets.mapValues { SecretToken(it.value) },
                settings = settings,
                expiresOn = command.expiresOn,
                updatedAt = clock.instant(),
            ),
        )
        return saved.toStatus(account)
    }

    override suspend fun status(accountId: AccountId): CredentialsStatus? {
        val account = account(accountId)
        return credentials.findByAccount(accountId)?.toStatus(account)
    }

    override suspend fun delete(accountId: AccountId): Boolean {
        account(accountId)
        return credentials.delete(accountId)
    }

    private suspend fun account(id: AccountId): BrokerAccount = accounts.findById(id) ?: throw AccountNotFoundException(id)

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun BrokerCredentials.toStatus(account: BrokerAccount): CredentialsStatus {
        val days = expiresOn?.let { ChronoUnit.DAYS.between(today(), it) }
        return CredentialsStatus(
            accountId = accountId,
            brokerType = account.brokerType,
            secretHints = secrets.mapValues { it.value.masked() },
            settings = settings,
            expiresOn = expiresOn,
            expired = isExpired(today()),
            daysUntilExpiry = days,
            expiresSoon = days != null && days <= CredentialsStatus.EXPIRY_WARNING_DAYS,
            updatedAt = updatedAt,
        )
    }
}
