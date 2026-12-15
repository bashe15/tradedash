package com.tradedash.domain.valueobject

import java.time.Instant

/** Half-open time interval [from, toExclusive). */
data class DateRange(val from: Instant, val toExclusive: Instant) {
    init {
        require(from.isBefore(toExclusive)) { "DateRange 'from' ($from) must be before 'toExclusive' ($toExclusive)" }
    }

    operator fun contains(instant: Instant): Boolean = !instant.isBefore(from) && instant.isBefore(toExclusive)
}
