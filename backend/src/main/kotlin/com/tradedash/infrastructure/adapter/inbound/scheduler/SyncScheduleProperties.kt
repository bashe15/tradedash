package com.tradedash.infrastructure.adapter.inbound.scheduler

import com.cronutils.model.Cron
import com.cronutils.model.CronType
import com.cronutils.model.definition.CronDefinitionBuilder
import com.cronutils.parser.CronParser
import java.time.ZoneId

/** tradedash.sync.schedule.* in application.yaml. */
data class SyncScheduleProperties(
    val enabled: Boolean = true,
    /** Spring-style cron (second minute hour day month weekday). Default: every day at 06:00. */
    val cron: String = "0 0 6 * * *",
    val zone: String = "UTC",
    /** Each scheduled run re-fetches this many days; already-stored records are skipped by their broker id. */
    val lookbackDays: Long = 7,
) {
    init {
        require(lookbackDays in 1..365) { "tradedash.sync.schedule.lookback-days must be between 1 and 365" }
        ZoneId.of(zone) // fail fast on an invalid zone
        parseCron(cron)
    }

    companion object {
        private val parser = CronParser(CronDefinitionBuilder.instanceDefinitionFor(CronType.SPRING))

        fun parseCron(expression: String): Cron = try {
            parser.parse(expression).validate()
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid tradedash.sync.schedule.cron '$expression'", e)
        }
    }
}
