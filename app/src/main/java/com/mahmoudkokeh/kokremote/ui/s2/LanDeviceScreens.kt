package com.mahmoudkokeh.kokremote.ui.s2

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.hid.SavedHost
import com.mahmoudkokeh.kokremote.lan.*
import com.mahmoudkokeh.kokremote.ui.theme.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

@Composable
internal fun LanText(text: String, supporting: Boolean = false, color: Color = KokTheme.colors.primaryText) {
    Text(kokText(text), color = color, style = if (supporting) KokTypography.secondaryBody else KokTypography.body)
}

@Composable
internal fun LanActiveCard(
    state: LanState, combined: Boolean, details: (String) -> Unit, disconnect: () -> Unit,
) {
    val connection = state.connection
    Surface(Modifier.fillMaxWidth().heightIn(min = 100.dp), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LanTile(KokIcons.wifi)
            Column(Modifier.weight(1f)) {
                Text(kokText(connection?.device?.name ?: state.connecting.orEmpty()),
                    style = KokTypography.body.copy(fontWeight = FontWeight.SemiBold))
                LanText(stringResource(when {
                    connection == null -> R.string.lan_wifi_connecting
                    combined -> R.string.lan_combined
                    else -> R.string.lan_wifi_connected
                }), supporting = true, color = if (connection == null) KokTheme.colors.secondaryText else KokTheme.colors.success.foreground)
                if (connection != null) LanText(stringResource(grantsLabel(connection.grants)), supporting = true)
            }
            DeviceActionsMenu(connection?.let { { details(it.device.peer.pin) } }, disconnect)
        }
    }
}

@Composable
internal fun LanNearby(state: LanState, requestPermission: () -> Unit, refresh: () -> Unit, select: (LanPeer) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(kokText(stringResource(R.string.lan_nearby)), Modifier.weight(1f), style = KokTypography.sectionTitle)
            if (state.scanning) CircularProgressIndicator(Modifier.size(18.dp), color = KokTheme.colors.accent, strokeWidth = 2.dp)
            else if (state.tlsSupported && state.permission) KokIconButton(KokIcons.refresh, stringResource(R.string.lan_retry), refresh)
        }
        val devices = state.nearby.filter { peer -> state.trusted.none { it.peer.pin == peer.pin } }
        when {
            !state.tlsSupported -> LanText(stringResource(R.string.lan_tls_unavailable), supporting = true)
            !state.permission -> {
                LanText(stringResource(R.string.lan_discovery_permission), true)
                LanButton(R.string.lan_allow, requestPermission, KokButtonStyle.Outlined)
            }
            state.discoveryIssue != null -> LanText(stringResource(lanError(state.discoveryIssue)), true)
            !state.reachable -> LanText(stringResource(R.string.lan_discovery_interface), true)
            devices.isEmpty() && state.nearby.isEmpty() -> LanText(stringResource(
                if (state.discoveryReady) R.string.lan_no_nearby else R.string.lan_searching), true)
        }
        devices.forEach { peer ->
            LanRow(peer.name, stringResource(R.string.lan_windows_wifi)) { select(peer) }
        }
    }
}

@Composable
internal fun LanTrustedRows(state: LanState, select: (String) -> Unit, details: (String) -> Unit) {
    state.trusted.sortedByDescending { it.lastConnected }
        .filter { it.peer.pin != (state.connection?.device?.peer?.pin ?: state.connectingPin) }.forEach { device ->
            LanRow(device.name, stringResource(R.string.lan_trusted_wifi), { details(device.peer.pin) }) {
                select(device.peer.pin)
            }
        }
}

@Composable
private fun LanRow(name: String, subtitle: String, details: (() -> Unit)? = null, select: () -> Unit) {
    Surface(select, Modifier.fillMaxWidth().heightIn(min = 76.dp), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.card) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LanTile(KokIcons.wifi)
            Column(Modifier.weight(1f)) {
                Text(kokText(name), style = KokTypography.body.copy(fontWeight = FontWeight.SemiBold))
                LanText(subtitle, true, KokTheme.colors.secondaryText)
            }
            if (details != null) DeviceActionsMenu(details)
            else KokIcon(R.drawable.ic_huge_arrow_right01, null, tint = KokTheme.colors.secondaryText)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanPairingScreen(
    status: PairCheck?, error: String?, compare: () -> Unit, cancel: () -> Unit, connecting: Boolean = false,
    targetName: String? = null, retry: (() -> Unit)? = null, allowNetwork: (() -> Unit)? = null,
) = LanPage(R.string.lan_secure_pairing, cancel) {
    AnimatedContent(targetState = status?.code != null, label = "verificationCode") { hasCode ->
        Column(verticalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
                LanTile(KokIcons.computer)
                val name = status?.name ?: targetName
                if (name != null) {
                    Column(Modifier.weight(1f)) {
                        Text(kokText(name), style = KokTypography.sectionTitle)
                        if (status != null) LanText(stringResource(grantsLabel(status.permissions)), true, KokTheme.colors.secondaryText)
                    }
                }
            }
            val value = status?.code
            if (hasCode && status != null && value != null) {
                LanText(stringResource(R.string.lan_compare_instruction))
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = KokTheme.colors.elevatedSurface) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        FlowRow(Modifier.padding(KokSpacing.large), horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium),
                            verticalArrangement = Arrangement.spacedBy(KokSpacing.small)) {
                            value.chunked(4).forEach { group ->
                                Text(group, style = KokTypography.technicalLabel.copy(fontSize = 16.sp, lineHeight = 24.sp))
                            }
                        }
                    }
                }
                LanText(stringResource(if (status.approved) R.string.lan_desktop_approved else R.string.lan_waiting_approval), true)
                if (!status.compared) LanButton(R.string.lan_codes_match, compare)
                else LanText(stringResource(R.string.lan_code_compared), true)
            } else if (status != null) {
                LanText(stringResource(R.string.lan_requesting_pair), true)
            } else if (connecting) {
                LanText(stringResource(R.string.lan_wifi_connecting), true)
            }
            if (error != null) LanText(stringResource(lanError(error)), color = KokTheme.colors.error.foreground)
            else if (status == null && !connecting) LanText(stringResource(R.string.disconnected), true)
        }
    }
    if (allowNetwork != null) {
        if (Build.VERSION.SDK_INT == 36) LanText(stringResource(R.string.lan_android16_settings_hint), supporting = true)
        LanButton(R.string.lan_allow, allowNetwork)
    }
    if (retry != null) LanButton(R.string.lan_retry, retry)
    LanButton(if (status == null && !connecting) R.string.devices else R.string.s3_cancel, cancel, KokButtonStyle.Outlined)
}

@Composable
internal fun LanManualScreen(
    error: String?, back: () -> Unit, pair: (LanPeer) -> Unit,
) = LanPage(R.string.lan_manual, back) {
    var authority by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    LanText(stringResource(R.string.lan_manual_hint))
    LanField(authority, { authority = it.take(64); invalid = false }, R.string.lan_address)
    LanField(pin, { pin = it.take(64); invalid = false }, R.string.lan_fingerprint)
    val notice = if (invalid) R.string.lan_invalid_manual else error?.let(::lanError)
    notice?.let { LanText(stringResource(it), color = KokTheme.colors.error.foreground) }
    LanButton(R.string.connect_device, {
        val address = LanAddress.parse(authority.trim())
        val fingerprint = pin.trim()
        if (address == null || !lanPinPattern.matches(fingerprint)) {
            invalid = true
        } else pair(LanPeer(fingerprint, address.authority, listOf(address)))
    })
}

@Composable
internal fun LanConnectionOptions(
    alias: String, grants: LanGrants, save: (String, LanGrants) -> Unit, close: () -> Unit,
) {
    var name by remember { mutableStateOf(alias) }
    var view by remember { mutableStateOf(grants.view) }
    var input by remember { mutableStateOf(grants.input) }
    LanText(stringResource(R.string.lan_connection_options))
    LanField(name, { name = it.take(96) }, R.string.lan_phone_alias)
    LanPermissionOption(R.string.lan_view, view) { view = it }
    LanPermissionOption(R.string.lan_input, input) { input = it }
    LanButton(R.string.lan_save_connection_options, {
        validClientAlias(name)?.let { save(it, LanGrants(view, input)); close() }
    }, enabled = validClientAlias(name) != null && (view || input))
}

internal suspend fun readInvitation(context: android.content.Context, uri: Uri): LanInvitation? {
    val bitmap = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth !in 1..32768 || options.outHeight !in 1..32768) return@withContext null
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / sample > 2048) sample *= 2
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } ?: return null
    return readInvitation(bitmap)
}

private suspend fun readInvitation(bitmap: Bitmap): LanInvitation? =
    suspendCancellableCoroutine { continuation ->
        val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
        try {
            scanner.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { result ->
                try {
                    if (continuation.isActive) continuation.resume(
                        if (result.isSuccessful) result.result.mapNotNull { hit ->
                            hit.rawValue?.let { LanInvitation.parse(it) }
                        }.distinct().singleOrNull()
                        else null,
                    )
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                } finally {
                    scanner.close()
                }
            }
        } catch (error: Exception) {
            scanner.close()
            continuation.resumeWithException(error)
        }
    }

@Composable
private fun LanPermissionOption(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, change)
        LanText(stringResource(label))
    }
}

@Composable
internal fun LanDetailsScreen(
    device: TrustedDesktop, connected: Boolean, connecting: Boolean, canShare: Boolean, bluetooth: List<SavedHost>,
    error: String?, back: () -> Unit, connect: (Boolean) -> Unit, disconnect: () -> Unit,
    associate: (String?) -> Unit, rename: (String) -> Unit, forget: () -> Unit,
) = LanPage(R.string.s3_details, back) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KokSpacing.medium)) {
        LanTile(KokIcons.computer)
        Column(Modifier.weight(1f)) {
            Text(kokText(device.name), style = KokTypography.sectionTitle)
            LanText(stringResource(R.string.lan_trusted_wifi), supporting = true)
        }
    }
    val latest = device.lastAddress ?: device.peer.addresses.firstOrNull()
    if (latest != null) LanText(latest.authority, true)
    Text(device.peer.pin.chunked(8).joinToString(" "), style = KokTypography.technicalLabel)
    if (error != null) LanText(stringResource(lanError(error)), color = KokTheme.colors.error.foreground)
    LanButton(R.string.lan_use_wifi_input, { connect(true) }, enabled = !connecting)
    if (canShare) LanButton(R.string.lan_view_with_bluetooth, { connect(false) }, KokButtonStyle.Outlined, enabled = !connecting)
    if (connected || connecting) LanButton(R.string.s3_disconnect, disconnect, KokButtonStyle.Outlined)

    var alias by remember(device.peer.pin, device.alias) { mutableStateOf(device.alias) }
    LanField(alias, { alias = it.take(96) }, R.string.lan_local_alias)
    LanButton(R.string.lan_save_alias, { rename(alias) }, KokButtonStyle.Outlined,
        enabled = alias != device.alias && (alias.isBlank() || validClientAlias(alias) != null))
    var showAssociation by remember { mutableStateOf(false) }
    val associated = bluetooth.firstOrNull { it.address == device.bluetoothAddress }
    if (associated != null) LanText(stringResource(R.string.lan_associated, associated.alias.ifBlank { associated.name }), true)
    Box {
        LanButton(R.string.lan_associate, { showAssociation = true }, KokButtonStyle.Outlined, enabled = bluetooth.isNotEmpty())
        DropdownMenu(showAssociation, { showAssociation = false }) {
            bluetooth.forEach { host ->
                DropdownMenuItem({ LanText(host.alias.ifBlank { host.name } + " · " + host.address) }, {
                    showAssociation = false
                    associate(host.address)
                })
            }
        }
    }
    if (device.bluetoothAddress != null) LanButton(R.string.lan_remove_association, { associate(null) }, KokButtonStyle.Text)
    LanText(stringResource(R.string.lan_associate_hint), true, KokTheme.colors.secondaryText)
    var confirm by remember { mutableStateOf(false) }
    LanButton(R.string.lan_forget, { confirm = true }, KokButtonStyle.Text)
    if (confirm) PresentationConfirm(R.string.lan_forget, R.string.lan_forget_hint, R.string.lan_forget,
        onConfirm = forget, onDismiss = { confirm = false })
}

@Composable
internal fun LanDiagnostics(state: LanState, controller: LanController, back: () -> Unit) =
    LanPage(R.string.lan_diagnostics, back) {
        val active = state.connection
        var server by remember(active?.id) { mutableStateOf<Pair<Double?, Double?>?>(null) }
        var queue by remember(active?.id) { mutableIntStateOf(0) }
        var error by remember(active?.id) { mutableStateOf<String?>(null) }
        LaunchedEffect(active?.id, active?.grants) {
            if (active == null) return@LaunchedEffect
            while (true) {
                queue = controller.inputQueueSize
                if (active.grants.view) {
                    try {
                        val stats = controller.stats(active.id)
                        fun fps(mode: String) = stats.optJSONObject(mode)?.optDouble("published_fps")?.takeIf { it.isFinite() }
                        server = fps("cursor") to fps("monitor")
                        error = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        server = null
                        error = code(failure)
                    }
                }
                delay(3_000)
            }
        }
        LanText(stringResource(R.string.lan_version, 1))
        LanText(stringResource(when {
            !state.permission -> R.string.lan_discovery_permission
            state.discoveryIssue != null -> lanError(state.discoveryIssue)
            !state.reachable -> R.string.lan_discovery_interface
            state.discoveryReady -> R.string.lan_discovery_ready
            state.scanning -> R.string.lan_searching
            else -> R.string.lan_discovery_idle
        }))
        LanText(stringResource(if (active != null) R.string.lan_verified else R.string.disconnected))
        if (active != null) LanText(stringResource(grantsLabel(active.grants)))
        LanText(stringResource(R.string.lan_queue, queue))
        val stats = server
        if (stats != null) {
            stats.first?.let { LanText(stringResource(R.string.lan_server_cursor_fps, it)) }
            stats.second?.let { LanText(stringResource(R.string.lan_server_monitor_fps, it)) }
        }
        val stream = controller.streamDiagnostics.collectAsState().value
        if (stream != null) LanText(stringResource(R.string.lan_client_stream_stats, stream.receivedFps, stream.decodeMillis))
        (error ?: state.error)?.let { LanText(stringResource(lanError(it)), color = KokTheme.colors.error.foreground) }
    }

@Composable
internal fun LanPage(title: Int, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(KokTheme.colors.background).safeDrawingPadding()
        .imePadding().padding(horizontal = KokSpacing.large)) {
        KokTopBar(stringResource(title), back)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = KokSpacing.large),
            verticalArrangement = Arrangement.spacedBy(KokSpacing.medium), content = content)
    }
}

@Composable
internal fun LanButton(label: Int, action: () -> Unit, style: KokButtonStyle = KokButtonStyle.Primary, enabled: Boolean = true, icon: Int? = null) {
    KokButton(stringResource(label), action, Modifier.fillMaxWidth().heightIn(min = 48.dp), style,
        enabled = enabled, shape = KokShapes.large, icon = icon)
}

@Composable
private fun LanTile(icon: Int) {
    Box(Modifier.size(44.dp).background(KokTheme.colors.accent.copy(alpha = .1f), KokShapes.large),
        contentAlignment = Alignment.Center) { KokIcon(icon, null, tint = KokTheme.colors.accent) }
}

@Composable
internal fun LanField(value: String, change: (String) -> Unit, label: Int, secret: Boolean = false) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(), label = { LanText(stringResource(label)) },
        singleLine = true, shape = KokShapes.large, visualTransformation = if (secret) PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
        else KeyboardOptions.Default)
}

private fun grantsLabel(grants: LanGrants): Int = when {
    grants.view && grants.input -> R.string.lan_view_and_input
    grants.view -> R.string.lan_view_only
    grants.input -> R.string.lan_input_only
    else -> R.string.lan_no_grants
}

internal fun lanError(error: String?): Int = when (error) {
    "pair_socket_setup" -> R.string.lan_pair_socket_setup
    "pair_permission_required" -> R.string.lan_permission_rationale
    "discovery_socket_denied" -> R.string.lan_pair_socket_permission
    "pair_socket_setup_denied" -> R.string.lan_pair_socket_setup_denied
    "pair_socket_permission" -> R.string.lan_pair_socket_permission
    "pair_tls_interrupted" -> R.string.lan_pair_tls_interrupted
    "pair_challenge_interrupted" -> R.string.lan_pair_challenge_interrupted
    "pair_subnet_rejected" -> R.string.lan_pair_subnet_rejected
    "pair_no_route" -> R.string.lan_pair_no_route
    "pair_connect_timeout" -> R.string.lan_pair_connect_timeout
    "pair_connect_failed" -> R.string.lan_pair_connect_failed
    "pair_connection_interrupted" -> R.string.lan_pair_connection_interrupted
    "pair_submission_uncertain" -> R.string.lan_pair_submission_uncertain
    "pair_approval_interrupted" -> R.string.lan_pair_approval_interrupted
    "unavailable" -> R.string.lan_pair_desktop_unavailable
    "http_error", "invalid_response" -> R.string.lan_pair_unexpected_response
    "network_changed" -> R.string.lan_network_changed
    "network_unavailable", "network_error" -> R.string.lan_network_unavailable
    "discovery_network" -> R.string.lan_discovery_network
    "discovery_permission" -> R.string.lan_discovery_permission
    "discovery_lock" -> R.string.lan_discovery_lock
    "discovery_interface" -> R.string.lan_discovery_interface
    "discovery_join" -> R.string.lan_discovery_join
    "discovery_query", "discovery_io" -> R.string.lan_discovery_query
    "identity_mismatch" -> R.string.lan_identity_mismatch
    "identity_unavailable" -> R.string.lan_identity_unavailable
    "tls_unavailable" -> R.string.lan_tls_unavailable
    "pairing_expired", "invalid_challenge", "invalid_proof" -> R.string.lan_pairing_expired
    "pairing_rejected" -> R.string.lan_pairing_rejected
    "invalid_invitation" -> R.string.lan_invitation_unavailable
    "already_trusted" -> R.string.lan_already_trusted
    "already_pending" -> R.string.lan_already_pending
    "untrusted_device" -> R.string.lan_repair
    "rate_limited" -> R.string.lan_rate_limited
    "invalid_session" -> R.string.lan_session_ended
    "input_not_allowed" -> R.string.lan_input_denied
    "input_busy", "input_queue_full", "input_queue_stale" -> R.string.lan_input_busy
    "controller_busy" -> R.string.lan_controller_busy
    "sequence_mismatch" -> R.string.lan_input_sequence
    "input_lease_ended" -> R.string.lan_input_lease
    "input_unavailable", "invalid_batch", "invalid_event" -> R.string.lan_input_unavailable
    "input_interrupted" -> R.string.lan_input_interrupted
    "view_not_allowed" -> R.string.lan_view_denied
    "monitor_profile_in_use" -> R.string.lan_profile_in_use
    "viewer_slots" -> R.string.lan_viewer_slots
    "already_viewing" -> R.string.lan_already_viewing
    "unknown_monitor" -> R.string.lan_monitor_changed
    "monitors_unavailable", "unsupported_monitor_size" -> R.string.lan_no_monitors
    "stream_ended", "stream_interrupted" -> R.string.lan_stream_interrupted
    "invalid_stream", "invalid_frame", "invalid_profile" -> R.string.lan_stream_unavailable
    else -> R.string.lan_operation_failed
}

@Preview(widthDp = 360, heightDp = 760, showBackground = true)
@Composable
private fun LanPairingPreview() = KokTheme {
    LanPairingScreen(PairCheck("0".repeat(64), "Studio PC", LanGrants(true, true),
        "1234567890abcdef1234567890abcdef"), null, {}, {})
}
