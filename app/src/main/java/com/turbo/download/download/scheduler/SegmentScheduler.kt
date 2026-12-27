package com.turbo.download.download.scheduler

import com.turbo.download.domain.model.ConnectionLimits
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Shared global resource controller across all simultaneous downloads and media conversions.
 * Enforces bounded total network connections, bounded worker threads, and max 1 simultaneous
 * heavy media conversion so multi-downloads never exhaust device CPU, RAM, or file descriptors.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SegmentScheduler(
    val globalConnectionLimit: Int = ConnectionLimits.GLOBAL_MAX_CONNECTIONS,
    val maxConcurrentConversions: Int = 1
) {
    private val globalSemaphore = Semaphore(globalConnectionLimit)
    private val conversionSemaphore = Semaphore(maxConcurrentConversions.coerceAtLeast(1))

    val workerDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(
        globalConnectionLimit.coerceAtLeast(4)
    )

    val mediaDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(2)

    fun availablePermits(): Int = globalSemaphore.availablePermits

    suspend fun <T> withConnectionPermit(block: suspend () -> T): T {
        return globalSemaphore.withPermit {
            block()
        }
    }

    suspend fun <T> withMediaConversionPermit(block: suspend () -> T): T {
        return conversionSemaphore.withPermit {
            block()
        }
    }
}
