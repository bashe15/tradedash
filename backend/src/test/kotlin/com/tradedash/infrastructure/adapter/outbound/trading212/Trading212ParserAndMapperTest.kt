package com.tradedash.infrastructure.adapter.outbound.trading212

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
import java.math.BigDecimal
import java.time.Instant

class Trading212ParserAndMapperTest {
    private val parser = Trading212JsonParser()
    private val mapper = Trading212ActivityMapper()

    private fun fills(vararg fixtures: String) = fixtures.flatMap { parser.page(t212Fixture(it)).items.map(parser::fill) }

    @Test fun `pages expose items and the next page path`() {
        val page = parser.page(t212Fixture("orders-page-1.json"))
        assertEquals(2, page.items.size)
        assertEquals("/api/v0/equity/history/orders?limit=50&cursor=40000000003", page.nextPagePath)
        assertNull(parser.page(t212Fixture("orders-page-2.json")).nextPagePath)
    }

    @Test fun `numbers keep their exact decimal text`() {
        val sell = fills("orders-page-1.json").first()
        assertEquals(BigDecimal("230.10"), sell.price) // scale kept: never went through Double
        assertEquals(BigDecimal("1.0815"), sell.fxRate)
    }

    @Test fun `current-shape orders map to executions`() {
        val result = mapper.map(fills("orders-page-1.json", "orders-page-2.json"), emptyList(), emptyList(), Currency.EUR)
        val byId = result.executions.distinctBy { it.externalId }.associateBy { it.externalId } // first occurrence, like the adapter

        val sell = byId.getValue("fill-50000000004")
        assertEquals("AAPL", sell.symbol)
        assertEquals("US0378331005", sell.isin)
        assertEquals(Side.SELL, sell.side)
        assertDecimal("4", sell.quantity)
        assertDecimal("230.10", sell.price)
        assertEquals("USD", sell.currency)
        assertEquals(AssetClass.STOCK, sell.assetClass)
        assertEquals(Instant.parse("2025-03-10T14:30:01.123Z"), sell.executedAt)
        assertClose("1.38432", sell.fee) // 1.28 EUR at 1.0815 USD/EUR
        // EUR per USD, reconciled against netValue: 920.40 USD / 1.0815 = 851.04 EUR ~ 849.76 net
        assertDecimal("0.924641701", sell.fxRateToBase!!.setScale(9, java.math.RoundingMode.HALF_EVEN))

        val buy = byId.getValue("fill-50000000001")
        assertEquals(Side.BUY, buy.side)
        assertClose("2.704", buy.fee)

        val vusa = byId.getValue("fill-50000000002")
        assertEquals("VUSA", vusa.symbol)
        assertEquals(AssetClass.ETF, vusa.assetClass)
        assertEquals("GBP", vusa.currency)
        assertDecimal("85.125", vusa.price) // 8512.5 GBX
        assertClose("0.3825", vusa.fee) // 0.45 EUR at 0.85 GBP/EUR
        assertTrue(vusa.fxRateToBase!!.subtract(BigDecimal("1.176470588")).abs() < BigDecimal("0.000001"))

        assertTrue(result.notes.any { "40000000003" in it && "CANCELLED" in it }, result.notes.toString())
        assertEquals(4, result.executions.size, "cancelled order skipped; duplicate fill kept by the mapper, deduped by the adapter")
    }

    @Test fun `no fx rate is passed on when the Trading 212 account currency is not the base currency`() {
        val result = mapper.map(fills("orders-page-1.json"), emptyList(), emptyList(), Currency.USD)
        assertNull(result.executions.single().fxRateToBase)
        assertClose("1.38432", result.executions.single().fee)
    }

    @Test fun `legacy flat orders map with instrument metadata`() {
        val instruments = parser.instruments(t212Fixture("instruments.json"))
        val result = mapper.map(fills("orders-legacy.json"), emptyList(), emptyList(), Currency.EUR, "EUR", instruments)
        val byId = result.executions.associateBy { it.externalId }
        assertEquals(setOf("order-30000000003", "fill-31000000001"), byId.keys)

        val sap = byId.getValue("order-30000000003")
        assertEquals("SAP", sap.symbol)
        assertEquals("DE0007164600", sap.isin)
        assertEquals(Side.SELL, sap.side)
        assertDecimal("1.5", sap.quantity)
        assertEquals("EUR", sap.currency)
        assertDecimal("0.02", sap.fee)

        val msft = byId.getValue("fill-31000000001")
        assertEquals("USD", msft.currency)
        assertDecimal("0", msft.fee)
        assertNull(msft.fxRateToBase)
        assertTrue(result.notes.any { "fill-31000000001" in it && "left out" in it }, result.notes.toString())
        assertTrue(result.notes.any { "order-30000000002" in it }, result.notes.toString())
    }

    @Test fun `dividends and transactions map to signed cash transactions`() {
        val dividends = parser.page(t212Fixture("dividends.json")).items.map(parser::dividend)
        val transactions = parser.page(t212Fixture("transactions.json")).items.map(parser::transaction)
        val cash = mapper.map(emptyList(), dividends, transactions, Currency.EUR, "EUR").cashTransactions.associateBy { it.externalId }

        assertEquals(setOf("dividend-DIV-REF-0002", "dividend-DIV-REF-0001", "tx-TX-REF-0004", "tx-TX-REF-0003", "tx-TX-REF-0002", "tx-TX-REF-0001"), cash.keys)
        cash.getValue("dividend-DIV-REF-0002").let {
            assertEquals(CashTransactionType.DIVIDEND, it.type)
            assertEquals("AAPL", it.symbol)
            assertDecimal("1.87", it.amount)
            assertEquals("EUR", it.currency)
        }
        assertEquals("EUR", cash.getValue("dividend-DIV-REF-0001").currency) // from the account currency
        assertEquals(CashTransactionType.WITHDRAWAL, cash.getValue("tx-TX-REF-0004").type)
        assertDecimal("-200", cash.getValue("tx-TX-REF-0004").amount)
        assertEquals(CashTransactionType.FEE, cash.getValue("tx-TX-REF-0003").type)
        assertDecimal("-0.50", cash.getValue("tx-TX-REF-0003").amount) // reported positive, a fee is a cost
        assertEquals(CashTransactionType.DEPOSIT, cash.getValue("tx-TX-REF-0002").type) // incoming transfer
        assertEquals(Instant.parse("2025-01-03T08:00:00Z"), cash.getValue("tx-TX-REF-0002").settledAt)
        assertEquals(CashTransactionType.DEPOSIT, cash.getValue("tx-TX-REF-0001").type)
        assertDecimal("5000", cash.getValue("tx-TX-REF-0001").amount)
    }

    @Test fun `ticker codes become clean symbols`() {
        mapOf("AAPL_US_EQ" to "AAPL", "VUSAl_EQ" to "VUSA", "SAPd_EQ" to "SAP", "BRK_B_US_EQ" to "BRK.B", "RRl_EQ" to "RR", "TSLA" to "TSLA")
            .forEach { (code, symbol) -> assertEquals(symbol, Trading212ActivityMapper.cleanSymbol(code), code) }
    }

    @Test fun `fx rate direction is chosen by reconciling with the net value`() {
        assertDecimal("1.25", Trading212ActivityMapper.reconcileRate(BigDecimal("1.25"), BigDecimal("100"), BigDecimal("-125.3")))
        assertDecimal("0.8", Trading212ActivityMapper.reconcileRate(BigDecimal("1.25"), BigDecimal("100"), BigDecimal("80.1")))
        assertNull(Trading212ActivityMapper.reconcileRate(BigDecimal("1.25"), BigDecimal("100"), null))
        assertNull(Trading212ActivityMapper.reconcileRate(BigDecimal("1.25"), BigDecimal("100"), BigDecimal("300")))
    }

    @Test fun `malformed JSON fails without echoing the body`() {
        val e = assertThrows<Trading212Exception> { parser.page("{\"items\": [ {\"accountId\": \"SECRET-ACCOUNT\" ") }
        assertTrue("SECRET-ACCOUNT" !in e.message!!, e.message)
    }

    @Test fun `a filled order without price is an error, not silently dropped`() {
        val item = parser.page("""{"items":[{"order":{"id":1,"ticker":"AAPL_US_EQ","status":"FILLED","currency":"USD"},"fill":{"id":2,"quantity":1,"filledAt":"2025-01-01T00:00:00Z"}}]}""").items
        assertThrows<IllegalArgumentException> { mapper.map(item.map(parser::fill), emptyList(), emptyList(), Currency.EUR) }
    }

    private fun assertClose(expected: String, actual: BigDecimal) =
        assertTrue(actual.subtract(BigDecimal(expected)).abs() < BigDecimal("0.000000001"), "expected $expected, got $actual")
}
