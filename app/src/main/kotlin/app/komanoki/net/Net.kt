package app.komanoki.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** Connection state, and a running estimate of how fast images actually arrive. */
class Net(context: Context, private val always: () -> Boolean = { false }) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(always() || manager.activeNetwork != null)
    val online = _online.asStateFlow()

    private var active = 0
    private var windowStart = 0L
    private var windowBytes = 0L

    /** Bytes per second across all transfers; 0 until something was measured. */
    @Volatile
    var speed = 0L
        private set

    val metered: Boolean get() = manager.isActiveNetworkMetered

    /** Under about 1.2 Mbit/s a normal page takes several seconds. */
    val slow: Boolean get() = speed in 1 until 150_000

    init {
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                _online.value = always() || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }

            override fun onLost(network: Network) {
                _online.value = always()
                speed = 0
            }
        })
    }

    /** After the user changed whether Android's word counts. */
    fun recheck() { _online.value = always() || manager.activeNetwork != null }

    suspend fun awaitOnline() {
        online.first { it }
    }

    @Synchronized
    fun begin() {
        if (active++ == 0) {
            windowStart = System.nanoTime()
            windowBytes = 0
        }
    }

    @Synchronized
    fun end() {
        active--
        sample(force = active == 0)
    }

    @Synchronized
    fun received(bytes: Long) {
        windowBytes += bytes
        sample(force = false)
    }

    private fun sample(force: Boolean) {
        val elapsed = System.nanoTime() - windowStart
        if (windowBytes < 24_000 || (!force && elapsed < 800_000_000L) || elapsed <= 0) return
        val now = windowBytes * 1_000_000_000L / elapsed
        speed = if (speed == 0L) now else (speed * 7 + now * 3) / 10
        windowStart = System.nanoTime()
        windowBytes = 0
    }
}
