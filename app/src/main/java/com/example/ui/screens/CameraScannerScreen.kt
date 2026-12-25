package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.camera.ImageTools
import com.example.camera.MlKitScannerService
import com.example.camera.OcrReceiptParser
import com.example.camera.ParsedReceipt
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

enum class CameraMode(val label: String) {
    RECEIPT("Receipt Scanner"),
    INVENTORY("Inventory Camera"),
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun CameraScannerScreen(
    initialMode: CameraMode = CameraMode.RECEIPT,
    barcodeOnlyMode: Boolean = false,
    onBack: () -> Unit,
    onReceiptScanned: (ParsedReceipt, String) -> Unit,
    onProductPhotoCaptured: (String, String) -> Unit, // (imagePath, detectedBarcode)
    onBarcodePicked: (String) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var liveBarcode by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }

    // Post-capture crop & rotate state
    var pendingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    var cropLeft by remember { mutableFloatStateOf(0f) }
    var cropTop by remember { mutableFloatStateOf(0f) }
    var cropRight by remember { mutableFloatStateOf(1f) }
    var cropBottom by remember { mutableFloatStateOf(1f) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val isAnalyzing = remember { AtomicBoolean(false) }
    DisposableEffect(Unit) {
        onDispose { analysisExecutor.shutdown() }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        permissionDenied = !granted
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessing = true
            statusError = null
            val decoded = withContext(Dispatchers.IO) { ImageTools.decodeUriToBitmap(context, uri) }
            isProcessing = false
            decoded.onSuccess { bmp ->
                pendingBitmap = bmp
                rotationDegrees = 0f
                cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
            }.onFailure { e ->
                statusError = e.message ?: "Could not open selected image."
            }
        }
    }

    fun capturePhoto() {
        val capture = imageCaptureRef ?: return
        isProcessing = true
        statusError = null
        val tempFile = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val opts = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        capture.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    scope.launch {
                        val decoded = withContext(Dispatchers.IO) { ImageTools.decodeFileToBitmap(tempFile) }
                        tempFile.delete()
                        isProcessing = false
                        decoded.onSuccess { bmp ->
                            pendingBitmap = bmp
                            rotationDegrees = 0f
                            cropLeft = 0f; cropTop = 0f; cropRight = 1f; cropBottom = 1f
                        }.onFailure { e ->
                            statusError = e.message ?: "Could not decode captured photo."
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    isProcessing = false
                    statusError = exception.message ?: "Photo capture failed."
                }
            }
        )
    }

    // If user captured or picked an image, show interactive Crop & Rotate review
    val previewBmp = pendingBitmap
    if (previewBmp != null) {
        val rotatedPreview = remember(previewBmp, rotationDegrees) {
            ImageTools.rotateBitmap(previewBmp, rotationDegrees)
        }
        CropAndRotateReview(
            mode = mode,
            bitmap = rotatedPreview,
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropRight = cropRight,
            cropBottom = cropBottom,
            detectedBarcode = liveBarcode,
            isProcessing = isProcessing,
            errorMessage = statusError,
            onCropChange = { l, t, r, b ->
                cropLeft = l; cropTop = t; cropRight = r; cropBottom = b
            },
            onRotateLeft = { rotationDegrees = (rotationDegrees - 90f) % 360f },
            onRotateRight = { rotationDegrees = (rotationDegrees + 90f) % 360f },
            onRetake = {
                pendingBitmap = null
                statusError = null
            },
            onConfirm = {
                scope.launch {
                    isProcessing = true
                    statusError = null
                    val cropped = withContext(Dispatchers.Default) {
                        ImageTools.cropNormalized(rotatedPreview, cropLeft, cropTop, cropRight, cropBottom)
                    }
                    val savedFile = withContext(Dispatchers.IO) {
                        ImageTools.saveToPrivateImages(
                            context,
                            cropped,
                            prefix = if (mode == CameraMode.RECEIPT) "rcpt" else "prod",
                        )
                    }
                    if (mode == CameraMode.RECEIPT) {
                        val ocrRes = MlKitScannerService.recognizeText(cropped)
                        isProcessing = false
                        val rawText = ocrRes.getOrElse { "" }
                        val parsed = OcrReceiptParser.parse(rawText)
                        if (ocrRes.isFailure) {
                            statusError = "OCR could not read text on-device. You can still enter the receipt manually."
                        }
                        onReceiptScanned(parsed, savedFile.absolutePath)
                    } else {
                        val barcode = if (liveBarcode.isNotBlank()) liveBarcode else {
                            MlKitScannerService.scanBarcodes(cropped).getOrNull()?.firstOrNull().orEmpty()
                        }
                        isProcessing = false
                        if (barcodeOnlyMode && barcode.isNotBlank()) {
                            onBarcodePicked(barcode)
                        } else {
                            onProductPhotoCaptured(savedFile.absolutePath, barcode)
                        }
                    }
                }
            },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // Top Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("camera_back_button")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = if (barcodeOnlyMode) "Scan Barcode" else mode.label,
                style = MaterialTheme.typography.titleMedium.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
            )
            Row {
                IconButton(
                    onClick = {
                        val next = !torchEnabled
                        torchEnabled = next
                        cameraRef?.cameraControl?.enableTorch(next)
                    },
                    enabled = hasPermission && cameraRef?.cameraInfo?.hasFlashUnit() == true,
                ) {
                    Icon(
                        if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = "Toggle flash",
                        tint = if (torchEnabled) Color(0xFFFACC15) else Color.White,
                    )
                }
                IconButton(
                    onClick = {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                    },
                    enabled = hasPermission,
                ) {
                    Icon(Icons.Rounded.Cameraswitch, contentDescription = "Switch camera", tint = Color.White)
                }
            }
        }

        if (!barcodeOnlyMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CameraMode.entries.forEach { m ->
                    val selected = mode == m
                    FilterChip(
                        selected = selected,
                        onClick = {
                            mode = m
                            liveBarcode = ""
                        },
                        label = { Text(m.label) },
                        modifier = Modifier.weight(1f).testTag("camera_mode_${m.name.lowercase()}"),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            labelColor = Color.White,
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = Color.White,
                        ),
                    )
                }
            }
        }

        // Viewfinder or Permission State
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (hasPermission) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                    },
                    update = { previewView ->
                        val providerFuture = ProcessCameraProvider.getInstance(context)
                        providerFuture.addListener({
                            val provider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .build()
                            imageCaptureRef = capture

                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if ((mode == CameraMode.INVENTORY || barcodeOnlyMode) && mediaImage != null && isAnalyzing.compareAndSet(false, true)) {
                                    val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                    MlKitScannerService.scanInputImageBarcode(
                                        image = input,
                                        onFound = { value ->
                                            liveBarcode = value
                                            if (barcodeOnlyMode) {
                                                previewView.post { onBarcodePicked(value) }
                                            }
                                        },
                                        onComplete = {
                                            isAnalyzing.set(false)
                                            imageProxy.close()
                                        }
                                    )
                                } else {
                                    imageProxy.close()
                                }
                            }

                            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                            runCatching {
                                provider.unbindAll()
                                cameraRef = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
                                cameraRef?.cameraControl?.enableTorch(torchEnabled)
                            }.onFailure {
                                statusError = "Camera could not start on this device. You can select an image from your gallery instead."
                            }
                        }, ContextCompat.getMainExecutor(context))
                    },
                )

                // Viewfinder guide frame
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (mode == CameraMode.RECEIPT) 0.80f else 0.72f)
                        .fillMaxHeight(if (mode == CameraMode.RECEIPT) 0.74f else 0.45f)
                        .align(Alignment.Center)
                        .border(2.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(18.dp)),
                )

                // Live detected barcode chip
                if (liveBarcode.isNotBlank() && mode == CameraMode.INVENTORY) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 16.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Text("Barcode: $liveBarcode", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                // Permission prompt / denied state with real Gallery fallback
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.CameraAlt, null, tint = Color.White, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (permissionDenied) "Camera access was denied" else "Enable camera access",
                        style = MaterialTheme.typography.titleLarge.copy(color = Color.White),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "VENDRA uses the camera strictly on-device to scan receipts, photograph products, and read barcodes. Photos stay private on this phone.",
                        style = MaterialTheme.typography.bodyMedium.copy(color = Color.White.copy(alpha = 0.8f)),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("camera_grant_permission_button"),
                    ) {
                        Text("Allow Camera")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("camera_gallery_fallback_button"),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose from Gallery", color = Color.White)
                    }
                }
            }

            if (isProcessing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
        }

        if (statusError != null) {
            Text(
                text = statusError.orEmpty(),
                color = Color(0xFFFCA5A5),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        // Bottom shutter bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FilledTonalIconButton(
                onClick = {
                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.size(52.dp).testTag("camera_gallery_button"),
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Pick from gallery")
            }

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(6.dp),
            ) {
                Button(
                    onClick = { capturePhoto() },
                    enabled = hasPermission && !isProcessing,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.fillMaxSize().testTag("camera_shutter_button"),
                ) {}
            }

            Spacer(modifier = Modifier.size(52.dp))
        }
    }
}

@Composable
private fun CropAndRotateReview(
    mode: CameraMode,
    bitmap: Bitmap,
    cropLeft: Float,
    cropTop: Float,
    cropRight: Float,
    cropBottom: Float,
    detectedBarcode: String,
    isProcessing: Boolean,
    errorMessage: String?,
    onCropChange: (Float, Float, Float, Float) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onRetake: () -> Unit,
    onConfirm: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onRetake, enabled = !isProcessing, modifier = Modifier.testTag("camera_retake_button")) {
                Icon(Icons.Rounded.Replay, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Retake")
            }
            Text("Crop & Rotate", style = MaterialTheme.typography.titleMedium)
            Row {
                IconButton(onClick = onRotateLeft, enabled = !isProcessing, modifier = Modifier.testTag("camera_rotate_left")) {
                    Icon(Icons.AutoMirrored.Rounded.RotateLeft, contentDescription = "Rotate left")
                }
                IconButton(onClick = onRotateRight, enabled = !isProcessing, modifier = Modifier.testTag("camera_rotate_right")) {
                    Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = "Rotate right")
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Captured photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val l = cropLeft * size.width
                    val t = cropTop * size.height
                    val r = cropRight * size.width
                    val b = cropBottom * size.height
                    val mask = Color.Black.copy(alpha = 0.45f)
                    drawRect(mask, Offset(0f, 0f), Size(size.width, t))
                    drawRect(mask, Offset(0f, b), Size(size.width, size.height - b))
                    drawRect(mask, Offset(0f, t), Size(l, b - t))
                    drawRect(mask, Offset(r, t), Size(size.width - r, b - t))
                    drawRect(
                        color = Color(0xFF38BDF8),
                        topLeft = Offset(l, t),
                        size = Size((r - l).coerceAtLeast(1f), (b - t).coerceAtLeast(1f)),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f),
                    )
                }
            }

            if (detectedBarcode.isNotBlank()) {
                AssistChip(
                    onClick = {},
                    label = { Text("Detected barcode: $detectedBarcode") },
                    leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(18.dp)) },
                )
            }

            Text("Adjust crop edges", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Left / Right", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    RangeSlider(
                        value = cropLeft..cropRight,
                        onValueChange = { range ->
                            if (range.endInclusive - range.start >= 0.15f) {
                                onCropChange(range.start, cropTop, range.endInclusive, cropBottom)
                            }
                        },
                        valueRange = 0f..1f,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Top / Bottom", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    RangeSlider(
                        value = cropTop..cropBottom,
                        onValueChange = { range ->
                            if (range.endInclusive - range.start >= 0.15f) {
                                onCropChange(cropLeft, range.start, cropRight, range.endInclusive)
                            }
                        },
                        valueRange = 0f..1f,
                    )
                }
            }

            if (errorMessage != null) {
                Text(errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onConfirm,
                enabled = !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .height(50.dp)
                    .testTag("camera_confirm_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(
                        if (mode == CameraMode.RECEIPT) Icons.Rounded.DocumentScanner else Icons.Rounded.Check,
                        null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (mode == CameraMode.RECEIPT) "Extract Receipt Text (OCR)" else "Use Product Photo")
                }
            }
        }
    }
}
