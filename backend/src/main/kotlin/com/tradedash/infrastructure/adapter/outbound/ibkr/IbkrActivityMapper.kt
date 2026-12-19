package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.tradedash.application.port.outbound.BrokerCashTransaction
import com.tradedash.application.port.outbound.BrokerExecution
import com.tradedash.application.port.outbound.BrokerPositionMark
import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Side
import com.tradedash.domain.valueobject.safeDivide
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Maps IBKR Flex rows to broker-neutral port records.
 *
 * - Only EXECUTION-level trades and DETAIL-level cash rows are used (summaries/orders/lots are skipped).
 * - Idempotency key: ibExecID, falling back to tradeID / transactionID.
 * - fee = -(ibCommission + taxes), converted to the trade currency if commission was charged in IBKR base currency.
 * - IBKR's fxRateToBase is only passed on when IBKR's base currency matches the TradeDash account's.
 */
class IbkrActivityMapper(
    private val zone: ZoneId,
    private val includeForexConversions: Boolean = false,
) {
    data class Result(
        val executions: List<BrokerExecution>,
        val cashTransactions: List<BrokerCashTransaction>,
        /** Human-readable reasons for rows that were intentionally ignored. */
        val skipped: List<String>,
        /** Mark prices from the Open Positions section; null when the query doesn't include it. */
        val positionMarks: List<BrokerPositionMark>? = null,
    )

    fun map(statement: IbkrFlexStatement, accountBaseCurrency: Currency): Result {
        val ibkrBase = statement.baseCurrency?.let(Currency::of)
        val useIbkrFxRates = ibkrBase == null || ibkrBase == accountBaseCurrency
        val skipped = mutableListOf<String>()
        val executions = statement.trades.mapNotNull { mapTrade(Row("trade", it), ibkrBase, useIbkrFxRates, skipped) }
        val cash = statement.cashTransactions.mapNotNull { mapCash(Row("cash transaction", it), useIbkrFxRates, skipped) }
        val marks = statement.openPositions?.mapNotNull { mapOpenPosition(Row("open position", it), statement.toDate, useIbkrFxRates, skipped) }
        return Result(executions, cash, skipped, marks)
    }

    /** SUMMARY-level rows only (LOT rows repeat the same instrument per lot). */
    private fun mapOpenPosition(r: Row, statementToDate: String?, useFx: Boolean, skipped: MutableList<String>): BrokerPositionMark? {
        val symbol = r.required("?", "symbol")
        r.str("levelOfDetail")?.let { if (!it.equals("SUMMARY", ignoreCase = true)) return null }
        val markPrice = r.dec(symbol, "markPrice") ?: return skip(skipped, symbol, "open position without markPrice")
        val reportDate = r.str("reportDate") ?: statementToDate ?: return skip(skipped, symbol, "open position without reportDate")
        return BrokerPositionMark(
            symbol = symbol,
            markPrice = markPrice,
            currency = r.required(symbol, "currency"),
            markedAt = parseIbkrDateTime(reportDate, zone),
            fxRateToBase = if (useFx) r.dec(symbol, "fxRateToBase")?.takeIf { it.signum() > 0 } else null,
        )
    }

    private fun mapTrade(r: Row, ibkrBase: Currency?, useFx: Boolean, skipped: MutableList<String>): BrokerExecution? {
        val id = r.str("ibExecID") ?: r.str("tradeID") ?: r.str("transactionID")
            ?: throw IllegalArgumentException("IBKR trade without ibExecID/tradeID/transactionID")
        r.str("levelOfDetail")?.let { if (!it.equals("EXECUTION", ignoreCase = true)) return skip(skipped, id, "levelOfDetail=$it") }
        val buySell = r.str("buySell").orEmpty()
        if (buySell.contains("(Ca.)")) return skip(skipped, id, "cancellation '$buySell' (not supported yet)")
        val category = r.str("assetCategory").orEmpty().uppercase()
        if (category == "CASH" && !includeForexConversions) return skip(skipped, id, "forex conversion ${r.str("symbol")}")

        val signedQuantity = r.dec(id, "quantity") ?: throw r.missing(id, "quantity")
        if (signedQuantity.signum() == 0) return skip(skipped, id, "zero quantity")
        val side = when {
            buySell.startsWith("BUY", ignoreCase = true) -> Side.BUY
            buySell.startsWith("SELL", ignoreCase = true) -> Side.SELL
            signedQuantity.signum() > 0 -> Side.BUY
            else -> Side.SELL
        }

        val currency = Currency.of(r.required(id, "currency"))
        val fxRate = r.dec(id, "fxRateToBase")
        val commission = r.dec(id, "ibCommission") ?: BigDecimal.ZERO
        val commissionCurrency = r.str("ibCommissionCurrency")?.let(Currency::of) ?: currency
        val commissionInTradeCurrency = when {
            commission.signum() == 0 || commissionCurrency == currency -> commission
            commissionCurrency == ibkrBase && fxRate != null && fxRate.signum() > 0 -> commission.safeDivide(fxRate)
            else -> throw IllegalArgumentException("IBKR trade $id: commission in $commissionCurrency cannot be converted to $currency")
        }
        // IBKR reports costs as negative numbers; a positive net (exchange rebate) is clamped to zero cost.
        val fee = commissionInTradeCurrency.add(r.dec(id, "taxes") ?: BigDecimal.ZERO).negate().max(BigDecimal.ZERO)

        return BrokerExecution(
            externalId = id,
            symbol = r.required(id, "symbol"),
            isin = r.str("isin"),
            assetClass = assetClass(category, r.str("subCategory")),
            side = side,
            quantity = signedQuantity.abs(),
            price = r.dec(id, "tradePrice") ?: throw r.missing(id, "tradePrice"),
            fee = fee,
            currency = currency.code,
            executedAt = parseIbkrDateTime(r.str("dateTime") ?: r.required(id, "tradeDate"), zone),
            multiplier = r.dec(id, "multiplier")?.takeIf { it.signum() > 0 } ?: BigDecimal.ONE,
            fxRateToBase = fxRate?.takeIf { useFx && it.signum() > 0 },
        )
    }

    private fun mapCash(r: Row, useFx: Boolean, skipped: MutableList<String>): BrokerCashTransaction? {
        // Summary rows carry no transaction id, so filter them before requiring one.
        val label = r.str("transactionID") ?: "${r.str("type")}/${r.str("currency")}"
        r.str("levelOfDetail")?.let { if (!it.equals("DETAIL", ignoreCase = true)) return skip(skipped, label, "levelOfDetail=$it") }
        if (r.str("currency").equals("BASE_SUMMARY", ignoreCase = true)) return skip(skipped, label, "base currency summary")
        val id = r.str("transactionID") ?: r.str("actionID")
            ?: throw IllegalArgumentException("IBKR cash transaction without transactionID ($label)")
        val currencyCode = r.required(id, "currency")
        val amount = r.dec(id, "amount") ?: throw r.missing(id, "amount")
        if (amount.signum() == 0) return skip(skipped, id, "zero amount")

        return BrokerCashTransaction(
            externalId = id,
            type = cashType(r.required(id, "type"), amount),
            symbol = r.str("symbol"),
            amount = amount,
            currency = Currency.of(currencyCode).code,
            settledAt = parseIbkrDateTime(r.str("dateTime") ?: r.str("settleDate") ?: r.required(id, "reportDate"), zone),
            fxRateToBase = r.dec(id, "fxRateToBase")?.takeIf { useFx && it.signum() > 0 },
        )
    }

    private fun <T> skip(skipped: MutableList<String>, id: String, reason: String): T? {
        skipped += "$id: $reason"
        return null
    }

    private class Row(val kind: String, val attributes: Map<String, String>) {
        fun str(name: String): String? = attributes[name]?.takeIf { it.isNotBlank() }
        fun required(id: String, name: String): String = str(name) ?: throw missing(id, name)
        fun dec(id: String, name: String): BigDecimal? = str(name)?.let {
            it.replace(",", "").toBigDecimalOrNull() ?: throw IllegalArgumentException("IBKR $kind $id: '$name' is not a number: '$it'")
        }
        fun missing(id: String, name: String) = IllegalArgumentException("IBKR $kind $id: missing '$name'")
    }

    companion object {
        fun assetClass(category: String, subCategory: String?): AssetClass = when (category.uppercase()) {
            "STK" -> if (subCategory.equals("ETF", ignoreCase = true)) AssetClass.ETF else AssetClass.STOCK
            "OPT", "FOP", "FSFOP" -> AssetClass.OPTION
            "FUT", "FSFUT" -> AssetClass.FUTURE
            "CASH" -> AssetClass.FOREX
            "BOND", "BILL" -> AssetClass.BOND
            "CRYPTO" -> AssetClass.CRYPTO
            else -> AssetClass.OTHER
        }

        fun cashType(ibkrType: String, amount: BigDecimal): CashTransactionType = when (ibkrType.trim().lowercase()) {
            "dividends", "payment in lieu of dividends" -> CashTransactionType.DIVIDEND
            "withholding tax", "871(m) withholding" -> CashTransactionType.WITHHOLDING_TAX
            "deposits/withdrawals", "deposits & withdrawals" ->
                if (amount.signum() > 0) CashTransactionType.DEPOSIT else CashTransactionType.WITHDRAWAL
            "broker interest received", "broker interest paid", "bond interest received", "bond interest paid" ->
                CashTransactionType.INTEREST
            "other fees", "commission adjustments", "advisor fees" -> CashTransactionType.FEE
            else -> CashTransactionType.OTHER
        }
    }
}

private val COMPACT_DATE = Regex("""\d{8}""")
private val ISO_DATE = Regex("""\d{4}-\d{2}-\d{2}""")
private val COMPACT_TIME = Regex("""\d{6}""")
private val ISO_TIME = Regex("""\d{2}:\d{2}(:\d{2})?""")

/**
 * Parses Flex date/times: "20250106;093512", "2025-01-06;09:35:12", "2025-01-06 09:35:12",
 * "2025-01-06T09:35:12" or a bare date (interpreted as start of day in [zone]).
 */
internal fun parseIbkrDateTime(value: String, zone: ZoneId): Instant {
    val parts = value.trim().split(';', ' ', 'T', ',').filter { it.isNotEmpty() }
    require(parts.isNotEmpty()) { "Empty IBKR date/time" }
    val date = when {
        COMPACT_DATE.matches(parts[0]) -> LocalDate.parse(parts[0], DateTimeFormatter.BASIC_ISO_DATE)
        ISO_DATE.matches(parts[0]) -> LocalDate.parse(parts[0])
        else -> throw IllegalArgumentException("Unsupported IBKR date '$value' — set the Flex query date format to yyyyMMdd")
    }
    val time = parts.getOrNull(1)?.let {
        when {
            COMPACT_TIME.matches(it) -> LocalTime.parse(it, DateTimeFormatter.ofPattern("HHmmss"))
            ISO_TIME.matches(it) -> LocalTime.parse(it)
            else -> throw IllegalArgumentException("Unsupported IBKR time '$value' — set the Flex query time format to HHmmss")
        }
    } ?: LocalTime.MIDNIGHT
    return date.atTime(time).atZone(zone).toInstant()
}
