package com.mahmoudkokeh.kokremote.ui.s2

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.TorchState
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.mahmoudkokeh.kokremote.R
import com.mahmoudkokeh.kokremote.lan.LanInvitation
import com.mahmoudkokeh.kokremote.lan.LanState
import com.mahmoudkokeh.kokremote.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LanQrScreen(
    state: LanState, pasteOnly: Boolean, back: () -> Unit, requestPermission: () -> Unit,
    submit: (LanInvitation) -> Unit,
) = LanPage(R.string.lan_qr, back) {
    val context = LocalContext.current
    var cameraAllowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val owner = LocalView.current.findViewTreeLifecycleOwner()
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraAllowed = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    var cameraAsked by rememberSaveable { mutableStateOf(false) }
    var cameraFailed by remember { mutableStateOf(false) }
    var paste by rememberSaveable { mutableStateOf(pasteOnly) }
    var link by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<LanInvitation?>(null) }
    var submitted by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun detected(invitation: LanInvitation?) {
        if (pending != null || submitted) return
        if (invitation == null) {
            feedback = R.string.lan_invalid_qr
        } else {
            feedback = null
            link = ""
            pending = invitation
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraAllowed = it
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !reading && pending == null && !submitted) {
            reading = true
            scope.launch {
                try {
                    detected(readInvitation(context, uri))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    detected(null)
                } finally {
                    reading = false
                }
            }
        }
    }
    LaunchedEffect(paste, cameraAllowed) {
        if (!paste && !cameraAllowed && !cameraAsked) {
            cameraAsked = true
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }
    LaunchedEffect(pending, state.reachable, state.permission) {
        val invitation = pending ?: return@LaunchedEffect
        if (state.permission && state.reachable && !submitted) {
            submitted = true
            submit(invitation)
        }
    }
    if (pending != null) {
        if (!state.permission) LanButton(R.string.lan_allow, requestPermission)
        else LanText(stringResource(if (state.reachable) R.string.lan_wifi_connecting else R.string.lan_discovery_interface))
    } else if (paste) {
        LanField(link, { link = it.take(512); feedback = null }, R.string.lan_qr_link, secret = true)
        LanButton(R.string.connect_device, { detected(LanInvitation.parse(link)) }, enabled = link.isNotBlank() && !reading)
        LanButton(R.string.lan_qr, { paste = false; feedback = null }, KokButtonStyle.Text)
    } else {
        LanText(stringResource(R.string.lan_qr_hint))
        when {
            !cameraAllowed -> {
                LanText(stringResource(R.string.lan_camera_permission), supporting = true)
                LanButton(R.string.lan_enable_camera, { cameraPermission.launch(Manifest.permission.CAMERA) }, KokButtonStyle.Outlined)
                LanButton(R.string.lan_camera_settings, {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)))
                }, KokButtonStyle.Text)
            }
            cameraFailed -> LanText(stringResource(R.string.lan_camera_unavailable))
            !reading -> LiveQrPreview({ detected(it) }, { cameraFailed = true })
        }
        LanButton(R.string.lan_scan_image, { gallery.launch("image/*") }, KokButtonStyle.Outlined, enabled = !reading)
        LanButton(R.string.lan_paste_link, { paste = true; feedback = null }, KokButtonStyle.Text, enabled = !reading)
    }
    if (reading) LanText(stringResource(R.string.lan_reading_image), supporting = true)
    feedback?.let { LanText(stringResource(it), color = KokTheme.colors.error.foreground) }
}

@Composable
private fun LiveQrPreview(detected: (LanInvitation?) -> Unit, unavailable: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = view.findViewTreeLifecycleOwner()
    val onDetected by rememberUpdatedState(detected)
    val onUnavailable by rememberUpdatedState(unavailable)
    val controller = remember(context) { LifecycleCameraController(context) }
    var torchAvailable by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    DisposableEffect(controller, owner) {
        val executor = ContextCompat.getMainExecutor(context)
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
        )
        var disposed = false
        var accepted = false
        val analyzer = MlKitAnalyzer(
            listOf(scanner), ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL, executor,
        ) { result ->
            if (!disposed && !accepted) {
                val codes = result.getValue(scanner).orEmpty()
                if (codes.isNotEmpty()) {
                    val invitation = codes.mapNotNull { it.rawValue?.let(LanInvitation.Companion::parse) }
                        .distinct().singleOrNull()
                    accepted = invitation != null
                    onDetected(invitation)
                }
            }
        }
        try {
            checkNotNull(owner)
            controller.cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            controller.setImageAnalysisAnalyzer(executor, analyzer)
            controller.bindToLifecycle(owner)
            controller.initializationFuture.addListener({
                if (!disposed) {
                    try {
                        controller.initializationFuture.get()
                        val info = checkNotNull(controller.cameraInfo)
                        torchAvailable = info.hasFlashUnit()
                        info.cameraState.observe(owner) { if (!disposed && it.error != null) onUnavailable() }
                        controller.torchState.observe(owner) { if (!disposed) torchOn = it == TorchState.ON }
                    } catch (_: Exception) {
                        onUnavailable()
                    }
                }
            }, executor)
        } catch (_: Exception) {
            onUnavailable()
        }
        onDispose {
            disposed = true
            if (owner != null) {
                controller.cameraInfo?.cameraState?.removeObservers(owner)
                controller.torchState.removeObservers(owner)
            }
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            scanner.close()
        }
    }
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().height(260.dp).clip(shape).background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { PreviewView(it).apply {
                setBackgroundColor(AndroidColor.BLACK)
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                this.controller = controller
            } },
            modifier = Modifier.matchParentSize(),
            onRelease = { it.controller = null },
        )
        val transition = rememberInfiniteTransition(label = "QR scan")
        val position by transition.animateFloat(
            initialValue = 0.12f, targetValue = 0.88f,
            animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "scan line",
        )
        BoxWithConstraints(Modifier.size(184.dp).border(2.dp, Color.White, shape).clip(shape)) {
            Box(Modifier.offset(y = maxHeight * position).fillMaxWidth().padding(horizontal = 10.dp)
                .height(1.dp).background(Color.White.copy(alpha = .65f)))
        }
    }
    if (torchAvailable) LanButton(
        if (torchOn) R.string.lan_torch_off else R.string.lan_torch_on,
        { controller.enableTorch(!torchOn) }, KokButtonStyle.Outlined,
    )
}
