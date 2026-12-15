package com.tradedash.application.port

import com.tradedash.domain.valueobject.AccountId
import com.tradedash.domain.valueobject.DateRange
import com.tradedash.domain.valueobject.Ticker

/** Filter for closed trades; [range] applies to exit time. [accountIds] null = all accounts. */
data class TradeFilter(
    val accountIds: Set<AccountId>? = null,
    val ticker: Ticker? = null,
    val range: DateRange? = null,
    val limit: Int? = null,
    val offset: Int = 0,
) {
    init {
        require(limit == null || limit > 0) { "limit must be positive" }
        require(offset >= 0) { "offset must not be negative" }
    }
}
