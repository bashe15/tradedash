package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.ZoneId

/**
 * [BrokerReportPort] for Interactive Brokers via the Flex Web Service.
 * Ranges longer than IBKR's 365-day limit are fetched in consecutive windows and merged.
 */
class IbkrBrokerReportAdapter(
    private val client: IbkrFlexClient,
    private val parser: IbkrFlexStatementParser,
    private val mapper: IbkrActivityMapper,
    private val props: IbkrProperties,
) : BrokerReportPort {

    private val log = LoggerFactory.getLogger(javaClass)

    override val broker: BrokerType = BrokerType.IBKR

    override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
        val flex = FlexCredentials(
            token = credentials.token.value,
            queryId = requireNotNull(credentials.queryId) { "IBKR credentials for account ${account.id} have no Flex Query ID" },
        )
        val windows: List<Pair<LocalDate, LocalDate>?> = range?.let { dateWindows(it, props.zone) } ?: listOf(null)
        val executions = LinkedHashMap<String, BrokerExecution>()
        val cash = LinkedHashMap<String, BrokerCashTransaction>()

        for (window in windows) {
            val xml = client.fetchStatement(flex, window?.first, window?.second)
            // Parsing/mapping is CPU-bound: keep it off the event loop.
            val results = withContext(Dispatchers.Default) {
                selectStatements(parser.parse(xml)).map { mapper.map(it, account.baseCurrency) }
            }
            results.forEach { result ->
                result.executions.forEach { executions.putIfAbsent(it.externalId, it) }
                result.cashTransactions.forEach { cash.putIfAbsent(it.externalId, it) }
                if (result.skipped.isNotEmpty()) {
                    log.info("IBKR: skipped {} rows, e.g. {}", result.skipped.size, result.skipped.take(10))
                }
            }
        }

        return BrokerReport(
            executions = executions.values.filter { range == null || it.executedAt in range },
            cashTransactions = cash.values.filter { range == null || it.settledAt in range },
        )
    }

    /** A Flex query must cover exactly one IBKR account, so its data can't end up in the wrong TradeDash account. */
    private fun selectStatements(statements: List<IbkrFlexStatement>): List<IbkrFlexStatement> {
        val found = statements.mapNotNull { it.accountId }.toSet()
        if (found.size > 1) {
            throw IbkrFlexException(
                null,
                "The Flex query returns ${found.size} IBKR accounts (${found.joinToString()}); limit it to one account in IBKR",
                false,
            )
        }
        return statements
    }

    companion object {
        const val MAX_DAYS_PER_REQUEST = 365L

        /** Inclusive [from, to] date windows covering [range] in [zone], each at most 365 days. */
        fun dateWindows(range: DateRange, zone: ZoneId): List<Pair<LocalDate, LocalDate>> {
            val from = range.from.atZone(zone).toLocalDate()
            val to = range.toExclusive.minusNanos(1).atZone(zone).toLocalDate()
            return generateSequence(from) { start -> start.plusDays(MAX_DAYS_PER_REQUEST).takeIf { !it.isAfter(to) } }
                .map { start -> start to minOf(start.plusDays(MAX_DAYS_PER_REQUEST - 1), to) }
                .toList()
        }
    }
}
