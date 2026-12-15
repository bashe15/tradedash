package com.tradedash.infrastructure.adapter.outbound.ibkr

import javax.xml.stream.XMLStreamConstants.END_ELEMENT
import javax.xml.stream.XMLStreamConstants.START_ELEMENT
import javax.xml.stream.XMLStreamException

/** One <FlexStatement> (one IBKR account) with the raw attribute rows we care about. */
data class IbkrFlexStatement(
    val accountId: String?,
    /** From <AccountInformation currency=..>, if the section is included in the query. */
    val baseCurrency: String?,
    val trades: List<Map<String, String>>,
    val cashTransactions: List<Map<String, String>>,
)

/**
 * Streaming (StAX) parser for Activity Flex statements. Flex data is attribute-based, so rows are kept as
 * attribute maps; sections/elements we don't use (OpenPositions, Lot, Order, ...) are skipped.
 * Streaming keeps memory flat for multi-year statements and avoids data-binding quirks with mixed children.
 */
class IbkrFlexStatementParser {

    fun parse(xml: String): List<IbkrFlexStatement> {
        val statements = mutableListOf<IbkrFlexStatement>()
        var current: Builder? = null
        val reader = SecureXml.reader(xml)
        try {
            while (reader.hasNext()) {
                when (reader.next()) {
                    START_ELEMENT -> when (reader.localName) {
                        "FlexStatement" -> current = Builder(reader.attributeMap()["accountId"])
                        "AccountInformation" -> current?.baseCurrency = reader.attributeMap()["currency"]
                        "Trade" -> current?.trades?.add(reader.attributeMap())
                        "CashTransaction" -> current?.cash?.add(reader.attributeMap())
                    }
                    END_ELEMENT -> if (reader.localName == "FlexStatement") {
                        current?.let { statements += IbkrFlexStatement(it.accountId, it.baseCurrency, it.trades, it.cash) }
                        current = null
                    }
                }
            }
        } catch (e: XMLStreamException) {
            throw IbkrFlexException(null, "Malformed IBKR Flex statement: ${e.message}", retryable = false)
        } finally {
            reader.close()
        }
        return statements
    }

    private class Builder(val accountId: String?) {
        var baseCurrency: String? = null
        val trades = mutableListOf<Map<String, String>>()
        val cash = mutableListOf<Map<String, String>>()
    }
}
