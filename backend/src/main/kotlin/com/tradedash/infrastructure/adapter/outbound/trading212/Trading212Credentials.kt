package com.tradedash.infrastructure.adapter.outbound.trading212

import java.util.Base64

/** What a Trading 212 request needs from the stored credentials. toString() hides both values. */
class Trading212Credentials(val apiKey: String, val apiSecret: String) {
    /** `Basic base64(apiKey:apiSecret)`. Never log it. */
    fun authorizationHeader(): String =
        "Basic " + Base64.getEncoder().encodeToString("$apiKey:$apiSecret".toByteArray(Charsets.UTF_8))

    override fun toString() = "Trading212Credentials(apiKey=****, apiSecret=****)"
}
