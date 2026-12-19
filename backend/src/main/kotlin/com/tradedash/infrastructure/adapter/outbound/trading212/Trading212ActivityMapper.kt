package com.tradedash.infrastructure.adapter.outbound.trading212

import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.FinancialMath
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.safeDivide
import java.math.BigDecimal

/**
 * Maps Trading 212 records to broker-neutral port records.
 *
 * Assumptions (Trading 212 documents little of this; checked against the fixtures in test/resources/fixtures/trading212):
 * - Executions: only items with a non-zero filled quantity are kept; unfilled/cancelled/rejected orders are skipped.
 *   Sells may have a negative quantity: side comes from `side` when present, else from the sign; quantity is made positive.
 * - Idempotency key: `fill-<fill id>`, else `order-<order id>` (legacy items without fill id).
 * - Symbol: the instrument code without Trading 212's suffixes (`AAPL_US_EQ` -> `AAPL`, `VUSAl_EQ` -> `VUSA`,
 *   `BRK_B_US_EQ` -> `BRK.B`). The domain has no field for the full instrument code; the ISIN is kept when reported.
 * - Prices in pence (`GBX`) are converted to `GBP` (/100).
 * - fee = |sum of the fill's taxes/fees| converted to the trade currency. Taxes are reported in the account (wallet)
 *   currency; when that differs from the trade currency, the fill's `walletImpact.fxRate` is used. Its direction is not
 *   documented, so the mapper picks the reading (rate or 1/rate, x/÷100 for pence) that best reconciles
 *   quantity x price with `walletImpact.netValue` (within 10%), else the fee can't be converted and is left out (noted).
 * - That same rate is passed on as `fxRateToBase` when the wallet currency is the TradeDash account's base currency.
 * - Dividends: `amount` (net, already in the account currency unless `currency` says otherwise) as DIVIDEND.
 * - Transactions: DEPOSIT (+), WITHDRAW (-), FEE (-) by type whatever the reported sign; TRANSFER by sign as
 *   DEPOSIT/WITHDRAWAL; types containing INTEREST as INTEREST; anything else OTHER with the reported sign.
 */
class Trading212ActivityMapper {

    data class Result(
        val executions: List<BrokerExecution>,
        val cashTransactions: List<BrokerCashTransaction>,
        /** Human-readable notes on rows that were skipped or partly mapped. */
        val notes: List<String>,
    )

    /**
     * [accountCurrency] is Trading 212's account currency (needed for items that don't name a currency),
     * [instruments] the instrument list (needed for legacy order items without a currency); either may be null
     * when no item needs it. [baseCurrency] is the TradeDash account's base currency.
     */
    fun map(
        fills: List<Trading212Fill>,
        dividends: List<Trading212Dividend>,
        transactions: List<Trading212Transaction>,
        baseCurrency: Currency,
        accountCurrency: String? = null,
        instruments: Map<String, Trading212Instrument> = emptyMap(),
    ): Result {
        val notes = mutableListOf<String>()
        return Result(
            executions = fills.mapNotNull { mapFill(it, baseCurrency, accountCurrency, instruments, notes) },
            cashTransactions = dividends.mapNotNull { mapDividend(it, accountCurrency, notes) } +
                transactions.mapNotNull { mapTransaction(it, accountCurrency, notes) },
            notes = notes,
        )
    }

    private fun mapFill(
        f: Trading212Fill,
        baseCurrency: Currency,
        accountCurrency: String?,
        instruments: Map<String, Trading212Instrument>,
        notes: MutableList<String>,
    ): BrokerExecution? {
        if (f.fillId == null && f.orderId == null) throw IllegalArgumentException("Trading 212 order for ${f.ticker} without id")
        val id = f.externalId
        val signedQuantity = f.quantity
        if (signedQuantity == null || signedQuantity.signum() == 0) return skip(notes, id, "not filled (status ${f.status})")
        if (f.status.equals("REJECTED", ignoreCase = true)) return skip(notes, id, "rejected")
        val price = f.price ?: throw IllegalArgumentException("Trading 212 $id: filled without a fill price")
        val executedAt = f.executedAt ?: throw IllegalArgumentException("Trading 212 $id: filled without an execution time")
        val instrument = instruments[f.ticker]
        val reportedCurrency = f.currency ?: instrument?.currency
            ?: throw IllegalArgumentException("Trading 212 $id: no currency for ${f.ticker}")

        val trade = normalize(reportedCurrency, price)
        val quantity = signedQuantity.abs()
        val wallet = (f.walletCurrency ?: accountCurrency)?.let { normalize(it, BigDecimal.ONE).currency }
        // Wallet units per 1 unit of the (normalized) trade currency.
        val walletRate: BigDecimal? = when {
            wallet == null -> null
            wallet == trade.currency -> BigDecimal.ONE
            else -> reconcileRate(f.fxRate, quantity.multiply(trade.amount), f.walletNetValue)
        }

        var feeConverted = true
        val fee = f.taxes.fold(BigDecimal.ZERO) { sum, tax ->
            val taxCurrency = (tax.currency ?: wallet)?.let { normalize(it, tax.amount) }
            when {
                taxCurrency == null -> { feeConverted = false; sum }
                taxCurrency.currency == trade.currency -> sum.add(taxCurrency.amount)
                taxCurrency.currency == wallet && walletRate != null -> sum.add(taxCurrency.amount.safeDivide(walletRate))
                else -> { feeConverted = false; sum }
            }
        }.abs()
        if (!feeConverted) notes += "$id: a fee in another currency than ${trade.currency} could not be converted and was left out"

        val side = f.side ?: if (signedQuantity.signum() > 0) Side.BUY else Side.SELL
        return BrokerExecution(
            externalId = id,
            symbol = cleanSymbol(f.ticker),
            isin = f.isin ?: instrument?.isin,
            assetClass = assetClass(f.instrumentType ?: instrument?.type, f.ticker),
            side = side,
            quantity = quantity,
            price = trade.amount,
            fee = fee,
            currency = trade.currency,
            executedAt = executedAt,
            fxRateToBase = walletRate?.takeIf { wallet == baseCurrency.code && trade.currency != wallet && f.fxRate != null },
        )
    }

    private fun mapDividend(d: Trading212Dividend, accountCurrency: String?, notes: MutableList<String>): BrokerCashTransaction? {
        if (d.amount.signum() == 0) return skip(notes, d.externalId, "zero amount")
        val currency = d.currency ?: accountCurrency
            ?: throw IllegalArgumentException("Trading 212 ${d.externalId}: no currency")
        val money = normalize(currency, d.amount)
        return BrokerCashTransaction(
            externalId = d.externalId,
            type = CashTransactionType.DIVIDEND,
            symbol = d.ticker?.let(::cleanSymbol),
            amount = money.amount,
            currency = money.currency,
            settledAt = d.paidOn,
        )
    }

    private fun mapTransaction(t: Trading212Transaction, accountCurrency: String?, notes: MutableList<String>): BrokerCashTransaction? {
        if (t.amount.signum() == 0) return skip(notes, t.externalId, "zero amount")
        val currency = t.currency ?: accountCurrency
            ?: throw IllegalArgumentException("Trading 212 ${t.externalId}: no currency")
        val money = normalize(currency, t.amount)
        val abs = money.amount.abs()
        val type = t.type.trim().uppercase()
        val (cashType, amount) = when {
            type == "DEPOSIT" -> CashTransactionType.DEPOSIT to abs
            type == "WITHDRAW" || type == "WITHDRAWAL" -> CashTransactionType.WITHDRAWAL to abs.negate()
            type == "FEE" -> CashTransactionType.FEE to abs.negate()
            type == "TRANSFER" ->
                (if (money.amount.signum() > 0) CashTransactionType.DEPOSIT else CashTransactionType.WITHDRAWAL) to money.amount
            "INTEREST" in type -> CashTransactionType.INTEREST to money.amount
            else -> CashTransactionType.OTHER to money.amount
        }
        return BrokerCashTransaction(
            externalId = t.externalId,
            type = cashType,
            symbol = null,
            amount = amount,
            currency = money.currency,
            settledAt = t.dateTime,
        )
    }

    private fun <T> skip(notes: MutableList<String>, id: String, reason: String): T? {
        notes += "$id: $reason"
        return null
    }

    private data class Amount(val currency: String, val amount: BigDecimal)

    companion object {
        private val HUNDRED = BigDecimal(100)
        private val TOLERANCE = BigDecimal("0.10")

        /** Pence to pounds; everything else validated as an ISO code and upper-cased. */
        private fun normalize(currency: String, amount: BigDecimal): Amount =
            if (currency == "GBX" || currency == "GBp") Amount("GBP", amount.safeDivide(HUNDRED))
            else Amount(Currency.of(currency).code, amount)

        /**
         * Wallet units per 1 trade-currency unit, from Trading 212's [fxRate] whose direction is undocumented:
         * the candidate that turns [gross] (trade currency) into |[netValue]| (wallet currency) within 10% wins.
         * Null when there is no rate, no net value to check it against, or no candidate fits.
         */
        internal fun reconcileRate(fxRate: BigDecimal?, gross: BigDecimal, netValue: BigDecimal?): BigDecimal? {
            if (fxRate == null || fxRate.signum() <= 0 || netValue == null || netValue.signum() == 0 || gross.signum() == 0) return null
            val target = netValue.abs()
            val inverse = BigDecimal.ONE.safeDivide(fxRate)
            val candidates = listOf(fxRate, inverse, fxRate.multiply(HUNDRED), fxRate.safeDivide(HUNDRED), inverse.multiply(HUNDRED), inverse.safeDivide(HUNDRED))
            return candidates
                .map { it to gross.multiply(it, FinancialMath.MC).subtract(target).abs().safeDivide(target) }
                .filter { it.second <= TOLERANCE }
                .minByOrNull { it.second }
                ?.first
        }

        private val COUNTRY_SUFFIX = Regex("_[A-Z]{2}$")
        private val EXCHANGE_SUFFIX = Regex("^([A-Z0-9.]+)[a-z]{1,2}$")

        /** `AAPL_US_EQ` -> `AAPL`, `VUSAl_EQ` -> `VUSA`, `SAPd_EQ` -> `SAP`, `BRK_B_US_EQ` -> `BRK.B`. */
        fun cleanSymbol(ticker: String): String {
            var s = ticker.trim().removeSuffix("_EQ")
            s = COUNTRY_SUFFIX.replace(s, "")
            EXCHANGE_SUFFIX.matchEntire(s)?.let { s = it.groupValues[1] }
            return s.replace('_', '.').uppercase().ifEmpty { ticker.trim().uppercase() }.take(32)
        }

        fun assetClass(type: String?, ticker: String): AssetClass = when (type?.uppercase()) {
            "ETF" -> AssetClass.ETF
            "STOCK" -> AssetClass.STOCK
            "CRYPTO", "CRYPTOCURRENCY" -> AssetClass.CRYPTO
            null -> if (ticker.endsWith("_EQ")) AssetClass.STOCK else AssetClass.OTHER
            else -> AssetClass.OTHER
        }
    }
}
