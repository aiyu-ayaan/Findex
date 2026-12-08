package com.aiyu.findex.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** An SMB server seen on the local network. [name] is the mDNS name, or the address when only the port answered. */
data class DiscoveredHost(val host: String, val name: String)

/** [scanning] stays true until the port sweep has asked every address; mDNS keeps listening after. */
data class SmbScan(val hosts: List<DiscoveredHost> = emptyList(), val scanning: Boolean = true)

/**
 * Finds SMB servers on the Wi-Fi / Ethernet network: mDNS `_smb._tcp` (Samba, macOS, most NAS) plus a
 * TCP 445 sweep of the phone's /24 (Windows does not advertise over mDNS).
 */
@Singleton
class SmbDiscovery @Inject constructor(@ApplicationContext private val context: Context) {

    /** Running list of hosts, growing as they answer; scanning stops when the collector cancels. */
    fun discover(): Flow<SmbScan> = callbackFlow {
        val found = LinkedHashMap<String, DiscoveredHost>()
        val lock = Any()
        var scanning = true
        fun emit() = trySend(SmbScan(synchronized(lock) { found.values.sortedWith(compareBy({ it.name == it.host }, { it.name.lowercase() })) }, scanning))
        fun add(h: DiscoveredHost, preferName: Boolean) {
            synchronized(lock) {
                val old = found[h.host]
                if (old != null && !(preferName && old.name == old.host)) return
                found[h.host] = h
            }
            emit()
        }
        emit()

        // mDNS: resolve one service at a time (older NsdManager allows one resolve in flight).
        val nsd = context.getSystemService(NsdManager::class.java)
        val resolveQueue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        launch { for (info in resolveQueue) resolve(nsd, info)?.let { r -> hostOf(r)?.let { add(DiscoveredHost(it, r.serviceName), preferName = true) } } }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { resolveQueue.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        val started = nsd != null && runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess

        // Port sweep, 64 probes in flight.
        launch(Dispatchers.IO) {
            val gate = Semaphore(SWEEP_PARALLEL)
            coroutineScope {
                sweepTargets().forEach { ip ->
                    launch { gate.withPermit { if (smbPortOpen(ip)) add(DiscoveredHost(ip, ip), preferName = false) } }
                }
            }
            scanning = false
            emit()
        }

        awaitClose {
            resolveQueue.close()
            if (started) runCatching { nsd?.stopServiceDiscovery(listener) }
        }
    }.flowOn(Dispatchers.Default)

    /** Other addresses in the phone's /24 on the active local network, empty on mobile data. */
    private fun sweepTargets(): List<String> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val net = cm.activeNetwork ?: return emptyList()
        val caps = cm.getNetworkCapabilities(net) ?: return emptyList()
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return emptyList()
        val own = cm.getLinkProperties(net)?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
            ?: return emptyList()
        return subnetHosts(own.address.hostAddress ?: return emptyList(), own.prefixLength)
    }

    private fun smbPortOpen(ip: String): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(ip, NetworkProtocol.SMB.defaultPort), PROBE_TIMEOUT_MS) }
        true
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager?, info: NsdServiceInfo): NsdServiceInfo? = withTimeoutOrNull(RESOLVE_MS) {
        suspendCancellableCoroutine { cont ->
            val l = object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { if (cont.isActive) cont.resume(null) }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) { if (cont.isActive) cont.resume(serviceInfo) }
            }
            runCatching { nsd?.resolveService(info, l) ?: cont.resume(null) }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    @Suppress("DEPRECATION")
    private fun hostOf(info: NsdServiceInfo): String? = if (Build.VERSION.SDK_INT >= 34) {
        info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress ?: info.hostAddresses.firstOrNull()?.hostAddress
    } else {
        info.host?.hostAddress
    }

    companion object {
        private const val SERVICE_TYPE = "_smb._tcp"
        private const val RESOLVE_MS = 3_000L
        private const val PROBE_TIMEOUT_MS = 400
        private const val SWEEP_PARALLEL = 64

        /**
         * Hosts of [ip]'s subnet, without the network, broadcast and [ip] itself.
         * shortcut: subnets wider than /24 are cut to the phone's own /24 (254 probes); sweep more if users ask.
         */
        fun subnetHosts(ip: String, prefix: Int): List<String> {
            val parts = ip.split('.').mapNotNull { it.toIntOrNull() }
            if (parts.size != 4 || prefix !in 1..32) return emptyList()
            val addr = parts.fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
            val p = maxOf(prefix, 24)
            if (p >= 31) return emptyList()
            val mask = (0xFFFFFFFFL shl (32 - p)) and 0xFFFFFFFFL
            val network = addr and mask
            val broadcast = network or (mask.inv() and 0xFFFFFFFFL)
            return ((network + 1) until broadcast).filter { it != addr }.map { a ->
                "${(a shr 24) and 255}.${(a shr 16) and 255}.${(a shr 8) and 255}.${a and 255}"
            }
        }
    }
}
