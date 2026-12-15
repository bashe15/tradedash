package com.tradedash.infrastructure.adapter.outbound.ibkr

import io.netty.channel.ChannelOption
import org.springframework.http.HttpHeaders
import org.springframework.http.client.reactive.ReactorClientHttpConnector
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientException
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.awaitBodyOrNull
import org.springframework.web.util.UriComponentsBuilder
import reactor.netty.http.client.HttpClient

/** Minimal HTTP seam so the Flex protocol logic can be tested without a network. */
fun interface FlexHttpGateway {
    suspend fun get(url: String, params: Map<String, String>): String
}

class WebClientFlexHttpGateway(builder: WebClient.Builder, props: IbkrProperties) : FlexHttpGateway {

    private val client: WebClient = builder.clone()
        .clientConnector(
            ReactorClientHttpConnector(
                HttpClient.create()
                    .responseTimeout(props.requestTimeout)
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000),
            ),
        )
        .codecs { it.defaultCodecs().maxInMemorySize(props.maxResponseSize.toBytes().toInt()) }
        .defaultHeader(HttpHeaders.USER_AGENT, props.userAgent) // IBKR rejects requests without a User-Agent
        .build()

    override suspend fun get(url: String, params: Map<String, String>): String {
        val uri = UriComponentsBuilder.fromUriString(url)
            .apply { params.forEach { (k, v) -> queryParam(k, v) } }
            .encode().build().toUri()
        // Spring exception messages include the request URI (and thus the token): never propagate them.
        return try {
            client.get().uri(uri).retrieve().awaitBodyOrNull<String>()
                ?: throw IbkrFlexException(null, "Empty response from IBKR", retryable = true)
        } catch (e: WebClientResponseException) {
            val status = e.statusCode.value()
            throw IbkrFlexException(null, "IBKR responded with HTTP $status", retryable = status == 429 || status >= 500)
        } catch (e: WebClientException) {
            throw IbkrFlexException(null, "Could not reach IBKR (${e.mostSpecificCause.javaClass.simpleName})", retryable = true)
        }
    }
}
