package com.tradedash.infrastructure.adapter.inbound.scheduler

import com.tradedash.application.port.inbound.SkipReason
import com.tradedash.application.port.inbound.SyncAllAccountsUseCase
import com.tradedash.application.port.inbound.SyncAllResult
import com.tradedash.domain.model.SyncStatus
import com.tradedash.domain.valueobject.DateRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import com.tradedash.infrastructure.logging.withNewCorrelationId
import com.cronutils.model.time.ExecutionTime
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.coroutineContext

/**
 * Inbound adapter: a timer is the "user" here. It only decides *when* and *which period* to sync;
 * the work itself is the [SyncAllAccountsUseCase].
 *
 * Runs as one coroutine (no scheduler thread pool): it suspends with [delay] until the next cron time,
 * runs the sync, and repeats. Started and stopped with the Ktor application (see configureScheduler);
 * on shutdown a sync in progress is cancelled and recorded as such.
 */
class BrokerSyncScheduler(
    private val syncAll: SyncAllAccountsUseCase,
    private val props: SyncScheduleProperties,
    private val clock: Clock,
) {

    private val log = LoggerFactory.getLogger(javaClass)
    private val cron = ExecutionTime.forCron(SyncScheduleProperties.parseCron(props.cron))
    private val zone = ZoneId.of(props.zone)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("broker-sync-scheduler"))
    @Volatile private var job: Job? = null
    private var cycle = 0L

    fun start() {
        job = scope.launch { runForever() }
        log.info("Broker sync scheduled with cron '{}' ({}), next run at {}", props.cron, props.zone, nextRunAfter(clock.instant()))
    }

    fun stop() {
        runBlocking { withTimeoutOrNull(SHUTDOWN_TIMEOUT.toMillis()) { job?.cancelAndJoin() } }
        scope.cancel()
        job = null
    }

    fun isRunning(): Boolean = job?.isActive == true

    /** Waits for each cron time, then syncs. A failed run is logged and the loop keeps going. */
    suspend fun runForever() {
        while (coroutineContext.isActive) {
            val now = clock.instant()
            val next = nextRunAfter(now)
            log.debug("Cycle {}: suspending for {} until {}", cycle + 1, Duration.between(now, next), next)
            delay(Duration.between(now, next).toMillis().coerceAtLeast(0))
            cycle++
            log.debug("Cycle {}: woke up at {}", cycle, clock.instant())
            try {
                runOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Per-account failures are already stored as FAILED sync runs; this is e.g. the database being down.
                log.error("Scheduled broker sync could not run", e)
            }
            log.info("Next scheduled broker sync at {}", nextRunAfter(clock.instant()))
        }
    }

    fun nextRunAfter(instant: Instant): Instant =
        cron.nextExecution(instant.atZone(zone)).orElseThrow { IllegalStateException("Cron '${props.cron}' never fires") }.toInstant()

    /** Each run gets its own correlation ID ("sync-<uuid>"), so its log lines can be told apart from API calls. */
    suspend fun runOnce(): SyncAllResult = withNewCorrelationId("sync") {
        val now = clock.instant()
        val range = DateRange(now.minus(Duration.ofDays(props.lookbackDays)), now)
        log.info("Scheduled broker sync started for {} .. {}", range.from, range.toExclusive)

        val result = syncAll.syncAll(range)

        val failed = result.runs.filter { it.status == SyncStatus.FAILED }
        log.info(
            "Scheduled broker sync finished: {} succeeded, {} failed, {} skipped",
            result.runs.size - failed.size, failed.size, result.skipped.size,
        )
        failed.forEach { log.warn("Sync of account {} failed: {}", it.accountId, it.errorMessage) }
        result.skipped
            .filter { it.reason != SkipReason.BROKER_NOT_SUPPORTED }
            .forEach { log.warn("Sync of account {} skipped ({}): {}", it.accountId, it.reason, it.message) }
        result
    }

    private companion object {
        val SHUTDOWN_TIMEOUT: Duration = Duration.ofSeconds(10)
    }
}
