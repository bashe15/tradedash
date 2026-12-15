package com.tradedash.infrastructure.adapter.inbound.scheduler

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.scheduling.support.CronExpression
import java.time.ZoneId

@ConfigurationProperties(prefix = "tradedash.sync.schedule")
data class SyncScheduleProperties(
    val enabled: Boolean = true,
    /** Spring cron (second minute hour day month weekday). Default: every day at 06:00. */
    val cron: String = "0 0 6 * * *",
    val zone: String = "UTC",
    /** Each scheduled run re-fetches this many days; already-stored records are skipped by their broker id. */
    val lookbackDays: Long = 7,
) {
    init {
        require(lookbackDays in 1..365) { "tradedash.sync.schedule.lookback-days must be between 1 and 365" }
        ZoneId.of(zone) // fail fast on an invalid zone
        require(CronExpression.isValidExpression(cron)) { "Invalid tradedash.sync.schedule.cron '$cron'" }
    }
}
