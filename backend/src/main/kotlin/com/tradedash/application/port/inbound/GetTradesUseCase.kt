package com.tradedash.application.port.inbound

import com.tradedash.application.port.TradeFilter
import com.tradedash.domain.model.ClosedTrade

interface GetTradesUseCase {
    suspend fun getTrades(filter: TradeFilter): List<ClosedTrade>
}
