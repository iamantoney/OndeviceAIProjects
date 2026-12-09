package com.example.mesh

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.data.ClusterPeer
import com.example.data.NodeRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Manages zero-config Wi-Fi peer discovery & service advertisement via Android NsdManager (mDNS).
 * Advertises _langchat._tcp. with TXT attributes: role, device, model.
 */
class MeshClusterManager(
    private val context: Context,
    private val lanClient: MeshLanClient
) {
    companion object {
        const val SERVICE_TYPE = "_langchat._tcp."
    }

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var multicastLock: WifiManager.MulticastLock? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _discoveredPeers = MutableStateFlow<List<ClusterPeer>>(emptyList())
    val discoveredPeers: StateFlow<List<ClusterPeer>> = _discoveredPeers.asStateFlow()

    private val _discoveryStatus = MutableStateFlow("Tap Scan LAN to discover worker phones on Wi-Fi")
    val discoveryStatus: StateFlow<String> = _discoveryStatus.asStateFlow()

    fun registerWorkerService(port: Int, role: NodeRole, modelName: String) {
        unregisterWorkerService()
        val manager = nsdManager ?: return
        val deviceLabel = (Build.MODEL ?: "Android").take(16)
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "LangChat-${role.shortCode.replace(" ", "")}-${deviceLabel.replace(" ", "")}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("role", role.wireValue)
            setAttribute("device", deviceLabel)
            setAttribute("model", modelName.take(36))
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                registeredServiceName = null
            }

            override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                registeredServiceName = null
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    fun unregisterWorkerService() {
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { nsdManager?.unregisterService(listener) }
        registeredServiceName = null
    }

    fun startDiscovery() {
        stopDiscovery()
        val manager = nsdManager ?: run {
            _discoveryStatus.value = "NSD service unavailable on this device. Use Manual IP."
            return
        }

        acquireMulticastLock()
        _discoveryStatus.value = "Scanning Wi-Fi for LangChat workers..."

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isDiscovering.value = true
                _discoveryStatus.value = "Listening on Wi-Fi ($SERVICE_TYPE)"
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceName == registeredServiceName) return
                resolvePeer(manager, service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                _discoveredPeers.update { list ->
                    list.filterNot { it.id == service.serviceName }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isDiscovering.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
                _discoveryStatus.value = "mDNS discovery failed (code $errorCode). You can still add peers by IP."
                runCatching { manager.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
            }
        }

        discoveryListener = listener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isDiscovering.value = false
            _discoveryStatus.value = "Unable to start mDNS scan: ${it.message}"
        }
    }

    @Suppress("DEPRECATION")
    private fun resolvePeer(manager: NsdManager, service: NsdServiceInfo) {
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host?.hostAddress ?: return
                val port = info.port
                val localIp = getLocalWifiIpAddress()
                if (host == localIp && info.serviceName == registeredServiceName) return

                val roleAttr = info.attributes["role"]?.decodeToString()
                val deviceAttr = info.attributes["device"]?.decodeToString()
                val modelAttr = info.attributes["model"]?.decodeToString()

                val peer = ClusterPeer(
                    id = info.serviceName,
                    deviceName = deviceAttr?.ifBlank { info.serviceName } ?: info.serviceName,
                    role = NodeRole.fromWire(roleAttr),
                    host = host,
                    port = port,
                    modelName = modelAttr.orEmpty(),
                    isManual = false,
                    isHealthy = true
                )

                _discoveredPeers.update { existing ->
                    existing.filterNot { it.id == peer.id || (it.host == peer.host && it.port == peer.port) } + peer
                }

                // Immediately verify health & live RTT
                scope.launch {
                    val health = lanClient.pingPeer(peer)
                    _discoveredPeers.update { list ->
                        list.map { item ->
                            if (item.id == peer.id) {
                                item.copy(
                                    isHealthy = health.isHealthy,
                                    lastPingMs = health.pingMs,
                                    deviceName = health.deviceName,
                                    role = health.role,
                                    modelName = health.modelName,
                                    asrEngine = health.asrEngine,
                                    supportsStreaming = health.supportsStreaming
                                )
                            } else item
                        }
                    }
                }
            }
        }

        runCatching { manager.resolveService(service, resolveListener) }
    }

    fun stopDiscovery() {
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        releaseMulticastLock()
        _isDiscovering.value = false
    }

    fun refreshHealthFor(peers: List<ClusterPeer>, onUpdated: (ClusterPeer) -> Unit) {
        peers.forEach { peer ->
            scope.launch {
                val health = lanClient.pingPeer(peer)
                val updated = peer.copy(
                    isHealthy = health.isHealthy,
                    lastPingMs = health.pingMs,
                    deviceName = health.deviceName,
                    role = if (health.isHealthy) health.role else peer.role,
                    modelName = health.modelName.ifBlank { peer.modelName },
                    asrEngine = health.asrEngine.ifBlank { peer.asrEngine },
                    supportsStreaming = health.supportsStreaming
                )
                if (!peer.isManual) {
                    _discoveredPeers.update { list ->
                        list.map { if (it.id == peer.id) updated else it }
                    }
                }
                onUpdated(updated)
            }
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("langchat_mdns")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
    }

    fun getLocalWifiIpAddress(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses.toList()
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return@runCatching ip
                        }
                    }
                }
            }
            "Not connected to Wi-Fi"
        }.getOrDefault("Unavailable")
    }
}
