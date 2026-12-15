package com.tradedash.infrastructure.adapter.outbound.ibkr

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Enforces IBKR Flex pacing: at most 1 request/second and 10 requests/minute (shared by all syncs).
 * [nowMillis] is injectable so tests can run on virtual time.
 */
class IbkrRateLimiter(
    private val minIntervalMillis: Long = 1_100,
    private val maxPerMinute: Int = 10,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val recent = ArrayDeque<Long>()

    suspend fun <T> withPermit(block: suspend () -> T): T {
        mutex.withLock {
            while (true) {
                val now = nowMillis()
                while (recent.isNotEmpty() && now - recent.first() >= WINDOW_MILLIS) recent.removeFirst()
                val waitForInterval = recent.lastOrNull()?.let { minIntervalMillis - (now - it) } ?: 0
                val waitForWindow = if (recent.size >= maxPerMinute) WINDOW_MILLIS - (now - recent.first()) else 0
                val wait = maxOf(waitForInterval, waitForWindow)
                if (wait <= 0) {
                    recent.addLast(now)
                    break
                }
                delay(wait)
            }
        }
        return block()
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
    }
}
