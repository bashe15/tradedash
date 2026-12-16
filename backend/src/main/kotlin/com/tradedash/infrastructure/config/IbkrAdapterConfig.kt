package com.tradedash.infrastructure.config

import com.tradedash.application.port.outbound.BrokerReportPort
import com.tradedash.infrastructure.adapter.outbound.ibkr.FlexHttpGateway
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrActivityMapper
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrBrokerReportAdapter
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrFlexClient
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrFlexStatementParser
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrProperties
import com.tradedash.infrastructure.adapter.outbound.ibkr.IbkrRateLimiter
import com.tradedash.infrastructure.adapter.outbound.ibkr.WebClientFlexHttpGateway
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.reactive.function.client.WebClient
import java.time.Clock

/**
 * On by default: whether an IBKR account can sync depends on the credentials stored for it in the database.
 * (tradedash.ibkr.enabled=false only exists so tests can swap in a fake.)
 * SyncBrokerService picks up the adapter via ObjectProvider<BrokerReportPort>.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "tradedash.ibkr", name = ["enabled"], havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(IbkrProperties::class)
class IbkrAdapterConfig {

    @Bean
    fun ibkrFlexHttpGateway(builder: WebClient.Builder, props: IbkrProperties): FlexHttpGateway =
        WebClientFlexHttpGateway(builder, props)

    /** Singleton: IBKR pacing limits apply per client, so all syncs share one limiter. */
    @Bean
    fun ibkrRateLimiter(): IbkrRateLimiter = IbkrRateLimiter()

    @Bean
    fun ibkrFlexClient(http: FlexHttpGateway, props: IbkrProperties, limiter: IbkrRateLimiter): IbkrFlexClient =
        IbkrFlexClient(http, props, limiter)

    @Bean
    fun ibkrBrokerReportAdapter(client: IbkrFlexClient, props: IbkrProperties, clock: Clock): BrokerReportPort =
        IbkrBrokerReportAdapter(client, IbkrFlexStatementParser(), IbkrActivityMapper(props.zone, props.includeForexConversions), props, clock)
}
