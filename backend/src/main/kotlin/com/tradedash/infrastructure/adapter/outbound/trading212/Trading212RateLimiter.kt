package com.tradedash.infrastructure.adapter.outbound.trading212

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Client-side pacing for the Trading 212 API, shared by all syncs (one instance per application).
 * Trading 212 limits each endpoint separately (history endpoints: 6 requests/minute), so every endpoint key has its
 * own minimum interval; calls to different endpoints don't wait for each other. [pauseUntil] lets the client honour
 * `x-ratelimit-reset` when Trading 212 says the budget is used up.
 * [nowMillis] is injectable so tests can run on virtual time.
 */
class Trading212RateLimiter(private val nowMillis: () -> Long = System::currentTimeMillis) {
    private val mutex = Mutex()
    private val locks = mutableMapOf<String, Mutex>()
    private val nextAllowed = mutableMapOf<String, Long>()

    suspend fun <T> withPermit(key: String, minIntervalMillis: Long, block: suspend () -> T): T {
        val lock = mutex.withLock { locks.getOrPut(key) { Mutex() } }
        lock.withLock {
            while (true) {
                val wait = (mutex.withLock { nextAllowed[key] } ?: 0) - nowMillis()
                if (wait <= 0) break
                delay(wait)
            }
            val now = nowMillis()
            mutex.withLock { nextAllowed[key] = maxOf(nextAllowed[key] ?: 0, now + minIntervalMillis) }
        }
        return block()
    }

    /** No call to [key] before [epochMillis] (on the [nowMillis] clock). */
    suspend fun pauseUntil(key: String, epochMillis: Long) {
        mutex.withLock { nextAllowed[key] = maxOf(nextAllowed[key] ?: 0, epochMillis) }
    }
}
