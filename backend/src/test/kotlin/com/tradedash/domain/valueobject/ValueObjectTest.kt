package com.tradedash.domain.valueobject

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant

class ValueObjectTest {
    @Test fun `money equality ignores scale`() {
        assertEquals(Money.of("10.0", Currency.EUR), Money.of("10.00", Currency.EUR))
        assertEquals(Money.of("10.0", Currency.EUR).hashCode(), Money.of("10.00", Currency.EUR).hashCode())
    }

    @Test fun `money arithmetic rejects currency mismatch`() {
        assertThrows<IllegalArgumentException> { Money.of("1", Currency.EUR) + Money.of("1", Currency.USD) }
    }

    @Test fun `money conversion and banker's rounding`() {
        assertEquals(Money.of("92.50", Currency.EUR), Money.of("100", Currency.USD).convert("0.925".toBigDecimal(), Currency.EUR))
        assertEquals("0.12", Money.of("0.125", Currency.EUR).rounded().amount.toPlainString())
        assertEquals("0.14", Money.of("0.135", Currency.EUR).rounded().amount.toPlainString())
    }

    @Test fun `currency and ticker are normalized and validated`() {
        assertEquals(Currency.USD, Currency.of(" usd "))
        assertThrows<IllegalArgumentException> { Currency.of("US") }
        assertEquals("BRK.B", Ticker.of(" brk.b ").symbol)
        assertThrows<IllegalArgumentException> { Ticker.of("  ") }
    }

    @Test fun `date range is half open`() {
        val r = DateRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-02-01T00:00:00Z"))
        assertTrue(Instant.parse("2025-01-01T00:00:00Z") in r)
        assertFalse(Instant.parse("2025-02-01T00:00:00Z") in r)
    }

    @Test fun `safeDivide keeps precision unlike the kotlin operator`() {
        assertEquals(0, "0.3333333333".toBigDecimal().compareTo(java.math.BigDecimal.ONE.safeDivide(3.toBigDecimal()).toStorageScale()))
    }
}
