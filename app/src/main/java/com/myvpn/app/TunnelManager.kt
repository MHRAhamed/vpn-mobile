package com.myvpn.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import java.util.concurrent.Executors

/**
 * Manages the WireGuard GoBackend tunnel lifecycle across Activity recreations.
 */
object TunnelManager {

    enum class VpnStatus {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        DISCONNECTING
    }

    interface Listener {
        fun onStatusChanged(status: VpnStatus)
        fun onError(message: String)
    }

    private const val TUNNEL_NAME = "MyVPN"

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var backend: Backend? = null

    @Volatile
    private var currentStatus: VpnStatus = VpnStatus.DISCONNECTED

    private var listener: Listener? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = TUNNEL_NAME

        override fun onStateChange(newState: Tunnel.State) {
            val mapped = when (newState) {
                Tunnel.State.UP -> VpnStatus.CONNECTED
                Tunnel.State.DOWN -> VpnStatus.DISCONNECTED
                Tunnel.State.TOGGLE -> VpnStatus.CONNECTING
            }
            updateStatus(mapped)
        }
    }

    private fun getBackend(context: Context): Backend {
        backend?.let { return it }
        synchronized(this) {
            backend?.let { return it }
            return GoBackend(context.applicationContext).also { backend = it }
        }
    }

    fun setListener(l: Listener?) {
        listener = l
        l?.onStatusChanged(currentStatus)
    }

    fun getStatus(): VpnStatus = currentStatus

    fun syncStatus(context: Context) {
        executor.execute {
            try {
                val running = getBackend(context).runningTunnelNames.contains(TUNNEL_NAME)
                val target = if (running) VpnStatus.CONNECTED else VpnStatus.DISCONNECTED
                if (currentStatus != VpnStatus.CONNECTING && currentStatus != VpnStatus.DISCONNECTING) {
                    updateStatus(target)
                }
            } catch (_: Exception) {
                // Keep last known state
            }
        }
    }

    fun connect(context: Context) {
        if (currentStatus == VpnStatus.CONNECTING || currentStatus == VpnStatus.CONNECTED) return
        val appContext = context.applicationContext
        updateStatus(VpnStatus.CONNECTING)

        executor.execute {
            try {
                val config = ConfigStorage.loadEffectiveConfig(appContext)
                getBackend(appContext).setState(tunnel, Tunnel.State.UP, config)
                updateStatus(VpnStatus.CONNECTED)
            } catch (e: IllegalStateException) {
                updateStatus(VpnStatus.DISCONNECTED)
                postError(e.message ?: "Could not load your VPN configuration.")
            } catch (_: Exception) {
                updateStatus(VpnStatus.DISCONNECTED)
                postError("Failed to connect. Check your .conf file and network connection.")
            }
        }
    }

    fun disconnect(context: Context) {
        if (currentStatus == VpnStatus.DISCONNECTING || currentStatus == VpnStatus.DISCONNECTED) return
        val appContext = context.applicationContext
        updateStatus(VpnStatus.DISCONNECTING)

        executor.execute {
            try {
                getBackend(appContext).setState(tunnel, Tunnel.State.DOWN, null)
                updateStatus(VpnStatus.DISCONNECTED)
            } catch (_: Exception) {
                syncStatus(appContext)
                postError("Failed to disconnect the VPN tunnel.")
            }
        }
    }

    private fun updateStatus(status: VpnStatus) {
        currentStatus = status
        mainHandler.post {
            listener?.onStatusChanged(status)
        }
    }

    private fun postError(message: String) {
        mainHandler.post {
            listener?.onError(message)
        }
    }
}
