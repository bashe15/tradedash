package com.tradedash.infrastructure.adapter.outbound.ibkr

import java.io.StringReader
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamReader

/** StAX factory hardened against XXE / entity expansion. */
internal object SecureXml {
    private val factory: XMLInputFactory = XMLInputFactory.newFactory().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    }

    fun reader(xml: String): XMLStreamReader = factory.createXMLStreamReader(StringReader(xml))
}

internal fun XMLStreamReader.attributeMap(): Map<String, String> =
    (0 until attributeCount).mapNotNull { i ->
        getAttributeValue(i)?.trim()?.takeIf { it.isNotEmpty() }?.let { getAttributeLocalName(i) to it }
    }.toMap()
