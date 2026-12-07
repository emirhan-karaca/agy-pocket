package dev.agypocket.app.util

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address

data class DiscoveredAdbPorts(
    val pairingHost: String? = null,
    val pairingPort: Int? = null,
    val connectHost: String? = null,
    val connectPort: Int? = null,
    val isScanning: Boolean = false
)

/**
 * Discovers Android 11+ Wireless Debugging mDNS services on the device:
 * - `_adb-tls-pairing._tcp.` (Pairing port while the 6-digit pairing dialog is open)
 * - `_adb-tls-connect._tcp.` (Active wireless debugging connection port)
 */
class WirelessAdbDiscovery(context: Context) {
    companion object {
        private const val TYPE_PAIRING = "_adb-tls-pairing._tcp."
        private const val TYPE_CONNECT = "_adb-tls-connect._tcp."
    }

    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val _discovered = MutableStateFlow(DiscoveredAdbPorts())
    val discovered: StateFlow<DiscoveredAdbPorts> = _discovered.asStateFlow()

    private val lock = Any()
    private val pendingResolves = ArrayDeque<Pair<NsdServiceInfo, Boolean>>()
    private var resolving = false
    private var started = false
    private var multicastLock: WifiManager.MulticastLock? = null

    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var connectListener: NsdManager.DiscoveryListener? = null

    fun start() {
        synchronized(lock) {
            if (started || nsdManager == null) return
            started = true
        }

        runCatching {
            multicastLock = wifiManager?.createMulticastLock("agypocket-adb-mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        val pListener = buildDiscoveryListener(isPairing = true)
        val cListener = buildDiscoveryListener(isPairing = false)
        pairingListener = pListener
        connectListener = cListener

        val pOk = runCatching {
            nsdManager?.discoverServices(TYPE_PAIRING, NsdManager.PROTOCOL_DNS_SD, pListener)
        }.isSuccess
        val cOk = runCatching {
            nsdManager?.discoverServices(TYPE_CONNECT, NsdManager.PROTOCOL_DNS_SD, cListener)
        }.isSuccess

        _discovered.update { it.copy(isScanning = pOk || cOk) }
    }

    fun stop() {
        val pListener: NsdManager.DiscoveryListener?
        val cListener: NsdManager.DiscoveryListener?
        synchronized(lock) {
            if (!started) return
            started = false
            pendingResolves.clear()
            resolving = false
            pListener = pairingListener
            cListener = connectListener
            pairingListener = null
            connectListener = null
        }

        pListener?.let { runCatching { nsdManager?.stopServiceDiscovery(it) } }
        cListener?.let { runCatching { nsdManager?.stopServiceDiscovery(it) } }
        runCatching {
            multicastLock?.takeIf { it.isHeld }?.release()
        }
        multicastLock = null
        _discovered.update { it.copy(isScanning = false) }
    }

    private fun buildDiscoveryListener(isPairing: Boolean): NsdManager.DiscoveryListener =
        object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _discovered.update { it.copy(isScanning = true) }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                enqueueResolve(serviceInfo, isPairing)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                // Keep last discovered port visible unless replaced; pairing dialogs close quickly.
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager?.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager?.stopServiceDiscovery(this) }
            }
        }

    private fun enqueueResolve(serviceInfo: NsdServiceInfo, isPairing: Boolean) {
        synchronized(lock) {
            if (!started) return
            pendingResolves.addLast(serviceInfo to isPairing)
            if (resolving) return
            resolving = true
        }
        drainResolveQueue()
    }

    @Suppress("DEPRECATION")
    private fun drainResolveQueue() {
        val next = synchronized(lock) {
            if (!started || pendingResolves.isEmpty()) {
                resolving = false
                return
            }
            pendingResolves.removeFirst()
        }

        val (info, isPairing) = next
        val mgr = nsdManager ?: run {
            synchronized(lock) { resolving = false }
            return
        }

        val resolveResult = runCatching {
            mgr.resolveService(
                info,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        drainResolveQueue()
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val port = serviceInfo.port
                        val rawHost = serviceInfo.host
                        val ipv4 = (rawHost as? Inet4Address)?.hostAddress
                            ?: rawHost?.hostAddress?.takeIf { !it.contains(':') }
                        if (port in 1..65535) {
                            _discovered.update { current ->
                                if (isPairing) {
                                    current.copy(
                                        pairingHost = ipv4 ?: current.pairingHost,
                                        pairingPort = port
                                    )
                                } else {
                                    current.copy(
                                        connectHost = ipv4 ?: current.connectHost,
                                        connectPort = port
                                    )
                                }
                            }
                        }
                        drainResolveQueue()
                    }
                }
            )
        }
        if (resolveResult.isFailure) {
            drainResolveQueue()
        }
    }
}
