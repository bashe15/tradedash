package com.tradedash.application.usecase

import com.tradedash.application.AccountNotFoundException
import com.tradedash.application.BrokerNotConfiguredException
import com.tradedash.application.CredentialsExpiredException
import com.tradedash.application.CredentialsMissingException
import com.tradedash.application.SyncAlreadyRunningException
import com.tradedash.application.port.inbound.RebuildClosedTradesUseCase
import com.tradedash.application.port.inbound.SyncBrokerCommand
import com.tradedash.application.port.inbound.SyncBrokerUseCase
import com.tradedash.application.port.outbound.BrokerAccountRepositoryPort
import com.tradedash.application.port.outbound.BrokerCredentialsRepositoryPort
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.application.port.outbound.CashTransactionRepositoryPort
import com.tradedash.application.port.outbound.ExecutionRepositoryPort
import com.tradedash.application.port.outbound.FxRatePort
import com.tradedash.application.port.outbound.PositionMarkRepositoryPort
import com.tradedash.application.port.outbound.SyncRunRepositoryPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.SyncRun
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * Pulls a broker report, normalizes it, stores new records idempotently, re-runs FIFO matching
 * when new executions arrived, and records the outcome as a [SyncRun].
 * Credentials are read from the database for every sync; a missing or expired token stops the sync before it starts.
 * At most one sync per account runs at a time; a second request gets [SyncAlreadyRunningException].
 */
class SyncBrokerService(
    private val accounts: BrokerAccountRepositoryPort,
    brokerReports: List<BrokerReportPort>,
    private val executions: ExecutionRepositoryPort,
    private val cashTransactions: CashTransactionRepositoryPort,
    private val syncRuns: SyncRunRepositoryPort,
    private val credentials: BrokerCredentialsRepositoryPort,
    private val fxRates: FxRatePort,
    private val rebuildClosedTrades: RebuildClosedTradesUseCase,
    private val clock: Clock,
    private val positionMarks: PositionMarkRepositoryPort,
) : SyncBrokerUseCase {

    private val reportsByBroker = brokerReports.associateBy { it.broker }.also {
        require(it.size == brokerReports.size) { "Duplicate BrokerReportPort registered for the same broker" }
    }

    /** Accounts with a sync in progress. In-memory: assumes a single backend instance. */
    private val running: MutableSet<AccountId> = ConcurrentHashMap.newKeySet()

    override fun supports(broker: BrokerType): Boolean = broker in reportsByBroker

    override suspend fun sync(command: SyncBrokerCommand): SyncRun {
        val account = accounts.findById(command.accountId) ?: throw AccountNotFoundException(command.accountId)
        val reportPort = reportsByBroker[account.brokerType] ?: throw BrokerNotConfiguredException(account.brokerType)

        val creds = credentials.findByAccount(account.id) ?: throw CredentialsMissingException(account.id)
        creds.expiresOn?.let { if (creds.isExpired(LocalDate.now(clock))) throw CredentialsExpiredException(account.id, it) }

        if (!running.add(account.id)) throw SyncAlreadyRunningException(account.id)
        try {
            return execute(account, creds, reportPort, command)
        } finally {
            running.remove(account.id)
        }
    }

    private suspend fun execute(
        account: BrokerAccount,
        creds: BrokerCredentials,
        reportPort: BrokerReportPort,
        command: SyncBrokerCommand,
    ): SyncRun {
        val run = syncRuns.save(SyncRun.start(account.id, account.brokerType, clock.instant()))
        return try {
            val report = reportPort.fetchReport(account, creds, command.range)
            val normalizer = ReportNormalizer(account, fxRates)
            val newExecutions = report.executions.map { normalizer.toExecution(it) }
            val newCash = report.cashTransactions.map { normalizer.toCashTransaction(it) }

            val insertedExecutions = executions.insertIfAbsent(newExecutions)
            val insertedCash = cashTransactions.insertIfAbsent(newCash)
            if (insertedExecutions > 0) rebuildClosedTrades.rebuild(account.id)
            report.positionMarks?.let { marks -> positionMarks.replaceForAccount(account.id, marks.map { normalizer.toPositionMark(it) }) }

            syncRuns.save(
                run.succeed(
                    recordsFetched = newExecutions.size + newCash.size,
                    recordsInserted = insertedExecutions + insertedCash,
                    at = clock.instant(),
                ),
            )
        } catch (e: CancellationException) {
            withContext(NonCancellable) { syncRuns.save(run.fail("Sync cancelled", clock.instant())) }
            throw e
        } catch (e: Exception) {
            syncRuns.save(run.fail(e.message ?: e::class.simpleName ?: "Unknown error", clock.instant()))
        }
    }
}
