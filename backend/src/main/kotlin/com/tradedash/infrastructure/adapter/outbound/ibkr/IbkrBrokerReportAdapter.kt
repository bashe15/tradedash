package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerPositionMark
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.IbkrFields
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/**
 * [BrokerReportPort] for Interactive Brokers via the Flex Web Service.
 * Ranges longer than IBKR's 365-day limit are fetched in consecutive windows and merged.
 * Requests always end on the last completed day: IBKR answers 1003 "Statement is not available" for a period
 * that ends today or later.
 */
class IbkrBrokerReportAdapter(
    private val client: IbkrFlexClient,
    private val parser: IbkrFlexStatementParser,
    private val mapper: IbkrActivityMapper,
    private val props: IbkrProperties,
    private val clock: Clock = Clock.systemUTC(),
) : BrokerReportPort {

    private val log = LoggerFactory.getLogger(javaClass)

    override val broker: BrokerType = BrokerType.IBKR

    override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
        val flex = FlexCredentials(
            token = credentials.secret(IbkrFields.TOKEN).value,
            queryId = requireNotNull(credentials.setting(IbkrFields.QUERY_ID)) { "IBKR credentials for account ${account.id} have no Flex Query ID" },
        )
        val lastCompleteDay = LocalDate.now(clock.withZone(props.zone)).minusDays(1)
        val windows: List<Pair<LocalDate, LocalDate>?> = range?.let { dateWindows(it, props.zone, lastCompleteDay) } ?: listOf(null)
        if (windows.isEmpty()) {
            log.info("IBKR: nothing to fetch, the requested period has no completed day yet (last completed day {})", lastCompleteDay)
            return BrokerReport(emptyList(), emptyList())
        }
        val executions = LinkedHashMap<String, BrokerExecution>()
        val cash = LinkedHashMap<String, BrokerCashTransaction>()
        var marks: List<BrokerPositionMark>? = null

        for (window in windows) {
            val xml = client.fetchStatement(flex, window?.first, window?.second)
            // Parsing/mapping is CPU-bound: keep it off the event loop.
            val results = withContext(Dispatchers.Default) {
                selectStatements(parser.parse(xml)).map { mapper.map(it, account.baseCurrency) }
            }
            results.forEach { result ->
                result.executions.forEach { executions.putIfAbsent(it.externalId, it) }
                result.cashTransactions.forEach { cash.putIfAbsent(it.externalId, it) }
                // Open positions are a snapshot at the window's end: only the latest one says what is held now.
                if (window == null || window.second == lastCompleteDay) result.positionMarks?.let { marks = it }
                if (result.skipped.isNotEmpty()) {
                    log.info("IBKR: skipped {} rows, e.g. {}", result.skipped.size, result.skipped.take(10))
                }
            }
        }

        return BrokerReport(
            executions = executions.values.filter { range == null || it.executedAt in range },
            cashTransactions = cash.values.filter { range == null || it.settledAt in range },
            positionMarks = marks,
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

        /**
         * Inclusive [from, to] date windows covering [range] in [zone], each at most 365 days, ending no later than
         * [lastCompleteDay]. Empty when the whole range is after it.
         */
        fun dateWindows(range: DateRange, zone: ZoneId, lastCompleteDay: LocalDate): List<Pair<LocalDate, LocalDate>> {
            val from = range.from.atZone(zone).toLocalDate()
            val to = minOf(range.toExclusive.minusNanos(1).atZone(zone).toLocalDate(), lastCompleteDay)
            if (from.isAfter(to)) return emptyList()
            return generateSequence(from) { start -> start.plusDays(MAX_DAYS_PER_REQUEST).takeIf { !it.isAfter(to) } }
                .map { start -> start to minOf(start.plusDays(MAX_DAYS_PER_REQUEST - 1), to) }
                .toList()
        }
    }
}
