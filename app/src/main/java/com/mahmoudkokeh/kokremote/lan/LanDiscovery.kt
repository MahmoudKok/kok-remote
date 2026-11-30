package com.mahmoudkokeh.kokremote.lan

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.system.ErrnoException
import android.system.OsConstants
import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun lanRoutes(context: Context) = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val networks = mutableMapOf<Network, LanRoute>()
    val wifi = mutableMapOf<Network, Boolean>()
    val request = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
        .build()
    val lock = Any()
    val listener = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            synchronized(lock) {
                val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                wifi[network] = isWifi
                networks[network]?.let { networks[network] = it.copy(wifi = isWifi) }
                trySend(networks.values.sortedByDescending { it.wifi })
            }
        }

        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            val iface = properties.interfaceName
            val links = properties.linkAddresses.mapNotNull { link ->
                val ip = link.address as? Inet4Address ?: return@mapNotNull null
                if (ip.isPrivateLan() && link.prefixLength in 1..32) LanSubnet(ip, link.prefixLength) else null
            }
            synchronized(lock) {
                if (iface == null || links.isEmpty()) networks.remove(network)
                else networks[network] = LanRoute(network, iface, wifi[network] == true, links)
                trySend(networks.values.sortedByDescending { it.wifi })
            }
        }

        override fun onLost(network: Network) {
            synchronized(lock) {
                wifi.remove(network)
                networks.remove(network)
                trySend(networks.values.sortedByDescending { it.wifi })
            }
        }
    }
    trySend(emptyList())
    manager.registerNetworkCallback(request, listener)
    awaitClose { manager.unregisterNetworkCallback(listener) }
}.buffer(Channel.CONFLATED).distinctUntilChanged()

internal data class LanObservation(
    val address: LanAddress,
    val pin: String,
    val name: String,
    val capabilities: Set<String>,
    val expiresAt: Long,
)

private val fields = setOf("version", "type", "request_id", "device_id", "name", "os", "port", "ttl_seconds", "capabilities")
private val required = fields - "request_id"
private const val DISCOVERY_PORT = 45631
private const val OBSERVATION_MS = 45_000L
private const val DISCOVER_INTERVAL_MS = 15_000L

internal suspend fun discoverLan(
    context: Context,
    route: LanRoute,
    ready: suspend () -> Unit,
    result: suspend (List<LanObservation>) -> Unit,
) = withContext(Dispatchers.IO) {
    val group = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(239.toByte(), 255.toByte(), 77, 77)), DISCOVERY_PORT)
    val iface = NetworkInterface.getByName(route.interfaceName) ?: throw LanFailure("discovery_interface")
    if (!iface.isUp || !iface.supportsMulticast()) throw LanFailure("discovery_interface")
    val wifi = if (route.wifi) context.getSystemService(WifiManager::class.java) else null
    val multicastLock = wifi?.createMulticastLock("KokRemoteDiscovery")?.apply { setReferenceCounted(false) }
    val observations = linkedMapOf<Pair<String, LanAddress>, LanObservation>()
    val requestIds = linkedMapOf<String, Long>()
    var stage = "discovery_lock"
    try {
        if (route.wifi && multicastLock == null) throw LanFailure("discovery_lock")
        multicastLock?.acquire()
        stage = "discovery_join"
        // Announcements arrive on the shared group port. Replies return to the
        // source port of the query, which uses an explicit private IPv4 address.
        MulticastSocket(null).use { listener ->
            listener.reuseAddress = true
            listener.bind(InetSocketAddress(InetAddress.getByAddress(ByteArray(4)), DISCOVERY_PORT))
            listener.soTimeout = 150
            listener.joinGroup(group, iface)
            stage = "discovery_query"
            MulticastSocket(null).use { query ->
                if (context.getSystemService(ConnectivityManager::class.java).activeNetwork != route.network) {
                    route.network.bindSocket(query)
                }
                query.bind(InetSocketAddress(route.links.first().address, 0))
                query.networkInterface = iface
                query.timeToLive = 1
                query.soTimeout = 150
                val receivers = listOf(query, listener)
                var nextDiscover = 0L
                var readyAfter = 0L
                var announcedReady = false
                var nextPublish = 0L
                var changed = false
                val packet = DatagramPacket(ByteArray(2049), 2049)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val now = SystemClock.elapsedRealtime()
                    requestIds.entries.removeAll { it.value <= now }
                    if (observations.entries.removeAll { it.value.expiresAt <= now }) changed = true
                    if (changed && now >= nextPublish) {
                        changed = false
                        nextPublish = now + 400L
                        result(observations.values.toList())
                    }
                    if (!announcedReady && readyAfter != 0L && (now >= readyAfter || observations.isNotEmpty())) {
                        announcedReady = true
                        ready()
                    }
                    if (now >= nextDiscover) {
                        val id = base64Url(randomBytes(16))
                        val bytes = JSONObject().put("version", 1).put("type", "discover").put("request_id", id)
                            .toString().toByteArray(Charsets.UTF_8)
                        requestIds[id] = now + OBSERVATION_MS
                        query.send(DatagramPacket(bytes, bytes.size, group))
                        if (readyAfter == 0L) {
                            readyAfter = now + 2_500
                            nextDiscover = now + 1_000
                        } else {
                            nextDiscover = now + DISCOVER_INTERVAL_MS
                        }
                        stage = "discovery_io"
                    }
                    for (receiver in receivers) {
                        packet.length = packet.data.size
                        try { receiver.receive(packet) } catch (_: SocketTimeoutException) { continue }
                        val source = packet.address as? Inet4Address ?: continue
                        if (!route.reaches(source) || packet.length > 2048) continue
                        val message = parseObservation(packet, source, requestIds.keys, SystemClock.elapsedRealtime()) ?: continue
                        val key = message.pin to message.address
                        if (key !in observations && observations.size >= 128) continue
                        val old = observations.put(key, message)
                        if (old?.copy(expiresAt = message.expiresAt) != message) changed = true
                    }
                }
            }
        }
    } catch (_: SecurityException) {
        throw LanFailure("discovery_permission")
    } catch (failure: IOException) {
        val denied = generateSequence<Throwable>(failure) { it.cause }.take(12)
            .filterIsInstance<ErrnoException>().any { it.errno == OsConstants.EACCES || it.errno == OsConstants.EPERM }
        if (denied) throw LanFailure("discovery_socket_denied")
        throw LanFailure(stage)
    } finally {
        if (multicastLock?.isHeld == true) multicastLock.release()
    }
}

private fun parseObservation(
    packet: DatagramPacket, source: Inet4Address, requests: Set<String>, now: Long,
): LanObservation? = runCatching {
    val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(packet.data, 0, packet.length)).toString()
    // JsonReader rejects lenient JSON and duplicate keys before conversion to protocol types.
    val json = android.util.JsonReader(text.reader()).use { reader ->
        val value = JSONObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (name !in fields || value.has(name)) return null
            val item: Any = when (reader.peek()) {
                android.util.JsonToken.NUMBER -> reader.nextString().toBigDecimal()
                android.util.JsonToken.STRING -> reader.nextString()
                android.util.JsonToken.BEGIN_ARRAY -> {
                    val array = JSONArray()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        if (reader.peek() != android.util.JsonToken.STRING) return null
                        array.put(reader.nextString())
                    }
                    reader.endArray()
                    array
                }
                else -> return null
            }
            value.put(name, item)
        }
        reader.endObject()
        if (reader.peek() != android.util.JsonToken.END_DOCUMENT) return null
        value
    }
    fun integer(key: String) = (json.get(key) as java.math.BigDecimal).intValueExact()
    if (required.any { !json.has(it) } || integer("version") != 1 || integer("ttl_seconds") != 45 ||
        json.get("os") != "windows") return null
    when (json.get("type")) {
        "announce" -> if (json.has("request_id")) return null
        "response" -> if ((json.get("request_id") as? String) !in requests) return null
        else -> return null
    }
    val pin = (json.get("device_id") as? String)?.takeIf(lanPinPattern::matches) ?: return null
    val name = (json.get("name") as? String)?.takeIf { it.codePointCount(0, it.length) in 1..96 } ?: return null
    val port = integer("port").takeIf { it in 1..65535 } ?: return null
    val caps = json.getJSONArray("capabilities")
    val capabilities = (0 until caps.length()).map(caps::getString).toSet()
    if (caps.length() != capabilities.size || !lanCapabilities.containsAll(capabilities)) return null
    LanObservation(LanAddress(source, port), pin, name, capabilities, now + OBSERVATION_MS)
}.getOrNull()
