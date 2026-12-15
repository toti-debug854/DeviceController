package com.example.devicecontroller

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Naghahanap ng mga device sa parehong WiFi network gamit ang:
 *  1. mDNS / Bonjour (NsdManager)
 *  2. SSDP / UPnP (multicast M-SEARCH)
 */
class DeviceScanner(
    context: Context,
    private val onDevice: (Device) -> Unit
) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val main = Handler(Looper.getMainLooper())

    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var multicastLock: WifiManager.MulticastLock? = null
    private var ssdpThread: Thread? = null

    @Volatile
    private var running = false

    fun start() {
        stop()
        running = true

        multicastLock = wifi.createMulticastLock("devicecontroller-scan").apply {
            setReferenceCounted(false)
            acquire()
        }

        for (type in SERVICE_TYPES) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) = enqueue(service)
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    Log.w(TAG, "Discovery failed for $serviceType: $errorCode")
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            listeners.add(listener)
            try {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            } catch (e: Exception) {
                Log.w(TAG, "discoverServices error for $type", e)
            }
        }

        ssdpThread = Thread { ssdpScan() }.also {
            it.isDaemon = true
            it.start()
        }
    }

    fun stop() {
        running = false
        for (l in listeners) {
            try {
                nsd.stopServiceDiscovery(l)
            } catch (e: Exception) {
                // hindi pa nagsimula o tapos na; okay lang
            }
        }
        listeners.clear()
        synchronized(queue) {
            queue.clear()
            resolving = false
        }
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    // ---------- mDNS ----------

    private fun enqueue(info: NsdServiceInfo) {
        synchronized(queue) { queue.addLast(info) }
        resolveNext()
    }

    private fun resolveNext() {
        val next = synchronized(queue) {
            if (resolving) return
            val n = queue.removeFirstOrNull() ?: return
            resolving = true
            n
        }
        try {
            @Suppress("DEPRECATION")
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    finishResolve()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val host = serviceInfo.host?.hostAddress
                    if (host != null && running) {
                        val type = serviceInfo.serviceType.trim('.', ' ')
                        emit(Device(host, serviceInfo.serviceName, serviceInfo.port, "mDNS $type"))
                    }
                    finishResolve()
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "resolveService error", e)
            finishResolve()
        }
    }

    private fun finishResolve() {
        synchronized(queue) { resolving = false }
        resolveNext()
    }

    // ---------- SSDP ----------

    private fun ssdpScan() {
        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 1000
                val request = (
                    "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: ssdp:all\r\n\r\n"
                    ).toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) {
                    socket.send(DatagramPacket(request, request.size, group, 1900))
                }

                val endAt = System.currentTimeMillis() + 6000
                val buffer = ByteArray(2048)
                while (running && System.currentTimeMillis() < endAt) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        handleSsdp(packet)
                    } catch (e: SocketTimeoutException) {
                        // magpatuloy hanggang matapos ang oras
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "SSDP error", e)
        }
    }

    private fun handleSsdp(packet: DatagramPacket) {
        val text = String(packet.data, 0, packet.length)
        val headers = text.lines().drop(1).mapNotNull { line ->
            val i = line.indexOf(':')
            if (i > 0) line.substring(0, i).trim().uppercase() to line.substring(i + 1).trim() else null
        }.toMap()

        val host = packet.address.hostAddress ?: return
        val port = runCatching { URL(headers["LOCATION"]).port }.getOrDefault(-1)
            .let { if (it > 0) it else 80 }
        val name = headers["SERVER"] ?: headers["ST"] ?: host
        emit(Device(host, name, port, "SSDP"))
    }

    private fun emit(device: Device) {
        main.post { if (running) onDevice(device) }
    }

    companion object {
        private const val TAG = "DeviceScanner"

        private val SERVICE_TYPES = listOf(
            "_http._tcp.",
            "_googlecast._tcp.",
            "_hap._tcp.",
            "_airplay._tcp.",
            "_esphomelib._tcp.",
            "_hue._tcp.",
            "_spotify-connect._tcp.",
            "_ipp._tcp.",
            "_printer._tcp."
        )
    }
}
