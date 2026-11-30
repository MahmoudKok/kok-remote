package com.mahmoudkokeh.kokremote.lan

import android.net.Network
import android.util.Base64
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONObject

internal const val LAN_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
internal const val ANDROID_16_LAN_PERMISSION = "android.permission.NEARBY_WIFI_DEVICES"
internal const val LAN_DNS = "kokremote.local"
internal val lanPinPattern = Regex("[0-9a-f]{64}")
internal val lanCapabilities = setOf("cursor-preview", "monitor-preview", "mouse", "keyboard")
private val tokenPattern = Regex("[A-Za-z0-9_-]{43}")
private val random = SecureRandom()

internal fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
internal fun base64Url(bytes: ByteArray): String =
    Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
internal fun decodeBase64Url(text: String): ByteArray = Base64.decode(text, Base64.URL_SAFE)
internal fun isLanToken(text: String): Boolean =
    tokenPattern.matches(text) && base64Url(decodeBase64Url(text)) == text

internal fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
internal fun fingerprint(bytes: ByteArray): String =
    sha256(bytes).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun Inet4Address.isPrivateLan(): Boolean {
    val first = address[0].toInt() and 255
    val second = address[1].toInt() and 255
    return first == 10 || first == 172 && second in 16..31 || first == 192 && second == 168
}

internal data class LanAddress(val ip: Inet4Address, val port: Int) {
    val authority: String get() = "${ip.hostAddress}:$port"

    companion object {
        private val authority = Regex("((?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}):([1-9][0-9]{0,4})")
        fun parse(value: String): LanAddress? {
            val match = authority.matchEntire(value) ?: return null
            val port = match.groupValues[2].toInt().takeIf { it in 1..65535 } ?: return null
            val octets = match.groupValues[1].split('.').map(String::toInt)
            if (octets.any { it > 255 }) return null
            val ip = InetAddress.getByAddress(octets.map(Int::toByte).toByteArray()) as Inet4Address
            return LanAddress(ip, port).takeIf { ip.isPrivateLan() }
        }
    }
}

internal data class LanRoute(
    val network: Network,
    val interfaceName: String,
    val wifi: Boolean,
    val links: List<LanSubnet>,
) {
    fun reaches(address: Inet4Address): Boolean = address.isPrivateLan() && links.any { it.contains(address) }
}

internal data class LanSubnet(val address: Inet4Address, val prefixLength: Int) {
    fun contains(other: Inet4Address): Boolean {
        val bits = prefixLength
        if (bits !in 1..32) return false
        val source = java.nio.ByteBuffer.wrap(address.address).int
        val target = java.nio.ByteBuffer.wrap(other.address).int
        val networkMask = -1 shl (32 - bits)
        return ((source xor target) and networkMask) == 0
    }
}

internal data class LanPeer(
    val pin: String,
    val name: String,
    val addresses: List<LanAddress>,
    val capabilities: Set<String> = lanCapabilities,
)

internal data class LanInvitation(val address: LanAddress, val pin: String, val token: String) {
    companion object {
        fun parse(value: String): LanInvitation? {
            if (value.length > 512) return null
            val uri = try { URI(value.trim()) } catch (_: java.net.URISyntaxException) { return null }
            if (uri.scheme != "https" || uri.rawUserInfo != null || uri.rawQuery != null ||
                uri.rawPath !in listOf("", "/")) return null
            val authority = uri.rawAuthority ?: return null
            val address = LanAddress.parse(authority)
                ?: LanAddress.parse("$authority:443") ?: return null
            val entries = uri.rawFragment?.split('&') ?: return null
            if (entries.size != 3) return null
            val fields = entries.map { it.split('=', limit = 2) }
            if (fields.any { it.size != 2 }) return null
            val values = fields.associate { it[0] to it[1] }
            if (values.keys != setOf("kokremote", "pin", "invite") || values["kokremote"] != "1") return null
            val pin = values.getValue("pin").takeIf(lanPinPattern::matches) ?: return null
            val token = values.getValue("invite").takeIf(::isLanToken) ?: return null
            return LanInvitation(address, pin, token)
        }
    }
}

internal data class LanGrants(val view: Boolean, val input: Boolean) {
    val any get() = view || input
    val flags get() = (if (view) "1" else "0") + if (input) "1" else "0"
    fun json() = JSONObject().put("view", view).put("input", input)

    companion object {
        fun parse(json: JSONObject) = LanGrants(json.get("view") as Boolean, json.get("input") as Boolean)
    }
}

internal class LanFailure(val code: String, val status: Int = 0) : IOException(code)

internal fun validClientAlias(value: String): String? {
    // Go strings.TrimSpace follows Unicode White_Space, including NBSP and NEL.
    val alias = value.trim { Character.isSpaceChar(it) || it in '\u0009'..'\u000d' || it == '\u0085' }
    return alias.takeIf { it.isNotEmpty() && it.none { ch -> Character.isISOControl(ch) } &&
        it.toByteArray(Charsets.UTF_8).size <= 96 && Charsets.UTF_8.newEncoder().canEncode(it) }
}
