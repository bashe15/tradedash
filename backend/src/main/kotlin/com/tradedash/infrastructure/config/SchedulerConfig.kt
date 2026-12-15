package com.tradedash.infrastructure.config

import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import com.tradedash.infrastructure.adapter.inbound.scheduler.BrokerSyncScheduler
import com.tradedash.infrastructure.adapter.inbound.scheduler.SyncScheduleProperties
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/** Coroutine-driven (see [BrokerSyncScheduler]); no Spring task scheduler. Turn off with SYNC_SCHEDULE_ENABLED=false. Accounts of brokers that aren't enabled are skipped, not failed. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "tradedash.sync.schedule", name = ["enabled"], havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(SyncScheduleProperties::class)
class SchedulerConfig {

    @Bean
    fun brokerSyncScheduler(syncAll: SyncAllAccountsUseCase, props: SyncScheduleProperties, clock: Clock): BrokerSyncScheduler =
        BrokerSyncScheduler(syncAll, props, clock)
}
