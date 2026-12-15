package com.tradedash.domain.valueobject

@JvmInline
value class Ticker private constructor(val symbol: String) {
    override fun toString(): String = symbol

    companion object {
        fun of(symbol: String): Ticker {
            val normalized = symbol.trim().uppercase()
            require(normalized.isNotEmpty() && normalized.length <= 32) { "Invalid ticker: '$symbol'" }
            return Ticker(normalized)
        }
    }
}
