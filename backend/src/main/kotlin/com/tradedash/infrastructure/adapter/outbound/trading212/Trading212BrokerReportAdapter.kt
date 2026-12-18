package com.tradedash.infrastructure.adapter.outbound.trading212

import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerReport
import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.Trading212Fields
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * [BrokerReportPort] for Trading 212 via its public API (v0), authenticated with the account's API key and secret
 * (decrypted from the database; never from configuration).
 *
 * Reads order history (fills), dividends and transactions; the three endpoints are paged in parallel since Trading 212
 * rate-limits each one separately. History is returned newest first, so with a [DateRange] paging stops after the
 * first page that is entirely older than the range (assumption based on the API's documented ordering).
 * The account currency (one extra call, cached per account) and the instrument list are only fetched when an item
 * doesn't name its currency.
 */
class Trading212BrokerReportAdapter(
    private val client: Trading212Client,
    private val parser: Trading212JsonParser = Trading212JsonParser(),
    private val mapper: Trading212ActivityMapper = Trading212ActivityMapper(),
) : BrokerReportPort {

    private val log = LoggerFactory.getLogger(javaClass)
    private val accountCurrencies = ConcurrentHashMap<AccountId, String>()

    override val broker: BrokerType = BrokerType.TRADING_212

    override suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport {
        val creds = Trading212Credentials(
            apiKey = credentials.secret(Trading212Fields.API_KEY).value,
            apiSecret = credentials.secret(Trading212Fields.API_SECRET).value,
        )
        val (orderItems, dividendItems, transactionItems) = coroutineScope {
            val orders = async { client.history(Trading212Endpoint.ORDERS, creds, olderThan(range, parser::orderTime)) }
            val dividends = async { client.history(Trading212Endpoint.DIVIDENDS, creds, olderThan(range, parser::dividendTime)) }
            val transactions = async { client.history(Trading212Endpoint.TRANSACTIONS, creds, olderThan(range, parser::transactionTime)) }
            Triple(orders.await(), dividends.await(), transactions.await())
        }

        // Parsing is CPU-bound: keep it off the event loop.
        val (fills, dividends, transactions) = withContext(Dispatchers.Default) {
            Triple(orderItems.map(parser::fill), dividendItems.map(parser::dividend), transactionItems.map(parser::transaction))
        }

        val needsInstruments = fills.any { it.currency == null && it.quantity?.signum() != 0 }
        val needsAccountCurrency = dividends.any { it.currency == null } || transactions.any { it.currency == null } ||
            fills.any { f -> f.walletCurrency == null && f.taxes.any { it.currency == null } }
        val accountCurrency = if (needsAccountCurrency) accountCurrencies[account.id] ?: client.accountCurrency(creds).also { accountCurrencies[account.id] = it } else null
        val instruments = if (needsInstruments) client.instruments(creds) else emptyMap()

        val result = withContext(Dispatchers.Default) {
            mapper.map(fills, dividends, transactions, account.baseCurrency, accountCurrency, instruments)
        }
        if (result.notes.isNotEmpty()) log.info("Trading 212: {} notes, e.g. {}", result.notes.size, result.notes.take(10))

        val executions = LinkedHashMap<String, BrokerExecution>()
        result.executions.forEach { executions.putIfAbsent(it.externalId, it) }
        val cash = LinkedHashMap<String, BrokerCashTransaction>()
        result.cashTransactions.forEach { cash.putIfAbsent(it.externalId, it) }

        return BrokerReport(
            executions = executions.values.filter { range == null || it.executedAt in range },
            cashTransactions = cash.values.filter { range == null || it.settledAt in range },
        )
    }

    /** Stop paging once every item of a page (with a readable time) is before the range. */
    private fun olderThan(range: DateRange?, timeOf: (JsonObject) -> Instant?): (List<JsonObject>) -> Boolean =
        if (range == null) { _ -> false } else { page ->
            val times = page.map(timeOf)
            times.isNotEmpty() && times.all { it != null && it.isBefore(range.from) }
        }
}
