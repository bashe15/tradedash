package com.tradedash.application.port.outbound

import com.tradedash.domain.model.BrokerAccount
import com.tradedash.domain.model.BrokerCredentials
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.BrokerType
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Side
import java.math.BigDecimal
import java.time.Instant

/**
 * Fetches raw activity from a broker. Implemented by the IBKR Flex and Trading 212 adapters.
 * Adapters normalize broker-specific formats (signs, action names) but do not need to know
 * the account's base currency — FX conversion happens in the application layer.
 */
interface BrokerReportPort {
    val broker: BrokerType
    /** [credentials] come from the database (decrypted); the application has already checked they haven't expired. */
    suspend fun fetchReport(account: BrokerAccount, credentials: BrokerCredentials, range: DateRange?): BrokerReport
}

data class BrokerReport(
    val executions: List<BrokerExecution>,
    val cashTransactions: List<BrokerCashTransaction>,
)

data class BrokerExecution(
    val externalId: String,
    val symbol: String,
    val isin: String?,
    val assetClass: AssetClass,
    val side: Side,
    /** Positive. */
    val quantity: BigDecimal,
    val price: BigDecimal,
    /** Non-negative cost in [currency]. */
    val fee: BigDecimal,
    val currency: String,
    val executedAt: Instant,
    val multiplier: BigDecimal = BigDecimal.ONE,
    /** Optional broker-provided rate to the account base currency (IBKR supplies `fxRateToBase`). */
    val fxRateToBase: BigDecimal? = null,
)

data class BrokerCashTransaction(
    val externalId: String,
    val type: CashTransactionType,
    val symbol: String?,
    /** Signed from the account's perspective. */
    val amount: BigDecimal,
    val currency: String,
    val settledAt: Instant,
    val fxRateToBase: BigDecimal? = null,
)
