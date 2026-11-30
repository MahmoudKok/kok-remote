package com.mahmoudkokeh.kokremote.lan

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import com.mahmoudkokeh.kokremote.hid.KeyboardSubmission
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.input.RemoteControlState
import com.mahmoudkokeh.kokremote.input.RemoteInput
import android.system.ErrnoException
import android.system.OsConstants
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal data class PairCheck(
    val pin: String,
    val name: String,
    val permissions: LanGrants,
    val code: String? = null,
    val approved: Boolean = false,
    val compared: Boolean = false,
)

internal data class LanConnection(
    val id: Long,
    val device: TrustedDesktop,
    val address: LanAddress,
    val grants: LanGrants,
)

internal data class LanState(
    val permission: Boolean = false,
    val tlsSupported: Boolean = Build.VERSION.SDK_INT >= 29,
    val scanning: Boolean = false,
    val discoveryReady: Boolean = false,
    val discoveryIssue: String? = null,
    val reachable: Boolean = false,
    val nearby: List<LanPeer> = emptyList(),
    val trusted: List<TrustedDesktop> = emptyList(),
    val pairing: PairCheck? = null,
    val connecting: String? = null,
    val connectingPin: String? = null,
    val connection: LanConnection? = null,
    val wifiSelected: Boolean = false,
    val error: String? = null,
) {
    fun remoteControl(): RemoteControlState {
        val connected = connection
        return RemoteControlState(
            connection = when {
                connecting != null || pairing != null -> LinkState.CONNECTING
                connected != null -> LinkState.CONNECTED
                else -> LinkState.DISCONNECTED
            },
            name = connected?.device?.name,
            session = connected?.id ?: 0L,
            mouse = connected != null && connected.grants.input && "mouse" in connected.device.peer.capabilities,
            keyboard = connected != null && connected.grants.input && "keyboard" in connected.device.peer.capabilities,
            wifi = true,
            pairing = pairing != null,
        )
    }
}

/** Retained by the activity. Only main-thread callbacks mutate session and routing state. */
internal class LanController(
    context: Context,
    private val suspendBluetooth: () -> Unit,
) {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val identities = LanIdentityStore(app)
    private val trust = LanTrust(app)
    private val scope = MainScope()
    private val mutable = MutableStateFlow(LanState(trusted = trust.load()))
    val state = mutable.asStateFlow()
    private val mutableStreamDiagnostics = MutableStateFlow<StreamStatus?>(null)
    val streamDiagnostics = mutableStreamDiagnostics.asStateFlow()
    private var foreground = false
    private var android16LanDenied = false
    private var picker = false
    private var window = false
    private var controls = false
    private var routes = emptyList<LanRoute>()
    private var routeJob: Job? = null
    private var discoveryJob: Job? = null
    private val discoveryLock = Mutex()
    private var attempt: Job? = null
    private var heartbeat: Job? = null
    private var inputJob: Job? = null
    private var session: Session? = null
    private var intentPin: String? = null
    private var nextConnection = 0L
    private var bluetoothAddress: String? = null
    private var bluetoothSelectedAddress: String? = null
    private var permitRediscovery = false
    private var autoReconnect = true
    private var reconnectOnDiscovery = false
    private var attemptedAddresses = emptySet<LanAddress>()

    private data class Session(
        val id: Long,
        val http: LanHttp,
        val route: LanRoute,
        val token: String,
        val pin: String,
        val ends: Long,
        var grants: LanGrants,
        var input: LanInput?,
    )

    private val inactiveInput = LanInput(0, mouse = false, keyboard = false)
    val input: RemoteInput get() = session?.input ?: inactiveInput
    val inputQueueSize get() = session?.input?.queued ?: 0

    private inline fun update(change: (LanState) -> LanState) { mutable.value = change(mutable.value) }

    fun missingLanPermission(): String? {
        val permission = when {
            Build.VERSION.SDK_INT >= 37 && app.applicationInfo.targetSdkVersion >= 37 -> LAN_PERMISSION
            Build.VERSION.SDK_INT == 36 && android16LanDenied -> ANDROID_16_LAN_PERMISSION
            else -> return null
        }
        return permission.takeUnless { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun noteSocketAccessDenied(): Boolean {
        if (Build.VERSION.SDK_INT == 36) android16LanDenied = true
        if (missingLanPermission() == null) return false
        update { it.copy(permission = false) }
        return true
    }

    fun setForeground(value: Boolean) {
        foreground = value
        val permission = missingLanPermission() == null
        val permissionRestored = permission && !state.value.permission
        update { it.copy(permission = permission) }
        if (!value || !permission || !state.value.tlsSupported) {
            routeJob?.cancel()
            routeJob = null
            replaceRoutes(emptyList())
            return
        }
        if (permissionRestored && routeJob != null) restartDiscovery()
        if (routeJob == null) routeJob = scope.launch {
            try {
                lanRoutes(app).collect { replaceRoutes(it) }
            } catch (error: CancellationException) {
                throw error
            } catch (failure: Exception) {
                routeJob = null
                update { it.copy(discoveryIssue = if (failure is SecurityException) "discovery_permission" else "discovery_network") }
            }
        }
    }

    fun setPicker(value: Boolean, reconnect: Boolean = false) {
        reconnectOnDiscovery = reconnect
        if (picker == value) {
            if (reconnect) restoreSession()
        } else {
            picker = value
            restartDiscovery()
        }
    }

    fun refreshDiscovery() {
        if (routeJob == null) setForeground(foreground)
        restartDiscovery()
    }

    fun setWindow(value: Boolean) {
        window = value
        updateInput()
    }

    fun setControls(value: Boolean) {
        if (controls == value) return
        controls = value
        updateInput()
    }

    fun observeBluetooth(address: String?) {
        bluetoothAddress = address
        if (!state.value.wifiSelected && session != null && !associationMatches(session!!.pin)) disconnect()
    }

    fun selectBluetooth(address: String?) {
        bluetoothSelectedAddress = address
        val pin = session?.pin ?: intentPin
        val keep = address != null && pin != null &&
            state.value.trusted.firstOrNull { it.peer.pin == pin }?.bluetoothAddress == address
        update { it.copy(wifiSelected = false) }
        updateInput()
        if (!keep) disconnect()
    }

    private fun selectWifi() {
        if (!state.value.wifiSelected) suspendBluetooth()
        bluetoothSelectedAddress = null
        update { it.copy(wifiSelected = true) }
    }

    fun canShareWithBluetooth(pin: String): Boolean =
        bluetoothAddress != null && state.value.trusted.firstOrNull { it.peer.pin == pin }?.bluetoothAddress == bluetoothAddress

    private fun associationMatches(pin: String): Boolean {
        val address = bluetoothAddress ?: bluetoothSelectedAddress ?: return false
        return state.value.trusted.firstOrNull { it.peer.pin == pin }?.bluetoothAddress == address
    }

    private fun replaceRoutes(value: List<LanRoute>) {
        if (routes == value && value.isNotEmpty()) return
        val previous = routes
        routes = value
        attemptedAddresses = emptySet()
        update { it.copy(reachable = value.isNotEmpty(), discoveryIssue = null) }
        if (attempt != null && (!foreground || !value.containsAll(previous))) {
            stopAttempt()
            permitRediscovery = intentPin != null
            update { it.copy(error = "network_changed") }
        }
        val current = session
        if (current != null && (current.route !in value || !foreground)) {
            dropSession(revoke = true)
            permitRediscovery = intentPin != null
            update { it.copy(error = "network_changed") }
        }
        restartDiscovery()
    }

    private fun restartDiscovery() {
        val previous = discoveryJob
        previous?.cancel()
        discoveryJob = null
        update { it.copy(scanning = false, discoveryReady = false, nearby = emptyList()) }
        if (!foreground || !(picker || permitRediscovery) || routes.isEmpty()) return
        val candidates = routes.distinctBy { it.interfaceName }
        update { it.copy(scanning = true, discoveryIssue = null) }
        discoveryJob = scope.launch {
            previous?.join()
            val owner = coroutineContext[Job]
            val observations = mutableMapOf<LanRoute, List<LanObservation>>()
            val ready = mutableSetOf<LanRoute>()
            val failures = linkedMapOf<LanRoute, String>()
            fun publish() {
                if (discoveryJob !== owner) return
                val peers = observations.values.flatten().groupBy { it.pin }.values.map { group ->
                    val latest = group.maxBy { it.expiresAt }
                    LanPeer(latest.pin, latest.name, group.map { it.address }.distinct(), latest.capabilities)
                }.sortedBy { it.name }
                val issue = failures.values.firstOrNull().takeIf { ready.isEmpty() }
                val permissionMissing = peers.isEmpty() && failures.size == candidates.size &&
                    "discovery_socket_denied" in failures.values && noteSocketAccessDenied()
                update { it.copy(
                    nearby = peers,
                    scanning = ready.isEmpty() && failures.size < candidates.size,
                    discoveryReady = ready.isNotEmpty(),
                    discoveryIssue = if (permissionMissing) "discovery_permission" else issue,
                ) }
                restoreSession()
            }
            suspend fun listen() = coroutineScope {
                candidates.forEach { route ->
                    launch {
                        try {
                            discoverLan(app, route,
                                ready = { withContext(Dispatchers.Main) { ready.add(route); publish() } },
                                result = { items -> withContext(Dispatchers.Main) { observations[route] = items; publish() } },
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            ready.remove(route)
                            observations.remove(route)
                            failures[route] = (failure as? LanFailure)?.code ?: "discovery_interface"
                            publish()
                        }
                    }
                }
            }
            try {
                discoveryLock.withLock {
                    if (picker) listen() else withTimeoutOrNull(45_000L) { listen() }
                }
            } finally {
                if (discoveryJob === owner) update { it.copy(scanning = false) }
            }
        }
    }

    fun pair(peer: LanPeer, alias: String, permissions: LanGrants, invitation: String? = null) {
        if (state.value.pairing != null) return
        if (missingLanPermission() != null) {
            update { it.copy(permission = false, error = "pair_permission_required") }
            return
        }
        autoReconnect = false
        val normalized = validClientAlias(alias)
        if (normalized == null || !permissions.any) {
            update { it.copy(error = "invalid_pairing") }
            return
        }
        if (peer.pin in state.value.trusted.map { it.peer.pin }) {
            connect(peer.pin, advertised = peer.addresses)
            return
        }
        stopAttempt()
        intentPin = session?.pin
        permitRediscovery = false
        val discovered = state.value.nearby.firstOrNull { it.pin == peer.pin }
        val addresses = if (invitation == null) (discovered?.addresses.orEmpty() + peer.addresses).distinct()
            else peer.addresses
        val candidates = reachableCandidates(addresses)
        if (candidates.isEmpty()) {
            update { it.copy(error = "pair_no_route") }
            return
        }
        update { it.copy(error = null, pairing = PairCheck(peer.pin, peer.name, permissions)) }
        attempt = scope.launch {
            val owner = coroutineContext[Job]
            var requestStarted = false
            var requestAccepted = false
            val verified = try {
                val identity = identity()
                val (http, nonce) = pairChallenge(candidates, peer.pin, identity)
                try {
                    val transcript = "kokremote-v1\npair\n${peer.pin}\n$nonce\n${identity.publicKey}\n$normalized\n${permissions.flags}\n${invitation.orEmpty()}"
                    val proof = JSONObject().put("nonce", nonce).put("signature", sign(identity, transcript))
                        .put("alias", normalized).put("permissions", permissions.json())
                    if (invitation != null) proof.put("invite", invitation)
                    val code = fingerprint("kokremote-verify-v1\n${peer.pin}\n$nonce\n${identity.publicKey}"
                        .toByteArray(Charsets.UTF_8)).take(32)
                    requestStarted = true
                    val pending = http.json("/v1/pair", "POST", body = proof, expected = setOf(202)).json()
                    val token = requireToken(pending, "pairing_token")
                    if (pending.getInt("expires_in") != 120) throw LanFailure("invalid_response")
                    requestAccepted = true
                    update { it.copy(pairing = it.pairing?.copy(code = code)) }
                    val expires = SystemClock.elapsedRealtime() + 120_000
                    while (SystemClock.elapsedRealtime() < expires) {
                        val pairing = state.value.pairing ?: throw CancellationException()
                        if (pairing.approved && pairing.compared) break
                        delay(1_000)
                        if (pairing.approved) continue
                        val reply = http.json("/v1/pair/result", token = token, expected = setOf(200, 202))
                        when (reply.status to reply.json().getString("status")) {
                            200 to "approved" -> update { it.copy(pairing = it.pairing?.copy(approved = true)) }
                            200 to "rejected" -> throw LanFailure("pairing_rejected")
                            202 to "pending" -> Unit
                            else -> throw LanFailure("invalid_response")
                        }
                    }
                    if (SystemClock.elapsedRealtime() >= expires) throw LanFailure("pairing_expired")
                    val desktop = TrustedDesktop(peer)
                    save(desktop)
                    desktop
                } finally {
                    http.close()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val reason = when {
                    error is LanChallengeIo -> challengeFailureCode(error)
                    error is LanFailure && !requestStarted && error.status == 403 -> "pair_subnet_rejected"
                    error is LanFailure || isCertificateError(error) -> code(error)
                    error is IOException && requestAccepted -> "pair_approval_interrupted"
                    error is IOException && requestStarted -> "pair_submission_uncertain"
                    error is SocketTimeoutException -> "pair_connect_timeout"
                    error is NoRouteToHostException -> "pair_no_route"
                    error is ConnectException -> "pair_connect_failed"
                    error is IOException -> "pair_connection_interrupted"
                    else -> "invalid_response"
                }
                val missingPermission = when {
                    reason == "pair_socket_permission" || reason == "pair_socket_setup_denied" -> noteSocketAccessDenied()
                    !requestStarted && missingLanPermission() != null -> true
                    else -> false
                }
                if (missingPermission) {
                    update { it.copy(permission = false, error = "pair_permission_required") }
                } else {
                    update { it.copy(error = reason) }
                }
                null
            } finally {
                if (attempt === owner) {
                    attempt = null
                    update { it.copy(pairing = null) }
                }
            }
            if (verified != null) connect(verified.peer.pin)
        }
    }

    fun confirmComparison() {
        val current = state.value.pairing ?: return
        if (current.code != null) update { it.copy(pairing = current.copy(compared = true)) }
    }

    fun cancelPair() {
        stopAttempt()
        intentPin = session?.pin
        permitRediscovery = false
    }

    fun connect(pin: String, wifiInput: Boolean = true, advertised: List<LanAddress> = emptyList()) {
        val saved = state.value.trusted.firstOrNull { it.peer.pin == pin } ?: return
        if (!wifiInput && !canShareWithBluetooth(pin)) return
        if (state.value.connecting != null && intentPin == pin) return
        if (wifiInput) selectWifi() else update { it.copy(wifiSelected = false) }
        if (session?.pin == pin && state.value.connecting == null) {
            updateInput()
            return
        }
        autoReconnect = false
        attemptedAddresses = emptySet()
        intentPin = pin
        permitRediscovery = false
        connectSaved(saved, advertised)
    }

    fun reconnectControl() {
        val pin = session?.pin ?: intentPin ?: return
        val saved = state.value.trusted.firstOrNull { it.peer.pin == pin } ?: return
        connectSaved(saved)
    }

    private fun restoreSession() {
        if (!foreground || attempt != null || session != null) return
        val snapshot = state.value
        val pin = intentPin
        val saved = if (permitRediscovery && pin != null) {
            snapshot.trusted.firstOrNull { it.peer.pin == pin }
        } else if (autoReconnect && reconnectOnDiscovery && bluetoothAddress == null && bluetoothSelectedAddress == null) {
            snapshot.trusted.filter { device -> snapshot.nearby.any { it.pin == device.peer.pin } }
                .maxByOrNull { it.lastConnected }
        } else null
        if (saved == null) return
        val fresh = snapshot.nearby.firstOrNull { it.pin == saved.peer.pin } ?: return
        val available = fresh.addresses.filter { address ->
            address !in attemptedAddresses && routes.any { it.reaches(address.ip) }
        }
        if (available.isEmpty()) return
        if (!permitRediscovery) {
            connect(saved.peer.pin, advertised = available)
        } else {
            permitRediscovery = false
            connectSaved(saved, available)
        }
        if (!picker) restartDiscovery()
    }

    private fun candidates(saved: TrustedDesktop): List<LanAddress> =
        (state.value.nearby.firstOrNull { it.pin == saved.peer.pin }?.addresses.orEmpty() +
            listOfNotNull(saved.lastAddress) + saved.peer.addresses).distinct().take(8)

    private fun reachableCandidates(addresses: List<LanAddress>): List<Pair<LanRoute, LanAddress>> =
        addresses.flatMap { address -> routes.filter { it.reaches(address.ip) }.map { it to address } }.take(8)

    private fun connectSaved(saved: TrustedDesktop, advertised: List<LanAddress> = emptyList()) {
        if (!foreground) return
        stopAttempt()
        dropSession(revoke = true)
        val pin = saved.peer.pin
        val knownAddresses = (advertised + candidates(saved)).distinct().take(8)
        val candidates = reachableCandidates(knownAddresses)
        if (candidates.isEmpty()) {
            permitRediscovery = true
            update { it.copy(error = "network_unavailable") }
            restartDiscovery()
            return
        }
        update { it.copy(connecting = saved.name, connectingPin = pin, error = null) }
        attempt = scope.launch {
            val owner = coroutineContext[Job]
            try {
                val identity = identity()
                var failure: Exception = LanFailure("network_unavailable")
                for ((route, address) in candidates) {
                    attemptedAddresses = attemptedAddresses + address
                    try {
                        authenticate(route, address, saved, identity, knownAddresses)
                        return@launch
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        if (error is LanFailure && error.code in setOf("untrusted_device", "rate_limited")) throw error
                        if (isCertificateError(error) || !isCertificateError(failure)) failure = error
                    }
                }
                throw failure
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val code = code(error)
                if (code == "untrusted_device") {
                    intentPin = null
                    remove(pin)
                }
                if (code in setOf("network_error", "network_unavailable")) permitRediscovery = true
                update { it.copy(error = code) }
            } finally {
                if (attempt === owner) {
                    attempt = null
                    update { it.copy(connecting = null, connectingPin = null) }
                    if (permitRediscovery && foreground) {
                        if (picker) restoreSession() else restartDiscovery()
                    }
                }
            }
        }
    }

    private suspend fun authenticate(
        route: LanRoute, address: LanAddress, saved: TrustedDesktop, identity: LanIdentity, knownAddresses: List<LanAddress>,
    ) {
        val pin = saved.peer.pin
        val http = newHttp(route, address, pin)
        try {
            val nonce = challenge(http, identity, "session")
            val proof = sign(identity, "kokremote-v1\nsession\n$pin\n$nonce\n${identity.publicKey}")
            val response = http.json("/v1/session", "POST", body = JSONObject().put("nonce", nonce).put("signature", proof),
                expected = setOf(201)).json()
            val token = requireToken(response, "session_token")
            if (response.getInt("expires_in") != 1800) throw LanFailure("invalid_response")
            val grants = LanGrants.parse(response.getJSONObject("permissions"))
            val trusted = saved.copy(
                peer = saved.peer.copy(addresses = knownAddresses),
                lastAddress = address,
                lastConnected = System.currentTimeMillis(),
            )
            save(trusted)
            val id = ++nextConnection
            val current = Session(id, http, route, token, pin, SystemClock.elapsedRealtime() + 1_800_000,
                grants, if (grants.input) LanInput(id, "mouse" in trusted.peer.capabilities, "keyboard" in trusted.peer.capabilities) else null)
            session = current
            update { it.copy(connection = LanConnection(id, trusted, address, grants)) }
            updateInput()
            startHeartbeat(current)
        } finally {
            if (session?.http !== http) http.close()
        }
    }

    private suspend fun challenge(http: LanHttp, identity: LanIdentity, purpose: String): String {
        val reply = http.json("/v1/challenge", "POST",
            body = JSONObject().put("public_key", identity.publicKey).put("purpose", purpose),
            traceChallenge = purpose == "pair",
        ).json()
        if (reply.getInt("expires_in") != 60) throw LanFailure("invalid_response")
        return requireToken(reply, "nonce")
    }

    private suspend fun pairChallenge(
        candidates: List<Pair<LanRoute, LanAddress>>, pin: String, identity: LanIdentity,
    ): Pair<LanHttp, String> {
        var failure: Exception = LanFailure("network_unavailable")
        for ((route, address) in candidates) {
            var retried = false
            while (true) {
                val http = newHttp(route, address, pin)
                try {
                    return http to challenge(http, identity, "pair")
                } catch (error: CancellationException) {
                    http.close()
                    throw error
                } catch (error: Exception) {
                    http.close()
                    if (error is LanFailure && error.code == "rate_limited") throw error
                    if (isCertificateError(error) || !isCertificateError(failure)) failure = error
                    if (retried || error !is LanChallengeIo || error.phase != LanChallengePhase.Http ||
                        (error.failure !is EOFException && error.failure !is SocketException)) break
                    // A new challenge does not submit a proof or consume the invitation.
                    retried = true
                }
            }
        }
        throw failure
    }

    private fun requireToken(value: JSONObject, field: String): String =
        value.getString(field).takeIf(::isLanToken) ?: throw LanFailure("invalid_response")

    private suspend fun identity(): LanIdentity = withContext(Dispatchers.IO) {
        try { identities.load() } catch (_: GeneralSecurityException) { throw LanFailure("identity_unavailable") }
        catch (_: ProviderException) { throw LanFailure("identity_unavailable") }
        catch (_: IllegalStateException) { throw LanFailure("identity_unavailable") }
    }

    private suspend fun sign(identity: LanIdentity, value: String): String = withContext(Dispatchers.IO) {
        try { identity.sign(value) } catch (_: GeneralSecurityException) { throw LanFailure("identity_unavailable") }
        catch (_: ProviderException) { throw LanFailure("identity_unavailable") }
    }

    private fun newHttp(route: LanRoute, address: LanAddress, pin: String): LanHttp =
        try { LanHttp(route, connectivity, address, pin) } catch (_: GeneralSecurityException) { throw LanFailure("tls_unavailable") }

    private fun startHeartbeat(current: Session) {
        heartbeat = scope.launch {
            try {
                while (session === current) {
                    val remaining = current.ends - SystemClock.elapsedRealtime()
                    if (remaining <= 0) throw LanFailure("invalid_session")
                    delay(minOf(15_000L, remaining))
                    if (SystemClock.elapsedRealtime() >= current.ends) throw LanFailure("invalid_session")
                    val response = current.http.json("/v1/session", token = current.token).json()
                    val grants = LanGrants.parse(response.getJSONObject("permissions"))
                    if (grants != current.grants) {
                        if (current.grants.input && !grants.input) {
                            current.input?.close(KeyboardSubmission.Failed)
                            current.input = null
                            inputJob?.cancel()
                            inputJob = null
                        } else if (!current.grants.input && grants.input) {
                            reconnectControl()
                            return@launch
                        }
                        current.grants = grants
                        update { it.copy(connection = it.connection?.copy(grants = grants)) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (session === current) failSession(error)
            }
        }
    }

    private fun updateInput() {
        val current = session ?: return
        val input = current.input ?: return
        val enabled = window && controls && state.value.wifiSelected && current.grants.input
        if (enabled && input.lastAccepted != 0L &&
            SystemClock.elapsedRealtime() - input.lastAccepted >= 3_350 && !input.controlling) {
            reconnectControl()
            return
        }
        input.setActive(enabled)
        if (enabled && inputJob == null) {
            inputJob = scope.launch {
                try {
                    input.run(current.http, current.token)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (session === current) failSession(error, input = true)
                }
            }
        }
    }

    private fun failSession(error: Exception, input: Boolean = false) {
        val reason = code(error)
        dropSession(revoke = true, failed = true)
        update { it.copy(error = if (input && reason == "network_error") "input_interrupted" else reason) }
        if (reason == "network_error" && intentPin != null) {
            attemptedAddresses = emptySet()
            permitRediscovery = true
            restartDiscovery()
        }
    }

    fun disconnect() {
        autoReconnect = false
        intentPin = null
        permitRediscovery = false
        stopAttempt()
        dropSession(revoke = true)
        update { it.copy(error = null) }
        if (!picker) restartDiscovery()
    }

    private fun stopAttempt() {
        attempt?.cancel()
        attempt = null
        update { it.copy(pairing = null, connecting = null, connectingPin = null) }
    }

    private fun dropSession(revoke: Boolean, failed: Boolean = false) {
        val ended = session
        session = null
        ended?.input?.close(if (failed) KeyboardSubmission.Failed else KeyboardSubmission.Cancelled)
        inputJob?.cancel()
        heartbeat?.cancel()
        heartbeat = null
        inputJob = null
        update { it.copy(connection = null) }
        mutableStreamDiagnostics.value = null
        if (ended != null) {
            // Enter cleanup before close() can cancel the controller scope.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                ended.http.close(revokeToken = ended.token.takeIf { revoke })
            }
        }
    }

    fun forget(pin: String) {
        if (session?.pin == pin || intentPin == pin) disconnect()
        remove(pin)
    }

    fun rename(pin: String, alias: String) {
        val device = state.value.trusted.firstOrNull { it.peer.pin == pin } ?: return
        val name = if (alias.isBlank()) "" else validClientAlias(alias) ?: return
        save(device.copy(alias = name))
    }

    fun associate(pin: String, address: String?) {
        val device = state.value.trusted.firstOrNull { it.peer.pin == pin } ?: return
        save(device.copy(bluetoothAddress = address))
        if (session?.pin == pin && !state.value.wifiSelected && !associationMatches(pin)) disconnect()
    }

    private fun save(device: TrustedDesktop) {
        val saved = state.value.trusted.filterNot { it.peer.pin == device.peer.pin } + device
        trust.save(saved)
        update {
            val active = it.connection?.let { conn ->
                if (conn.device.peer.pin == device.peer.pin) conn.copy(device = device) else conn
            }
            it.copy(trusted = saved, connection = active)
        }
    }

    private fun remove(pin: String) {
        val saved = state.value.trusted.filterNot { it.peer.pin == pin }
        trust.save(saved)
        update { it.copy(trusted = saved) }
    }

    fun clearError() { update { it.copy(error = null) } }

    suspend fun monitors(id: Long): List<LanMonitor> {
        val current = viewSession(id)
        val array = current.http.json("/v1/monitors", token = current.token).array()
        return (0 until array.length()).map { index ->
            val data = array.getJSONObject(index)
            LanMonitor(data.getString("id"), data.getInt("x"), data.getInt("y"), data.getInt("width"), data.getInt("height"))
        }
    }

    suspend fun frames(id: Long, reader: LanFrames, monitor: LanMonitor?, profile: LanProfile) = coroutineScope {
        val current = viewSession(id)
        val diagnostics = launch {
            reader.status.collect { if (session === current && it.receivedFps > 0f) mutableStreamDiagnostics.value = it }
        }
        try {
            reader.read(current.http, current.token, monitor, profile)
        } finally {
            diagnostics.cancel()
        }
    }

    suspend fun stats(id: Long): JSONObject {
        val current = viewSession(id)
        return current.http.json("/v1/stats", token = current.token).json()
    }

    private fun viewSession(id: Long): Session {
        val current = session?.takeIf { it.id == id && foreground } ?: throw LanFailure("invalid_session")
        if (!current.grants.view || !state.value.wifiSelected && !associationMatches(current.pin)) {
            throw LanFailure("view_not_allowed")
        }
        return current
    }

    fun close() {
        dropSession(revoke = false)
        scope.cancel()
    }
}

internal fun code(error: Exception): String = when {
    error is LanFailure -> error.code
    isCertificateError(error) -> "identity_mismatch"
    error is org.json.JSONException -> "invalid_response"
    else -> "network_error"
}

private fun challengeFailureCode(error: LanChallengeIo): String {
    val causes = generateSequence<Throwable>(error.failure) { it.cause }.take(12).toList()
    val errno = causes.filterIsInstance<ErrnoException>().firstOrNull()?.errno
    return when {
        isCertificateError(error) -> "identity_mismatch"
        errno == OsConstants.EACCES || errno == OsConstants.EPERM ->
            if (error.phase == LanChallengePhase.Socket) "pair_socket_setup_denied" else "pair_socket_permission"
        causes.any { it is NoRouteToHostException } ||
            errno == OsConstants.ENETUNREACH || errno == OsConstants.EHOSTUNREACH -> "pair_no_route"
        error.phase == LanChallengePhase.Socket -> "pair_socket_setup"
        error.phase == LanChallengePhase.Tls -> "pair_tls_interrupted"
        error.phase == LanChallengePhase.Http -> "pair_challenge_interrupted"
        error.failure is SocketTimeoutException || errno == OsConstants.ETIMEDOUT -> "pair_connect_timeout"
        else -> "pair_connect_failed"
    }
}

private fun isCertificateError(error: Exception): Boolean {
    if (error !is LanChallengeIo) return error is SSLHandshakeException || error is SSLPeerUnverifiedException
    return generateSequence<Throwable>(error.failure) { it.cause }.take(12)
        .any { it is CertificateException || it is SSLPeerUnverifiedException }
}
