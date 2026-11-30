package com.mahmoudkokeh.kokremote.lan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class TrustedDesktop(
    val peer: LanPeer,
    val alias: String = "",
    val lastAddress: LanAddress? = null,
    val lastConnected: Long = 0,
    val bluetoothAddress: String? = null,
) {
    val name: String get() = alias.ifBlank { peer.name }
}

internal class LanTrust(context: Context) {
    private val prefs = context.getSharedPreferences("kok_lan_trust", Context.MODE_PRIVATE)
    fun load(): List<TrustedDesktop> {
        val rows = runCatching { JSONArray(prefs.getString("desktops", "[]")) }.getOrDefault(JSONArray())
        return (0 until rows.length()).mapNotNull { index ->
            runCatching {
                val row = rows.getJSONObject(index)
                val pin = row.getString("pin")
                if (!lanPinPattern.matches(pin) || row.getString("device_id") != pin) return@runCatching null
                val addresses = row.getJSONArray("addresses")
                val caps = row.getJSONArray("capabilities")
                TrustedDesktop(
                    peer = LanPeer(pin, row.getString("name"),
                        (0 until addresses.length()).mapNotNull { LanAddress.parse(addresses.getString(it)) },
                        (0 until caps.length()).map(caps::getString).toSet().intersect(lanCapabilities)),
                    alias = row.optString("alias"),
                    lastAddress = LanAddress.parse(row.optString("last_address")),
                    lastConnected = row.optLong("last_connected"),
                    bluetoothAddress = row.optString("bluetooth_address").takeUnless(String::isBlank),
                )
            }.getOrNull()
        }.distinctBy { it.peer.pin }
    }

    fun save(devices: List<TrustedDesktop>) {
        val payload = JSONArray()
        devices.forEach { device ->
            payload.put(JSONObject().put("pin", device.peer.pin).put("device_id", device.peer.pin)
                .put("name", device.peer.name).put("alias", device.alias)
                .put("addresses", JSONArray(device.peer.addresses.map { it.authority }))
                .put("capabilities", JSONArray(device.peer.capabilities.toList()))
                .put("last_address", device.lastAddress?.authority.orEmpty())
                .put("last_connected", device.lastConnected)
                .put("bluetooth_address", device.bluetoothAddress.orEmpty()))
        }
        prefs.edit().putString("desktops", payload.toString()).apply()
    }
}
