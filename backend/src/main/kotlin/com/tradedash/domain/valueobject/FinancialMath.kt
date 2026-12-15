package com.tradedash.domain.valueobject

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Single source of truth for financial arithmetic.
 * All monetary math uses BigDecimal with HALF_EVEN (banker's) rounding.
 *
 * NOTE: never use Kotlin's `/` operator on BigDecimal — it keeps the dividend's scale.
 * Use [safeDivide] instead.
 */
object FinancialMath {
    val ROUNDING: RoundingMode = RoundingMode.HALF_EVEN
    val MC: MathContext = MathContext(34, ROUNDING) // IEEE 754 decimal128 precision
    const val STORAGE_SCALE: Int = 10
    const val DISPLAY_SCALE: Int = 2
}

fun BigDecimal.toStorageScale(): BigDecimal = setScale(FinancialMath.STORAGE_SCALE, FinancialMath.ROUNDING)

fun BigDecimal.safeDivide(divisor: BigDecimal): BigDecimal {
    require(divisor.signum() != 0) { "Division by zero" }
    return divide(divisor, FinancialMath.MC)
}

fun BigDecimal.isZero(): Boolean = signum() == 0
fun BigDecimal.isPositive(): Boolean = signum() > 0
fun BigDecimal.isNegative(): Boolean = signum() < 0

fun Iterable<BigDecimal>.sumDecimal(): BigDecimal = fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }
