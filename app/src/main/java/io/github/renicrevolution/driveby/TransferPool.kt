package io.github.renicrevolution.driveby

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Confined to Dispatchers.Main so claiming a free slot and updating the count are atomic. */
internal class TransferPool(maximum: Int) {
    private data class Capacity(val active: Int, val limit: Int)
    private val capacity = MutableStateFlow(Capacity(0, maximum))
    val active get() = capacity.value.active

    fun resize(limit: Int) {
        capacity.value = capacity.value.copy(limit = limit.coerceIn(1, 5))
    }

    suspend fun <T> run(block: suspend () -> T): T {
        while (capacity.value.active >= capacity.value.limit) {
            capacity.first { it.active < it.limit }
        }
        capacity.value = capacity.value.copy(active = capacity.value.active + 1)
        try {
            return block()
        } finally {
            capacity.value = capacity.value.copy(active = capacity.value.active - 1)
        }
    }
}
