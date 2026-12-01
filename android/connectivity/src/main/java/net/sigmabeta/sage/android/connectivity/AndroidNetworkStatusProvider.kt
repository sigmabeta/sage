package net.sigmabeta.sage.android.connectivity

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import net.sigmabeta.sage.connectivity.NetworkStatus
import net.sigmabeta.sage.connectivity.ProbingNetworkStatusProvider
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.logging.Hatchet
import java.io.IOException

class AndroidNetworkStatusProvider(
    context: Context,
    hatchet: Hatchet,
    dispatchers: SageDispatchers,
    apiProbe: suspend () -> Boolean,
) : ProbingNetworkStatusProvider(
    initial = NetworkStatus.OFFLINE,
    hatchet = hatchet,
    scope = CoroutineScope(SupervisorJob() + dispatchers.network),
    apiProbe = apiProbe,
    isProbeFailure = { it is IOException },
) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateStatus(connectivityManager.getNetworkCapabilities(network))
        }

        override fun onLost(network: Network) {
            setStatus(NetworkStatus.OFFLINE)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            updateStatus(caps)
        }
    }

    init {
        // Seed from current state before registering so consumers don't see stale OFFLINE.
        // activeNetwork requires API 23; on older devices the first callback fires immediately.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val activeNetwork = connectivityManager.activeNetwork
            updateStatus(activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) })
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            connectivityManager.registerDefaultNetworkCallback(callback)
        } else {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
        }
    }

    private fun updateStatus(caps: NetworkCapabilities?) {
        setStatus(caps.toNetworkStatus())
    }

    private fun NetworkCapabilities?.toNetworkStatus(): NetworkStatus {
        if (this == null || !hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkStatus.OFFLINE
        }
        return when {
            // NET_CAPABILITY_VALIDATED not available before API 23; assume ONLINE if transport is present.
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M -> NetworkStatus.ONLINE

            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> NetworkStatus.ONLINE

            else -> NetworkStatus.ONLINE_NO_INTERNET
        }
    }
}
