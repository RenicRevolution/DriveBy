package io.github.renicrevolution.driveby

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferPoolTest {
    @Test fun processesHundredsOfFilesWithinConfiguredLimit() = runBlocking {
        val pool = TransferPool(3)
        var peak = 0
        var completed = 0
        coroutineScope {
            repeat(250) {
                launch {
                    pool.run {
                        peak = maxOf(peak, pool.active)
                        delay(1)
                        completed++
                    }
                }
            }
        }
        assertEquals(3, peak)
        assertEquals(250, completed)
        assertEquals(0, pool.active)
    }

    @Test fun cancellingActiveWorkFreesSlotForTheNextFile() = runBlocking {
        val pool = TransferPool(1)
        val started = CompletableDeferred<Unit>()
        val stalled = launch { pool.run { started.complete(Unit); CompletableDeferred<Unit>().await() } }
        started.await()
        val next = CompletableDeferred<Unit>()
        launch { pool.run { next.complete(Unit) } }
        stalled.cancel()
        next.await()
        Unit
    }

    @Test fun lowersConcurrencyUnderPowerAndRatePressure() {
        val good = TransferSample(true, false, false, 0, 0, 0)
        assertEquals(5, adaptiveLimit(5, good, 3_000_000, false))
        assertEquals(1, adaptiveLimit(5, good.copy(constrained = true), 3_000_000, false))
        assertEquals(1, adaptiveLimit(5, good, 3_000_000, true))
        assertEquals(2, adaptiveLimit(5, good.copy(cellular = true), 200_000, false))
        assertEquals(0L, speed(100, -1, 1_000))
    }
}
