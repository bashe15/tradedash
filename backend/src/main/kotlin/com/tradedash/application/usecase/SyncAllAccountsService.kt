package com.tradedash.application.usecase

import com.tradedash.application.ApplicationException
import com.tradedash.application.CredentialsExpiredException
import com.tradedash.application.CredentialsMissingException
import com.tradedash.application.CredentialsUnreadableException
import com.tradedash.application.SyncAlreadyRunningException
import com.tradedash.application.port.inbound.SkipReason
import com.tradedash.application.port.inbound.SkippedSync
import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import com.tradedash.application.port.inbound.SyncAllResult
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList

/**
 * One coroutine per broker, running in parallel. Inside a broker, accounts go one after another because broker
 * APIs (IBKR Flex especially) are rate-limited per token. A failed account is recorded in its own SyncRun and
 * doesn't stop the others; accounts that can't start (no or expired credentials, ...) are reported as skipped.
 */
class SyncAllAccountsService(
    private val accounts: BrokerAccountRepositoryPort,
    private val syncBroker: SyncBrokerUseCase,
) : SyncAllAccountsUseCase {

    override suspend fun syncAll(range: DateRange?): SyncAllResult {
        val (supported, unsupported) = accounts.findAll().toList()
            .sortedBy { it.createdAt }
            .partition { syncBroker.supports(it.brokerType) }

        val outcomes: List<Any> = coroutineScope {
            supported.groupBy { it.brokerType }.values
                .map { brokerAccounts -> async { brokerAccounts.map { syncOne(it, range) } } }
                .awaitAll()
                .flatten()
        }
        val notSupported = unsupported.map {
            SkippedSync(it.id, SkipReason.BROKER_NOT_SUPPORTED, "No sync adapter for ${it.brokerType} yet")
        }
        return SyncAllResult(
            runs = outcomes.filterIsInstance<SyncRun>(),
            skipped = outcomes.filterIsInstance<SkippedSync>() + notSupported,
        )
    }

    /** Returns a [SyncRun] or a [SkippedSync]. */
    private suspend fun syncOne(account: BrokerAccount, range: DateRange?): Any =
        try {
            syncBroker.sync(SyncBrokerCommand(account.id, range))
        } catch (e: ApplicationException) {
            val reason = when (e) {
                is CredentialsMissingException -> SkipReason.NO_CREDENTIALS
                is CredentialsExpiredException -> SkipReason.TOKEN_EXPIRED
                is CredentialsUnreadableException -> SkipReason.CREDENTIALS_UNREADABLE
                is SyncAlreadyRunningException -> SkipReason.ALREADY_RUNNING
                else -> throw e
            }
            SkippedSync(account.id, reason, e.message ?: reason.name)
        }
}
