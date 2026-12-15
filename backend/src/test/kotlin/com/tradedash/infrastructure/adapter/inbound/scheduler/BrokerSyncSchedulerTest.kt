package com.tradedash.infrastructure.adapter.inbound.scheduler

import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import com.tradedash.application.port.inbound.SyncAllResult
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class BrokerSyncSchedulerTest {
    private val start: Instant = Instant.parse("2025-01-06T05:00:00Z")
    private val requested = mutableListOf<DateRange?>()
    private var failNext: Exception? = null
    private val syncAll = object : SyncAllAccountsUseCase {
        override suspend fun syncAll(range: DateRange?): SyncAllResult {
            requested += range
            failNext?.let { failNext = null; throw it }
            return SyncAllResult(emptyList(), emptyList())
        }
    }

    /** A clock that follows the test's virtual time, so delay() and clock.instant() agree. */
    private fun TestScope.virtualClock() = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = start.plusMillis(testScheduler.currentTime)
    }

    @Test fun `each run syncs the lookback window ending now`() = runTest {
        val scheduler = BrokerSyncScheduler(syncAll, SyncScheduleProperties(lookbackDays = 3), Clock.fixed(start, ZoneOffset.UTC))
        scheduler.runOnce()
        assertEquals(listOf(DateRange(start.minus(Duration.ofDays(3)), start)), requested)
    }

    @Test fun `the loop suspends until each cron time and survives a failed run`() = runTest {
        val scheduler = BrokerSyncScheduler(syncAll, SyncScheduleProperties(cron = "0 0 6 * * *"), virtualClock())
        failNext = IllegalStateException("database down")
        backgroundScope.launch { scheduler.runForever() }

        advanceTimeBy(Duration.ofMinutes(59).toMillis()); runCurrent()
        assertEquals(0, requested.size, "nothing before 06:00")

        advanceTimeBy(Duration.ofMinutes(1).toMillis()); runCurrent()
        assertEquals(1, requested.size, "first run at 06:00 (it fails)")

        advanceTimeBy(Duration.ofDays(1).toMillis()); runCurrent()
        assertEquals(2, requested.size, "the next day still runs after the failure")
        assertEquals(Instant.parse("2025-01-07T06:00:00Z"), requested.last()!!.toExclusive)
    }

    @Test fun `next run honours the configured zone`() {
        val scheduler = BrokerSyncScheduler(
            syncAll, SyncScheduleProperties(cron = "0 0 7 * * *", zone = "Europe/Berlin"), Clock.fixed(start, ZoneOffset.UTC),
        )
        assertEquals(Instant.parse("2025-01-06T06:00:00Z"), scheduler.nextRunAfter(start))
    }

    @Test fun `invalid settings fail at startup`() {
        assertThrows<IllegalArgumentException> { SyncScheduleProperties(lookbackDays = 0) }
        assertThrows<IllegalArgumentException> { SyncScheduleProperties(cron = "every morning") }
        assertThrows<Exception> { SyncScheduleProperties(zone = "Mars/Base") }
    }
}
