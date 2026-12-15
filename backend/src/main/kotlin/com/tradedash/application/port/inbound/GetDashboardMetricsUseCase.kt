package com.tradedash.application.port.inbound

import com.tradedash.domain.service.PortfolioMetrics
import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.DateRange
import java.time.ZoneId
import java.time.ZoneOffset

interface GetDashboardMetricsUseCase {
    suspend fun getMetrics(query: DashboardQuery): PortfolioMetrics
}

/** [accountIds] null = all accounts (they must share a base currency). [zone] controls daily/monthly bucketing. */
data class DashboardQuery(
    val accountIds: Set<AccountId>? = null,
    val range: DateRange? = null,
    val zone: ZoneId = ZoneOffset.UTC,
)
