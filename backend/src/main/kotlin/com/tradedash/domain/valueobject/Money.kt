package com.tradedash.domain.valueobject

import java.math.BigDecimal

/** An amount in a specific currency. Equality ignores BigDecimal scale (10.0 EUR == 10.00 EUR). */
class Money(val amount: BigDecimal, val currency: Currency) : Comparable<Money> {

    operator fun plus(other: Money): Money = Money(amount.add(other.amount), sameCurrency(other))
    operator fun minus(other: Money): Money = Money(amount.subtract(other.amount), sameCurrency(other))
    operator fun unaryMinus(): Money = Money(amount.negate(), currency)
    operator fun times(factor: BigDecimal): Money = Money(amount.multiply(factor, FinancialMath.MC), currency)

    /** Converts using a rate expressed as "1 unit of this currency = [rate] units of [target]". */
    fun convert(rate: BigDecimal, target: Currency): Money {
        require(rate.isPositive()) { "FX rate must be positive: $rate" }
        if (target == currency) return this
        return Money(amount.multiply(rate, FinancialMath.MC), target)
    }

    fun abs(): Money = Money(amount.abs(), currency)
    fun isZero(): Boolean = amount.isZero()
    fun isPositive(): Boolean = amount.isPositive()
    fun isNegative(): Boolean = amount.isNegative()
    fun rounded(scale: Int = FinancialMath.DISPLAY_SCALE): Money = Money(amount.setScale(scale, FinancialMath.ROUNDING), currency)

    override fun compareTo(other: Money): Int = amount.compareTo(other.amount).also { sameCurrency(other) }

    private fun sameCurrency(other: Money): Currency {
        require(currency == other.currency) { "Currency mismatch: $currency vs ${other.currency}" }
        return currency
    }

    override fun equals(other: Any?): Boolean =
        other is Money && currency == other.currency && amount.compareTo(other.amount) == 0

    override fun hashCode(): Int = 31 * currency.hashCode() + amount.stripTrailingZeros().hashCode()
    override fun toString(): String = "${amount.toPlainString()} $currency"

    companion object {
        fun zero(currency: Currency): Money = Money(BigDecimal.ZERO, currency)
        fun of(amount: String, currency: Currency): Money = Money(BigDecimal(amount), currency)
    }
}
