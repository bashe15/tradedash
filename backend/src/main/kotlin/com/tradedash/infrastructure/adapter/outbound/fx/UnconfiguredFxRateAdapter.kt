package com.tradedash.infrastructure.adapter.outbound.fx

import com.tradedash.application.port.outbound.FxRatePort
import com.tradedash.domain.valueobject.Currency
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Placeholder until a real FX source (e.g. ECB reference rates) is implemented.
 * Same-currency and broker-supplied rates never reach this port, so syncs still work for those cases;
 * anything else fails the sync run with a clear message.
 */
class UnconfiguredFxRateAdapter : FxRatePort {
    override suspend fun rate(from: Currency, to: Currency, date: LocalDate): BigDecimal =
        throw UnsupportedOperationException("No FX rate provider configured (needed $from->$to on $date)")
}
