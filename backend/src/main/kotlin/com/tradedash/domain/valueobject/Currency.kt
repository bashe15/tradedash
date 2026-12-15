package com.tradedash.domain.valueobject

/** ISO-4217 alphabetic currency code. */
@JvmInline
value class Currency private constructor(val code: String) {
    override fun toString(): String = code

    companion object {
        fun of(code: String): Currency {
            val normalized = code.trim().uppercase()
            require(normalized.length == 3 && normalized.all { it in 'A'..'Z' }) {
                "Invalid ISO-4217 currency code: '$code'"
            }
            return Currency(normalized)
        }

        val EUR: Currency = of("EUR")
        val USD: Currency = of("USD")
        val GBP: Currency = of("GBP")
    }
}
