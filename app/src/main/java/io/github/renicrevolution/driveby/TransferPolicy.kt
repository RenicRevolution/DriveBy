package io.github.renicrevolution.driveby

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock

internal data class TransferSample(
    val online: Boolean,
    val cellular: Boolean,
    val constrained: Boolean,
    val sent: Long,
    val received: Long,
    val time: Long,
)

internal class TransferPolicy(private val context: Context) {
    fun sample(): TransferSample {
        val network = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = network.getNetworkCapabilities(network.activeNetwork)
        val power = context.getSystemService(PowerManager::class.java)
        val charge = context.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return TransferSample(
            capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true,
            power.isPowerSaveMode || charge in 0..15 || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE,
            TrafficStats.getUidTxBytes(Process.myUid()), TrafficStats.getUidRxBytes(Process.myUid()),
            SystemClock.elapsedRealtime()
        )
    }
}

internal fun speed(previous: Long, current: Long, elapsedMs: Long): Long =
    if (previous < 0 || current < previous || elapsedMs <= 0) 0 else ((current - previous) * 1000.0 / elapsedMs).toLong()

internal fun adaptiveLimit(maximum: Int, sample: TransferSample, bytesPerSecond: Long, throttled: Boolean): Int {
    val suggested = when {
        sample.constrained || !sample.online || throttled -> 1
        bytesPerSecond >= 2_000_000 -> maximum
        sample.cellular || bytesPerSecond in 1..249_999 -> 2
        else -> 3
    }
    return suggested.coerceIn(1, maximum)
}
