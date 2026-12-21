package io.github.warren.namedrop.link

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.os.Handler
import io.github.warren.namedrop.quietly

/**
 * Watches for Google's AWDL-compatible interface (mosey0), which Android registers as a
 * *restricted* network. Apps only see it if their uid is on the global setting
 * uids_allowed_on_restricted_networks (a one-time adb step).
 *
 * Callbacks arrive on [handler]'s thread. mosey0 often flaps once: each appearance is a new
 * [Network], so [onUp] can be called again with a different one.
 */
class MoseyWatcher(
    private val cm: ConnectivityManager,
    private val handler: Handler,
    private val onUp: (Network, LinkProperties) -> Unit,
    private val onDown: (Network) -> Unit,
) {
    private var current: Network? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
            if (!isMosey(lp.interfaceName)) return
            current = network
            onUp(network, lp)
        }

        override fun onLost(network: Network) {
            if (network != current) return
            current = null
            onDown(network)
        }
    }

    fun start() {
        // The default request leaves out restricted networks; an empty one matches everything.
        cm.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(), callback, handler)
    }

    fun stop() {
        quietly { cm.unregisterNetworkCallback(callback) }
        current = null
    }

    companion object {
        fun isMosey(name: String?) =
            name != null && (name.startsWith("mosey") || name.startsWith("awdl") || name.startsWith("llw"))
    }
}
