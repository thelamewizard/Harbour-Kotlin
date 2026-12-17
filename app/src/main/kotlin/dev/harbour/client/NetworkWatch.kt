package dev.harbour.client

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper

/** Reports the default network on the main thread. Lost networks are re-checked briefly to avoid flicker on Wi-Fi ↔ mobile hand-over. */
internal class NetworkWatch(context: Context, private val changed: (Boolean) -> Unit) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val recheck = Runnable { changed(online()) }
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                main.removeCallbacks(recheck)
                changed(true)
            }
        }
        override fun onLost(network: Network) {
            main.post {
                main.removeCallbacks(recheck)
                main.postDelayed(recheck, 1500)
            }
        }
    }

    fun online(): Boolean = try { manager?.activeNetwork != null } catch (_: RuntimeException) { true }

    fun start() {
        if (registered || manager == null) return
        registered = try {
            manager.registerDefaultNetworkCallback(callback)
            true
        } catch (_: RuntimeException) { false }
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        if (!registered) return
        registered = false
        try { manager?.unregisterNetworkCallback(callback) } catch (_: RuntimeException) { /* already gone */ }
    }
}
