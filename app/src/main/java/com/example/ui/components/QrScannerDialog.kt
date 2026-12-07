package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.InkBlack
import com.example.ui.theme.MutedInk
import com.example.ui.theme.PureWhiteSurface
import com.example.ui.theme.SoftSurfaceVariant
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TechBlue
import com.example.ui.theme.TechBlueBorder
import com.example.ui.theme.TechBlueContainer
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

private enum class QrImportTab(val label: String) {
    CAMERA("相机扫码"),
    MANUAL("粘贴文本")
}

/**
 * Reusable CameraX + ML Kit QR Code Scanner Dialog.
 * Also supports zero-permission gallery image QR decoding (PickVisualMedia)
 * and manual JSON / WIFI: string paste fallback.
 *
 * [onValidateAndConsume] receives the raw QR payload string.
 * Return null when parsed and accepted (the dialog will close automatically),
 * or return a non-null Chinese error message to keep scanning / show inline feedback.
 */
@Composable
fun QrScannerDialog(
    title: String,
    subtitle: String,
    manualPlaceholder: String,
    onValidateAndConsume: (String) -> String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var activeTab by remember { mutableStateOf(QrImportTab.CAMERA) }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permRequestedOnce by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val consumedGuard = remember { AtomicBoolean(false) }
    var lastRejectedRaw by remember { mutableStateOf("") }
    var lastRejectedAt by remember { mutableStateOf(0L) }

    val barcodeScanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    val handleDecodedText: (String) -> Unit = remember(onValidateAndConsume, onDismiss) {
        { rawText ->
            if (!consumedGuard.get()) {
                val err = onValidateAndConsume(rawText)
                if (err == null) {
                    if (consumedGuard.compareAndSet(false, true)) {
                        onDismiss()
                    }
                } else {
                    val now = System.currentTimeMillis()
                    if (rawText != lastRejectedRaw || now - lastRejectedAt > 2000L) {
                        lastRejectedRaw = rawText
                        lastRejectedAt = now
                        errorMessage = err
                    }
                }
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPerm = granted
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            barcodeScanner.process(image)
                .addOnSuccessListener { barcodes ->
                    val raw = barcodes.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
                    if (raw == null) {
                        errorMessage = "所选图片中未检测到二维码，请换一张清晰图片"
                    } else {
                        val err = onValidateAndConsume(raw)
                        if (err == null) {
                            if (consumedGuard.compareAndSet(false, true)) {
                                onDismiss()
                            }
                        } else {
                            errorMessage = err
                        }
                    }
                }
                .addOnFailureListener {
                    errorMessage = "解析图片二维码失败，请重试"
                }
        }.onFailure {
            errorMessage = "无法读取所选图片"
        }
    }

    LaunchedEffect(activeTab, hasCameraPerm) {
        if (activeTab == QrImportTab.CAMERA && !hasCameraPerm && !permRequestedOnce) {
            permRequestedOnce = true
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { barcodeScanner.close() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * 0.9f),
                shape = RoundedCornerShape(16.dp),
                color = PureWhiteSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                tonalElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(TechBlueContainer, RoundedCornerShape(10.dp))
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QrCodeScanner,
                                    contentDescription = null,
                                    tint = TechBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkBlack
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedInk
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("qr_scanner_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭扫码窗口",
                                tint = MutedInk
                            )
                        }
                    }

                    // Mode Switcher (Camera / Manual Paste)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QrImportTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val icon = if (tab == QrImportTab.CAMERA) {
                                Icons.Filled.CameraAlt
                            } else {
                                Icons.Filled.ContentPaste
                            }
                            Surface(
                                onClick = {
                                    activeTab = tab
                                    errorMessage = null
                                },
                                color = if (selected) TechBlueContainer else SoftSurfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (selected) TechBlue else SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("qr_scanner_tab_${tab.name}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) TechBlue else MutedInk,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) TechBlue else InkBlack
                                    )
                                }
                            }
                        }
                    }

                    if (activeTab == QrImportTab.CAMERA) {
                        if (hasCameraPerm) {
                            CameraQrViewfinder(
                                barcodeScanner = barcodeScanner,
                                torchEnabled = torchEnabled,
                                onToggleTorch = { torchEnabled = !torchEnabled },
                                onPickFromGallery = {
                                    galleryPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onQrDetected = handleDecodedText
                            )
                        } else {
                            Surface(
                                color = SoftSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CameraAlt,
                                        contentDescription = null,
                                        tint = TechBlue,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Text(
                                        text = "需要相机权限以实时扫描配网二维码",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = InkBlack,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = "您也可以不授相机权限，直接从手机相册选择二维码图片或切换为「粘贴文本」导入",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MutedInk,
                                        textAlign = TextAlign.Center
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val intent = Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.fromParts("package", context.packageName, null)
                                                ).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                runCatching { context.startActivity(intent) }
                                            },
                                            border = BorderStroke(1.dp, SubtleBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                        ) {
                                            Text("系统设置", color = InkBlack)
                                        }
                                        Button(
                                            onClick = {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = TechBlue,
                                                contentColor = PureWhiteSurface
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("qr_scanner_grant_camera_button")
                                        ) {
                                            Text("允许相机")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            galleryPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        border = BorderStroke(1.dp, TechBlueBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = TechBlueContainer,
                                            contentColor = TechBlue
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("qr_scanner_gallery_fallback_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PhotoLibrary,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("从相册选择二维码图片")
                                    }
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = manualText,
                            onValueChange = {
                                manualText = it
                                errorMessage = null
                            },
                            label = { Text("二维码原始文本 / JSON / WIFI:") },
                            placeholder = { Text(manualPlaceholder) },
                            minLines = 3,
                            maxLines = 6,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = TechBlue,
                                unfocusedBorderColor = SubtleBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("qr_scanner_manual_input")
                        )
                        Button(
                            onClick = {
                                val err = onValidateAndConsume(manualText)
                                if (err == null) {
                                    onDismiss()
                                } else {
                                    errorMessage = err
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = TechBlue,
                                contentColor = PureWhiteSurface
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("qr_scanner_manual_confirm_button")
                        ) {
                            Text("解析并导入参数", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    if (errorMessage != null) {
                        ErrorBanner(message = errorMessage!!)
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraQrViewfinder(
    barcodeScanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    torchEnabled: Boolean,
    onToggleTorch: () -> Unit,
    onPickFromGallery: () -> Unit,
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val cameraController = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        }
    }

    LaunchedEffect(cameraController, torchEnabled) {
        runCatching { cameraController.enableTorch(torchEnabled) }
    }

    DisposableEffect(lifecycleOwner, cameraController, barcodeScanner) {
        cameraController.setImageAnalysisAnalyzer(
            mainExecutor,
            MlKitAnalyzer(
                listOf(barcodeScanner),
                ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL,
                mainExecutor
            ) { result ->
                val barcodes = result?.getValue(barcodeScanner) ?: return@MlKitAnalyzer
                val rawValue = barcodes
                    .firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
                    ?: return@MlKitAnalyzer
                onQrDetected(rawValue)
            }
        )
        runCatching { cameraController.bindToLifecycle(lifecycleOwner) }
        onDispose {
            runCatching {
                cameraController.enableTorch(false)
                cameraController.clearImageAnalysisAnalyzer()
                cameraController.unbind()
            }
        }
    }

    val scanTransition = rememberInfiniteTransition(label = "qr_scan_line")
    val scanLineProgress by scanTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "qr_scan_line_y"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black)
            .testTag("qr_camera_viewfinder")
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    controller = cameraController
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Viewfinder reticle overlay
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.45f))

            val boxSize = size.minDimension * 0.64f
            val left = (size.width - boxSize) / 2f
            val top = (size.height - boxSize) / 2f - 10.dp.toPx()
            val rect = Rect(Offset(left, top), Size(boxSize, boxSize))

            drawRoundRect(
                color = Color.Transparent,
                topLeft = rect.topLeft,
                size = rect.size,
                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                blendMode = BlendMode.Clear
            )

            // Corner brackets
            val cornerLen = 22.dp.toPx()
            val strokeW = 3.5.dp.toPx()
            val brackets = Path().apply {
                // Top-left
                moveTo(rect.left, rect.top + cornerLen)
                lineTo(rect.left, rect.top)
                lineTo(rect.left + cornerLen, rect.top)
                // Top-right
                moveTo(rect.right - cornerLen, rect.top)
                lineTo(rect.right, rect.top)
                lineTo(rect.right, rect.top + cornerLen)
                // Bottom-left
                moveTo(rect.left, rect.bottom - cornerLen)
                lineTo(rect.left, rect.bottom)
                lineTo(rect.left + cornerLen, rect.bottom)
                // Bottom-right
                moveTo(rect.right - cornerLen, rect.bottom)
                lineTo(rect.right, rect.bottom)
                lineTo(rect.right, rect.bottom - cornerLen)
            }
            drawPath(
                path = brackets,
                color = TechBlue,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Moving laser line
            val lineY = rect.top + rect.height * scanLineProgress
            drawLine(
                color = TechBlue.copy(alpha = 0.85f),
                start = Offset(rect.left + 10.dp.toPx(), lineY),
                end = Offset(rect.right - 10.dp.toPx(), lineY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Bottom controls inside viewfinder
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onPickFromGallery,
                color = Color.Black.copy(alpha = 0.62f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, PureWhiteSurface.copy(alpha = 0.25f)),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("qr_scanner_pick_gallery_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = "从相册选二维码",
                        tint = PureWhiteSurface,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "相册选图",
                        style = MaterialTheme.typography.labelMedium,
                        color = PureWhiteSurface
                    )
                }
            }

            Surface(
                onClick = onToggleTorch,
                color = if (torchEnabled) TechBlue else Color.Black.copy(alpha = 0.62f),
                shape = CircleShape,
                border = BorderStroke(1.dp, PureWhiteSurface.copy(alpha = 0.25f)),
                modifier = Modifier
                    .size(44.dp)
                    .testTag("qr_scanner_torch_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                        contentDescription = if (torchEnabled) "关闭手电筒" else "打开手电筒",
                        tint = PureWhiteSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
