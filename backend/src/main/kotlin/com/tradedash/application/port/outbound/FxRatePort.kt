package com.tradedash.application.port.outbound

import com.tradedash.domain.valueobject.Currency
import java.math.BigDecimal
import java.time.LocalDate

fun interface FxRatePort {
    /** Rate such that 1 [from] = rate [to], valid for [date]. */
    suspend fun rate(from: Currency, to: Currency, date: LocalDate): BigDecimal
}
