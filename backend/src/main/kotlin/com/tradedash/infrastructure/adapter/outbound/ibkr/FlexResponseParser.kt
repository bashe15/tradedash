package com.tradedash.infrastructure.adapter.outbound.ibkr

import javax.xml.stream.XMLStreamConstants.END_ELEMENT
import javax.xml.stream.XMLStreamConstants.START_ELEMENT
import javax.xml.stream.XMLStreamException

internal sealed interface FlexResponse {
    /** SendRequest accepted; poll GetStatement with this code. */
    data class Accepted(val referenceCode: String) : FlexResponse

    /** The actual statement document (<FlexQueryResponse>). */
    data class Statement(val xml: String) : FlexResponse

    data class Failure(val code: Int?, val message: String, val retryable: Boolean = code in IbkrErrorCodes.RETRYABLE) : FlexResponse {
        fun toException() = IbkrFlexException(code, "IBKR Flex error${code?.let { " $it" } ?: ""}: $message", retryable)
    }
}

/** Classifies a Flex Web Service response by its root element; only reads the root for statements. */
internal object FlexResponseParser {

    fun parse(body: String): FlexResponse {
        if (!body.trimStart().startsWith("<")) return nonXml(body)
        val reader = try { SecureXml.reader(body) } catch (e: XMLStreamException) { return malformed() }
        try {
            while (reader.hasNext()) {
                if (reader.next() == START_ELEMENT) {
                    return when (reader.localName) {
                        "FlexQueryResponse" -> FlexResponse.Statement(body)
                        "FlexStatementResponse" -> parseStatus(reader)
                        // Typically an HTML error/maintenance page: transient, bounded by the retry limit.
                        else -> FlexResponse.Failure(null, "Unexpected response root <${reader.localName}>", retryable = true)
                    }
                }
            }
            return FlexResponse.Failure(null, "Empty response", retryable = true)
        } catch (e: XMLStreamException) {
            return malformed()
        } finally {
            reader.close()
        }
    }

    private fun parseStatus(reader: javax.xml.stream.XMLStreamReader): FlexResponse {
        val fields = mutableMapOf<String, String>()
        var depth = 1
        while (reader.hasNext() && depth > 0) {
            when (reader.next()) {
                START_ELEMENT -> fields[reader.localName] = reader.elementText.trim() // consumes the END_ELEMENT
                END_ELEMENT -> depth--
            }
        }
        val status = fields["Status"]
        val reference = fields["ReferenceCode"]
        return if (status.equals("Success", ignoreCase = true) && !reference.isNullOrBlank()) {
            FlexResponse.Accepted(reference)
        } else {
            FlexResponse.Failure(fields["ErrorCode"]?.toIntOrNull(), fields["ErrorMessage"] ?: "status '$status'")
        }
    }

    /**
     * A body that isn't XML at all. A delimited first line means the Flex query itself is set to CSV or Text:
     * retrying can't help, the query has to be changed. Anything else is treated as transient.
     * The body is never put in the message: it may hold account data.
     */
    private fun nonXml(body: String): FlexResponse {
        val firstLine = body.trimStart().lineSequence().firstOrNull().orEmpty()
        val delimited = listOf(',', '|', '\t').any { firstLine.count { c -> c == it } >= 2 }
        return if (delimited) {
            FlexResponse.Failure(
                null,
                "IBKR sent the statement as CSV/Text instead of XML. In IBKR Client Portal open Performance & Reports > " +
                    "Flex Queries, edit this Activity Flex Query and set Format to XML, then sync again",
                retryable = false,
            )
        } else {
            FlexResponse.Failure(null, "Non-XML response (${body.length} characters)", retryable = true)
        }
    }

    /** HTML maintenance pages, truncated bodies, etc. — usually transient. */
    private fun malformed() = FlexResponse.Failure(null, "Malformed (non-XML) response", retryable = true)
}
