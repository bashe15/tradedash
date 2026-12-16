package com.tradedash.infrastructure.adapter.inbound.rest.routes

import com.tradedash.application.port.TradeFilter
import com.tradedash.application.port.inbound.DashboardQuery
import com.tradedash.application.port.inbound.GetDashboardMetricsUseCase
import com.tradedash.application.port.inbound.GetOpenPositionsUseCase
import com.tradedash.application.port.inbound.GetTradesUseCase
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Ticker
import com.tradedash.infrastructure.adapter.inbound.rest.ClosedTradeResponse
import com.tradedash.infrastructure.adapter.inbound.rest.DashboardResponse
import com.tradedash.infrastructure.adapter.inbound.rest.OpenPositionResponse
import com.tradedash.infrastructure.adapter.inbound.rest.intQuery
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** Read-only views for the dashboard: closed trades, open positions and portfolio metrics. */
fun Route.statsRoutes(
    trades: GetTradesUseCase,
    positions: GetOpenPositionsUseCase,
    metrics: GetDashboardMetricsUseCase,
) {
    get("/api/trades") {
        val filter = TradeFilter(
            accountIds = call.accountIdsQuery(),
            ticker = call.request.queryParameters["ticker"]?.takeIf { it.isNotBlank() }?.let(Ticker::of),
            range = call.dateRangeQuery(ZoneOffset.UTC),
            limit = call.intQuery("limit", 100),
            offset = call.intQuery("offset", 0),
        )
        call.respond(trades.getTrades(filter).map(ClosedTradeResponse::of))
    }
    get("/api/positions") {
        call.respond(positions.getOpenPositions(call.accountIdsQuery()).map(OpenPositionResponse::of))
    }
    get("/api/dashboard") {
        val zone = call.request.queryParameters["zone"]?.let {
            try {
                ZoneId.of(it)
            } catch (e: DateTimeException) {
                throw BadRequestException("'$it' is not a valid time zone")
            }
        } ?: ZoneOffset.UTC
        val query = DashboardQuery(call.accountIdsQuery(), call.dateRangeQuery(zone), zone)
        call.respond(DashboardResponse.of(metrics.getMetrics(query)))
    }
}

/** Repeated `accountId` query parameters; none means all accounts. */
private fun RoutingCall.accountIdsQuery(): Set<AccountId>? {
    val values = request.queryParameters.getAll("accountId")?.filter { it.isNotBlank() }
    if (values.isNullOrEmpty()) return null
    return values.map {
        try {
            AccountId(UUID.fromString(it))
        } catch (e: IllegalArgumentException) {
            throw BadRequestException("'$it' is not a valid UUID")
        }
    }.toSet()
}

/** Optional `from` / `to` dates (inclusive), read as calendar days in [zone]. */
private fun RoutingCall.dateRangeQuery(zone: ZoneId): DateRange? {
    fun date(name: String): LocalDate? = request.queryParameters[name]?.takeIf { it.isNotBlank() }?.let {
        try {
            LocalDate.parse(it)
        } catch (e: DateTimeException) {
            throw BadRequestException("Query parameter '$name' must be a date (yyyy-MM-dd)")
        }
    }
    val from = date("from")
    val to = date("to")
    if (from == null && to == null) return null
    if (from != null && to != null && to.isBefore(from)) throw BadRequestException("'to' must not be before 'from'")
    val start = (from ?: LocalDate.of(1970, 1, 1)).atStartOfDay(zone).toInstant()
    val end = (to ?: LocalDate.of(9999, 12, 30)).plusDays(1).atStartOfDay(zone).toInstant()
    return DateRange(start, end)
}
