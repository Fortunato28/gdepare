package dev.anton.finance.ui.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

private val QrGreen = Color(0xFF4CAF50)
private val QrAmber = Color(0xFFFFB300)

/**
 * In-app camera. Photos never go to the gallery.
 * [onDone] gets what was saved (for a message on the main screen).
 */
@Composable
fun CameraScreen(viewModel: CameraViewModel, onDone: (ScanResult?) -> Unit) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var askedOnce by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
        askedOnce = true
    }
    LaunchedEffect(Unit) { if (!hasPermission) launcher.launch(Manifest.permission.CAMERA) }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val finish = { viewModel.close() }
    BackHandler(enabled = !state.saving && !state.importing) { finish() }
    LaunchedEffect(state.exit) { state.exit?.let { onDone(it.result) } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            CameraContent(viewModel, state, onClose = finish)
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.camera_permission_needed), color = Color.White)
                if (askedOnce) {
                    Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) {
                        Text(stringResource(R.string.grant_permission))
                    }
                }
                TextButton(onClick = finish) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
private fun CameraContent(viewModel: CameraViewModel, state: CameraUiState, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            // Speed matters more: auto-capture should feel instant. Still full 12 MP.
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            imageCaptureResolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .build()
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        android.util.Size(1920, 1080),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                    ),
                )
                .build()
            setImageAnalysisAnalyzer(
                analysisExecutor,
                viewModel.qrScanner.liveAnalyzer(ContextCompat.getMainExecutor(context), viewModel::onLiveCodes),
            )
        }
    }
    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            analysisExecutor.shutdown()
        }
    }

    var torchOn by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(1f) }
    val previewViewRef = remember { mutableStateOf<PreviewView?>(null) }

    // Keep the zoom chips in sync with pinch-to-zoom.
    DisposableEffect(controller) {
        val observer = androidx.lifecycle.Observer<androidx.camera.core.ZoomState> { zoom = it.zoomRatio }
        controller.zoomState.observe(lifecycleOwner, observer)
        onDispose { controller.zoomState.removeObserver(observer) }
    }

    // While nothing is recognised, refocus on the centre every few seconds:
    // continuous AF sometimes stays blurred on a receipt held close.
    LaunchedEffect(state.liveQr == LiveQr.FISCAL) {
        if (state.liveQr == LiveQr.FISCAL) return@LaunchedEffect
        while (true) {
            delay(2500)
            val view = previewViewRef.value ?: continue
            if (view.width == 0) continue
            val point = view.meteringPointFactory.createPoint(view.width / 2f, view.height / 2f)
            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                .setAutoCancelDuration(2, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            runCatching { controller.cameraControl?.startFocusAndMetering(action) }
        }
    }
    var flash by remember { mutableStateOf(false) }

    val takePicture: () -> Unit = {
        viewModel.onCaptureStarted()
        flash = true
        controller.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) = viewModel.onCaptured(image)
                override fun onError(exception: ImageCaptureException) {
                    android.util.Log.e("CameraScreen", "Capture failed", exception)
                    viewModel.onCaptureFailed()
                }
            },
        )
    }
    LaunchedEffect(state.autoCaptureRequest) {
        if (state.autoCaptureRequest) {
            viewModel.onAutoCaptureHandled()
            takePicture()
        }
    }
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        // Picker cancelled when it was opened straight from "Import from gallery": leave the camera.
        if (uris.isEmpty() && viewModel.galleryOnStart && state.photosThisSession == 0) viewModel.close()
        else viewModel.importFromGallery(uris)
    }
    var galleryShown by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (viewModel.galleryOnStart && !galleryShown) {
            galleryShown = true
            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    LaunchedEffect(flash) {
        if (flash) {
            delay(120)
            flash = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    this.controller = controller // pinch-to-zoom and tap-to-focus built in
                    previewViewRef.value = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        QrOverlay(state.qrCorners, state.liveQr)
        if (flash) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
        if (state.importing) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.importing), color = Color.White)
                }
            }
        }

        // Top bar: close, QR indicator, torch.
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, enabled = !state.saving) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close), tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            QrIndicator(state.liveQr)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                torchOn = !torchOn
                controller.enableTorch(torchOn)
            }) {
                Icon(
                    painterResource(if (torchOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off),
                    contentDescription = stringResource(R.string.torch),
                    tint = if (torchOn) QrAmber else Color.White,
                )
            }
        }

        // Bottom: messages, zoom, shutter, done.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MessageBanner(state.message, onShown = viewModel::messageShown)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                listOf(1f, 2f, 3f).forEach { z ->
                    val selected = kotlin.math.abs(zoom - z) < 0.25f
                    Box(
                        Modifier
                            .size(40.dp)
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                            .border(1.dp, if (selected) QrAmber else Color.Transparent, CircleShape)
                            .clickable {
                                zoom = z
                                controller.setZoomRatio(z)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${z.toInt()}x", color = if (selected) QrAmber else Color.White)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !state.saving && !state.importing,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_gallery),
                            contentDescription = stringResource(R.string.import_from_gallery),
                            tint = Color.White,
                        )
                    }
                    if (state.photosThisSession > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.photos_count, state.photosThisSession), color = Color.White)
                    }
                }
                ShutterButton(busy = state.saving || state.importing, onClick = takePicture)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (state.photosThisSession > 0) {
                        Button(onClick = onClose, enabled = !state.saving && !state.importing) {
                            Text(stringResource(R.string.done))
                        }
                    }
                }
            }
        }
    }
}

/** Frames the detected QR (outline only): green for a fiscal receipt, amber for any other QR. */
@Composable
private fun QrOverlay(corners: List<Offset>, live: LiveQr) {
    if (corners.size < 4 || live == LiveQr.NONE) return
    val color = if (live == LiveQr.FISCAL) QrGreen else QrAmber
    Canvas(Modifier.fillMaxSize()) {
        val path = Path().apply {
            moveTo(corners[0].x, corners[0].y)
            corners.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        drawPath(path, color, style = Stroke(width = 4.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
private fun QrIndicator(live: LiveQr) {
    val (text, color) = when (live) {
        LiveQr.FISCAL -> stringResource(R.string.qr_found) to QrGreen
        LiveQr.OTHER -> stringResource(R.string.qr_not_fiscal) to QrAmber
        LiveQr.NONE -> stringResource(R.string.qr_searching) to Color.White.copy(alpha = 0.7f)
    }
    Row(
        Modifier
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ShutterButton(busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(76.dp)
            .border(4.dp, Color.White, CircleShape)
            .padding(8.dp)
            .background(if (busy) Color.Gray else Color.White, CircleShape)
            .clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = Color.Black, strokeWidth = 3.dp)
    }
}

@Composable
private fun MessageBanner(message: CameraMessage?, onShown: () -> Unit) {
    var visible by remember { mutableStateOf<CameraMessage?>(null) }
    LaunchedEffect(message) {
        if (message != null) {
            visible = message
            onShown()
            delay(2500)
            visible = null
        }
    }
    AnimatedVisibility(visible = visible != null) {
        val m = visible ?: return@AnimatedVisibility
        val (text, color) = when (m) {
                CameraMessage.SAVED_NO_QR -> stringResource(R.string.msg_saved_no_qr) to QrAmber
            CameraMessage.PHOTO_ADDED -> stringResource(R.string.msg_photo_added) to QrGreen
            CameraMessage.QR_ADDED -> stringResource(R.string.msg_qr_added) to QrGreen
            CameraMessage.DUPLICATE -> stringResource(R.string.msg_duplicate) to QrAmber
            CameraMessage.SAVE_FAILED -> stringResource(R.string.msg_save_failed) to Color(0xFFEF5350)
            CameraMessage.IMPORT_FAILED -> stringResource(R.string.msg_import_failed) to Color(0xFFEF5350)
        }
        Text(
            text,
            color = Color.White,
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .background(color.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}
