package com.tradedash.infrastructure.adapter.outbound.trading212

import com.tradedash.domain.valueobject.Side
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** One page of a Trading 212 history endpoint: `{ "items": [...], "nextPagePath": "/api/v0/...?cursor=..." | null }`. */
data class Trading212Page(val items: List<JsonObject>, val nextPagePath: String?)

/**
 * One filled order (or one fill of it) from `GET /api/v0/equity/history/orders`. Quantities and prices are exactly the
 * JSON number text. [quantity] keeps Trading 212's sign (sells may be negative). Currencies are as reported (may be GBX).
 */
data class Trading212Fill(
    val orderId: String?,
    val fillId: String?,
    val status: String?,
    val ticker: String,
    val isin: String?,
    val instrumentType: String?,
    val side: Side?,
    val quantity: BigDecimal?,
    val price: BigDecimal?,
    /** Instrument (trade) currency; null in the legacy shape, then taken from the instrument list. */
    val currency: String?,
    val executedAt: Instant?,
    val fillType: String?,
    val taxes: List<Trading212Tax>,
    /** Account ("wallet") currency the fill was settled in, when reported. */
    val walletCurrency: String?,
    /** Exchange rate between instrument and wallet currency, direction undocumented (see Trading212ActivityMapper). */
    val fxRate: BigDecimal?,
    /** Settled value in [walletCurrency] (fees included, sign as reported). */
    val walletNetValue: BigDecimal?,
) {
    val externalId: String get() = fillId?.let { "fill-$it" } ?: "order-${orderId ?: error("order without id")}"
}

/** A fee or tax on a fill (FX fee, stamp duty, SEC/FINRA fees, ...). [currency] null means the account currency. */
data class Trading212Tax(val name: String?, val amount: BigDecimal, val currency: String?)

/** `GET /api/v0/history/dividends`. [amount] is what was paid into the account (net of withholding). */
data class Trading212Dividend(
    val reference: String?,
    val ticker: String?,
    val amount: BigDecimal,
    /** Null in older responses: then it is the account currency. */
    val currency: String?,
    val paidOn: Instant,
    val type: String?,
) {
    /** Prefixed so it can't collide with a transaction reference (both end up in cash_transactions). */
    val externalId: String get() = "dividend-" + (reference ?: "$ticker-$paidOn-${amount.toPlainString()}")
}

/** `GET /api/v0/history/transactions`: deposits, withdrawals, fees, transfers. */
data class Trading212Transaction(
    val reference: String?,
    val type: String,
    val amount: BigDecimal,
    val currency: String?,
    val dateTime: Instant,
) {
    val externalId: String get() = "tx-" + (reference ?: "$type-$dateTime-${amount.toPlainString()}")
}

/** Instrument metadata (`GET /api/v0/equity/metadata/instruments`), only needed for legacy order items without a currency. */
data class Trading212Instrument(val ticker: String, val currency: String?, val isin: String?, val type: String?)

/**
 * Tolerant reader for Trading 212 public API (v0) JSON.
 *
 * - Numbers are read from the JSON text into [BigDecimal] (kotlinx keeps the literal), never through `Double`.
 *   Numbers sent as strings are accepted too.
 * - Unknown fields are ignored; missing optional fields become null.
 * - Order history comes in two shapes, both supported:
 *   - current (2025+): `{ "order": { id, ticker, side, status, currency, instrument: { isin, currency, ... }, ... },
 *     "fill": { id, quantity, price, filledAt, type, walletImpact: { currency, netValue, fxRate, taxes: [...] } } }`
 *   - legacy (flat): `{ id, fillId, ticker, status, fillPrice, filledQuantity, dateExecuted, fillType, taxes: [...] }`
 * - Timestamps are ISO-8601; without an offset they are read as UTC.
 */
class Trading212JsonParser {

    fun page(body: String): Trading212Page {
        val root = parse(body)
        return when (root) {
            is JsonArray -> Trading212Page(root.filterIsInstance<JsonObject>(), null)
            is JsonObject -> Trading212Page(
                items = (root["items"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty(),
                nextPagePath = root.str("nextPagePath"),
            )
            else -> throw Trading212Exception("Unexpected Trading 212 response (not a JSON object or array)", retryable = false)
        }
    }

    fun objectOf(body: String): JsonObject = parse(body) as? JsonObject
        ?: throw Trading212Exception("Unexpected Trading 212 response (not a JSON object)", retryable = false)

    /** Account currency from `/equity/account/summary` (`currency`) or `/equity/account/info` (`currencyCode`). */
    fun accountCurrency(body: String): String? = objectOf(body).let { it.str("currency") ?: it.str("currencyCode") }

    fun instruments(body: String): Map<String, Trading212Instrument> =
        (parse(body) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { o ->
            val ticker = o.str("ticker") ?: return@mapNotNull null
            Trading212Instrument(ticker, o.str("currencyCode") ?: o.str("currency"), o.str("isin"), o.str("type"))
        }.associateBy { it.ticker }

    fun fill(item: JsonObject): Trading212Fill {
        val order = item.obj("order")
        return if (order != null) currentShape(order, item.obj("fill")) else legacyShape(item)
    }

    private fun currentShape(order: JsonObject, fill: JsonObject?): Trading212Fill {
        val instrument = order.obj("instrument")
        val wallet = fill?.obj("walletImpact")
        val walletCurrency = wallet?.str("currency")
        return Trading212Fill(
            orderId = order.str("id"),
            fillId = fill?.str("id"),
            status = order.str("status"),
            ticker = order.str("ticker") ?: instrument?.str("ticker") ?: throw missing("order ${order.str("id")}", "ticker"),
            isin = instrument?.str("isin") ?: order.str("isin"),
            instrumentType = instrument?.str("type"),
            side = order.str("side")?.let(::side),
            quantity = fill?.dec("quantity") ?: order.dec("filledQuantity"),
            price = fill?.dec("price") ?: order.dec("fillPrice"),
            currency = order.str("currency") ?: instrument?.str("currency"),
            executedAt = fill?.time("filledAt") ?: order.time("dateExecuted") ?: order.time("filledAt"),
            fillType = fill?.str("type"),
            taxes = taxes(wallet?.get("taxes") ?: fill?.get("taxes"), walletCurrency),
            walletCurrency = walletCurrency,
            fxRate = wallet?.dec("fxRate"),
            walletNetValue = wallet?.dec("netValue"),
        )
    }

    private fun legacyShape(o: JsonObject): Trading212Fill = Trading212Fill(
        orderId = o.str("id"),
        fillId = o.str("fillId"),
        status = o.str("status"),
        ticker = o.str("ticker") ?: throw missing("order ${o.str("id")}", "ticker"),
        isin = o.str("isin"),
        instrumentType = null,
        side = o.str("side")?.let(::side),
        quantity = o.dec("filledQuantity"),
        price = o.dec("fillPrice"),
        currency = o.str("currency") ?: o.str("currencyCode"),
        executedAt = o.time("dateExecuted") ?: o.time("dateModified"),
        fillType = o.str("fillType"),
        taxes = taxes(o["taxes"], null),
        walletCurrency = null,
        fxRate = null,
        walletNetValue = null,
    )

    private fun taxes(element: JsonElement?, defaultCurrency: String?): List<Trading212Tax> =
        (element as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { t ->
            val amount = t.dec("quantity") ?: t.dec("amount") ?: t.dec("value") ?: return@mapNotNull null
            Trading212Tax(t.str("name"), amount, t.str("currency") ?: defaultCurrency)
        }

    fun dividend(o: JsonObject): Trading212Dividend {
        val label = "dividend ${o.str("reference")}"
        return Trading212Dividend(
            reference = o.str("reference"),
            ticker = o.str("ticker") ?: o.obj("instrument")?.str("ticker"),
            amount = o.dec("amount") ?: throw missing(label, "amount"),
            currency = o.str("currency"),
            paidOn = o.time("paidOn") ?: throw missing(label, "paidOn"),
            type = o.str("type"),
        )
    }

    fun transaction(o: JsonObject): Trading212Transaction {
        val label = "transaction ${o.str("reference")}"
        return Trading212Transaction(
            reference = o.str("reference"),
            type = o.str("type") ?: throw missing(label, "type"),
            amount = o.dec("amount") ?: throw missing(label, "amount"),
            currency = o.str("currency"),
            dateTime = o.time("dateTime") ?: throw missing(label, "dateTime"),
        )
    }

    /** When the item happened, for range filtering and early pagination stop; null when it can't be read. */
    fun orderTime(o: JsonObject): Instant? = runCatching { fill(o).executedAt }.getOrNull()
        ?: o.obj("order")?.time("createdAt") ?: o.time("dateCreated")

    fun dividendTime(o: JsonObject): Instant? = runCatching { o.time("paidOn") }.getOrNull()
    fun transactionTime(o: JsonObject): Instant? = runCatching { o.time("dateTime") }.getOrNull()

    private fun parse(body: String): JsonElement = try {
        Json.parseToJsonElement(body)
    } catch (e: SerializationException) {
        // The body may hold account data: never include it or the parser message (which quotes it).
        throw Trading212Exception("Malformed JSON from Trading 212 (${body.length} characters)", retryable = false)
    }

    private fun missing(what: String, field: String) = IllegalArgumentException("Trading 212 $what: missing '$field'")

    private fun side(value: String): Side? = when (value.uppercase()) {
        "BUY" -> Side.BUY
        "SELL" -> Side.SELL
        else -> null
    }
}

internal fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject

internal fun JsonObject.str(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject.dec(name: String): BigDecimal? = str(name)?.let {
    it.toBigDecimalOrNull() ?: throw IllegalArgumentException("Trading 212 field '$name' is not a number: '$it'")
}

internal fun JsonObject.time(name: String): Instant? = str(name)?.let(::parseTrading212Time)

/** ISO-8601 with offset (`2025-03-10T14:30:01.123Z`, `...+01:00`) or without (read as UTC). */
internal fun parseTrading212Time(value: String): Instant = try {
    OffsetDateTime.parse(value).toInstant()
} catch (e: DateTimeParseException) {
    try {
        LocalDateTime.parse(value).toInstant(ZoneOffset.UTC)
    } catch (e2: DateTimeParseException) {
        throw IllegalArgumentException("Unsupported Trading 212 date/time '$value'")
    }
}
