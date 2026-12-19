package com.tradedash.infrastructure.adapter.outbound.ibkr

import com.tradedash.domain.model.CashTransactionType
import com.tradedash.domain.valueobject.AssetClass
import com.tradedash.domain.valueobject.Currency
import com.tradedash.domain.valueobject.Side
import com.tradedash.support.assertDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.ZoneId

class IbkrFlexStatementParserAndMapperTest {
    private val statement = IbkrFlexStatementParser().parse(fixture("activity-statement.xml")).single()
    private val mapper = IbkrActivityMapper(ZoneId.of("America/New_York"))

    @Test fun `parser extracts account, base currency and raw rows only`() {
        assertEquals("U0000001", statement.accountId)
        assertEquals("EUR", statement.baseCurrency)
        assertEquals(7, statement.trades.size) // <Lot> rows are ignored
        assertEquals(1, statement.openPositions?.size)
        assertEquals(8, statement.cashTransactions.size)
        assertTrue("isin" !in statement.cashTransactions[2]) // blank attributes dropped
    }

    @Test fun `maps open positions to mark prices`() {
        val mark = mapper.map(statement, Currency.EUR).positionMarks!!.single()
        assertEquals("AAPL", mark.symbol)
        assertDecimal("245", mark.markPrice)
        assertEquals("USD", mark.currency)
        // No reportDate on the row: the statement's toDate (20250131) in the IBKR zone.
        assertEquals(Instant.parse("2025-01-31T05:00:00Z"), mark.markedAt)
    }

    @Test fun `a query without an Open Positions section reports no marks`() {
        val xml = fixture("activity-statement.xml").replace(Regex("<OpenPositions>.*?</OpenPositions>", RegexOption.DOT_MATCHES_ALL), "")
        val noSection = IbkrFlexStatementParser().parse(xml).single()
        assertNull(noSection.openPositions)
        assertNull(mapper.map(noSection, Currency.EUR).positionMarks)
    }

    @Test fun `maps executions`() {
        val result = mapper.map(statement, Currency.EUR)
        val byId = result.executions.associateBy { it.externalId }
        assertEquals(setOf("0000e0d5.677b1a2c.01.01", "0000e0d5.677b1a2c.02.01", "0000f1a2.677b1a2c.01.01", "0000a9b8.677b1a2c.01.01"), byId.keys)

        val buy = byId.getValue("0000e0d5.677b1a2c.01.01")
        assertEquals(Side.BUY, buy.side)
        assertEquals(AssetClass.STOCK, buy.assetClass)
        assertEquals("AAPL", buy.symbol)
        assertEquals("US0378331005", buy.isin)
        assertEquals("USD", buy.currency)
        assertDecimal("10", buy.quantity)
        assertDecimal("243.36", buy.price)
        assertDecimal("1", buy.fee)
        assertDecimal("0.9612", buy.fxRateToBase)
        assertEquals(Instant.parse("2025-01-06T14:35:12Z"), buy.executedAt) // 09:35:12 New York (EST)

        val sell = byId.getValue("0000e0d5.677b1a2c.02.01")
        assertEquals(Side.SELL, sell.side)
        assertDecimal("4", sell.quantity)
        assertDecimal("2", sell.fee) // 1.92 EUR commission / 0.96 = 2 USD

        val etf = byId.getValue("0000f1a2.677b1a2c.01.01")
        assertEquals(AssetClass.ETF, etf.assetClass)
        assertDecimal("1.35", etf.fee) // commission + taxes

        val option = byId.getValue("0000a9b8.677b1a2c.01.01")
        assertEquals(AssetClass.OPTION, option.assetClass)
        assertDecimal("100", option.multiplier)
    }

    @Test fun `skips orders, forex conversions and cancellations with reasons`() {
        val skipped = mapper.map(statement, Currency.EUR).skipped
        assertEquals(4, skipped.size, skipped.toString())
        assertTrue(skipped.any { "levelOfDetail=ORDER" in it })
        assertTrue(skipped.any { "forex conversion EUR.USD" in it })
        assertTrue(skipped.any { "cancellation" in it })
        assertTrue(skipped.any { "levelOfDetail=SUMMARY" in it })
    }

    @Test fun `forex conversions can be included`() {
        val withFx = IbkrActivityMapper(ZoneId.of("America/New_York"), includeForexConversions = true).map(statement, Currency.EUR)
        assertEquals(AssetClass.FOREX, withFx.executions.single { it.symbol == "EUR.USD" }.assetClass)
    }

    @Test fun `maps cash transactions`() {
        val cash = mapper.map(statement, Currency.EUR).cashTransactions.associateBy { it.externalId }
        assertEquals(7, cash.size)
        assertEquals(CashTransactionType.DIVIDEND, cash.getValue("5001").type)
        assertEquals("AAPL", cash.getValue("5001").symbol)
        assertDecimal("0.97", cash.getValue("5001").fxRateToBase)
        assertEquals(Instant.parse("2025-01-14T05:00:00Z"), cash.getValue("5001").settledAt)
        assertEquals(CashTransactionType.WITHHOLDING_TAX, cash.getValue("5002").type)
        assertEquals(CashTransactionType.DEPOSIT, cash.getValue("5003").type)
        assertNull(cash.getValue("5003").symbol)
        assertEquals(CashTransactionType.WITHDRAWAL, cash.getValue("5004").type)
        assertEquals(CashTransactionType.INTEREST, cash.getValue("5005").type)
        assertEquals(CashTransactionType.FEE, cash.getValue("5006").type)
        assertEquals(CashTransactionType.OTHER, cash.getValue("5007").type)
    }

    @Test fun `ibkr fx rates are dropped when the account base currency differs`() {
        val result = mapper.map(statement, Currency.USD)
        assertTrue(result.executions.all { it.fxRateToBase == null })
        assertTrue(result.cashTransactions.all { it.fxRateToBase == null })
    }

    @Test fun `date time formats`() {
        val ny = ZoneId.of("America/New_York")
        val expected = Instant.parse("2025-07-01T13:30:00Z") // EDT
        listOf("20250701;093000", "2025-07-01;09:30:00", "2025-07-01 09:30:00", "2025-07-01T09:30:00", "20250701 093000")
            .forEach { assertEquals(expected, parseIbkrDateTime(it, ny), it) }
        assertEquals(Instant.parse("2025-07-01T04:00:00Z"), parseIbkrDateTime("20250701", ny))
        assertThrows<IllegalArgumentException> { parseIbkrDateTime("07/01/2025", ny) }
    }

    @Test fun `malformed statement and external entities are rejected`() {
        assertThrows<IbkrFlexException> { IbkrFlexStatementParser().parse("<FlexQueryResponse><FlexStatements>") }
        val xxe = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><FlexQueryResponse>&e;</FlexQueryResponse>"""
        assertThrows<IbkrFlexException> { IbkrFlexStatementParser().parse(xxe) }
    }
}
