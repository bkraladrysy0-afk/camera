package com.example.ui.screens

import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.AppConstants
import com.example.core.PermissionHelper
import com.example.ui.components.LtrMonoText
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.PulsingStatusDot
import com.example.ui.viewmodel.CameraConnectionStatus
import com.example.ui.viewmodel.CameraNodeViewModel
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraNodeScreen(
    onBack: () -> Unit,
    viewModel: CameraNodeViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasCameraPermission by remember { mutableStateOf(PermissionHelper.hasCameraPermission(context)) }
    var hasAudioPermission by remember { mutableStateOf(PermissionHelper.hasAudioPermission(context)) }
    var showPermissionRationale by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasCameraPermission = PermissionHelper.hasCameraPermission(context)
        hasAudioPermission = PermissionHelper.hasAudioPermission(context)
    }

    LaunchedEffect(Unit) {
        hasCameraPermission = PermissionHelper.hasCameraPermission(context)
        hasAudioPermission = PermissionHelper.hasAudioPermission(context)
        if (!hasCameraPermission) {
            showPermissionRationale = true
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(uiState.torchEnabled, boundCamera) {
        if (!uiState.isSmartFlashCapturing) {
            runCatching {
                boundCamera?.cameraControl?.enableTorch(uiState.torchEnabled)
            }
        }
    }

    // Smart flash in darkness: enable torch briefly -> stabilize -> capture/send -> always turn OFF in finally
    LaunchedEffect(boundCamera) {
        viewModel.smartFlashPulse.collect { _ ->
            val cam = boundCamera ?: return@collect
            val liveState = viewModel.uiState.value
            if (!cam.cameraInfo.hasFlashUnit() || liveState.useFrontCamera || liveState.torchEnabled) {
                return@collect
            }
            viewModel.setSmartFlashActive(true)
            try {
                cam.cameraControl.enableTorch(true)
                delay(AppConstants.SMART_FLASH_STABILIZATION_MS)
                viewModel.markCaptureFlashFrameNow()
                // Keep flash lit just long enough for the next frame analysis/capture
                delay(240L)
            } catch (_: Exception) {
                // Safe swallow — torch is guaranteed off in finally below
            } finally {
                runCatching { cam.cameraControl.enableTorch(false) }
                viewModel.setSmartFlashActive(false)
            }
        }
    }

    // Safety net: ensure torch never remains stuck ON when leaving Camera Node screen
    DisposableEffect(boundCamera) {
        onDispose {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
        }
    }

    BackHandler(enabled = uiState.dimModeEnabled || uiState.qrScannerActive) {
        if (uiState.dimModeEnabled) {
            viewModel.toggleDimMode(false)
        } else if (uiState.qrScannerActive) {
            viewModel.setQrScannerActive(false)
        }
    }

    val statusColor = when (uiState.connectionStatus) {
        CameraConnectionStatus.CONNECTED -> MaterialTheme.colorScheme.secondary
        CameraConnectionStatus.CONNECTING -> MaterialTheme.colorScheme.primary
        CameraConnectionStatus.RECONNECTING -> MaterialTheme.colorScheme.tertiary
        CameraConnectionStatus.PREMIUM_BLOCKED -> MaterialTheme.colorScheme.error
        CameraConnectionStatus.DISCONNECTED -> Color(0xFF64748B)
    }
    val statusText = when (uiState.connectionStatus) {
        CameraConnectionStatus.CONNECTED -> "متصل ويبث الآن"
        CameraConnectionStatus.CONNECTING -> "جاري الاتصال…"
        CameraConnectionStatus.RECONNECTING -> "انقطع — إعادة اتصال تلقائي…"
        CameraConnectionStatus.PREMIUM_BLOCKED -> "القناة تتطلب بريميوم في شاشة المراقبة"
        CameraConnectionStatus.DISCONNECTED -> "غير متصل"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("كاميرا المراقبة", style = MaterialTheme.typography.titleLarge)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PulsingStatusDot(
                                    color = statusColor,
                                    isPulsing = uiState.isStreaming,
                                    sizeDp = 7,
                                )
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("camera_back_button")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Live CameraX Preview Box (or QR Scanner View)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.Black)
                        .border(
                            width = if (uiState.motionTriggeredRecently) 2.5.dp else 1.dp,
                            color = if (uiState.motionTriggeredRecently) {
                                MaterialTheme.colorScheme.error
                            } else {
                                statusColor.copy(alpha = 0.55f)
                            },
                            shape = RoundedCornerShape(22.dp),
                        ),
                ) {
                    if (hasCameraPermission) {
                        CameraXStreamPreview(
                            useFrontCamera = uiState.useFrontCamera,
                            qrScannerMode = uiState.qrScannerActive,
                            lifecycleOwner = lifecycleOwner,
                            onCameraBound = { boundCamera = it },
                            onFrameAvailable = { viewModel.onCameraFrameAvailable(it) },
                            onQrDetected = { viewModel.onQrCodeScanned(it) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "مطلوب صلاحية الكاميرا لبدء البث المباشر",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    permissionsLauncher.launch(PermissionHelper.cameraNodePermissions())
                                },
                                modifier = Modifier.testTag("grant_camera_permission_button"),
                            ) {
                                Text("منح الصلاحية")
                            }
                        }
                    }

                    // QR Reticle Overlay
                    if (uiState.qrScannerActive && hasCameraPermission) {
                        Box(
                            modifier = Modifier
                                .size(170.dp)
                                .align(Alignment.Center)
                                .border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)),
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color(0xCC060B14),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp),
                        ) {
                            Text(
                                text = "وجّه الكاميرا نحو رمز QR في شاشة المراقبة",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                        IconButton(
                            onClick = { viewModel.setQrScannerActive(false) },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .background(Color(0x99060B14), CircleShape),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "إغلاق الماسح", tint = Color.White)
                        }
                    } else if (hasCameraPermission && uiState.isStreaming) {
                        // Frame counter badge while streaming
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xCC060B14),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                PulsingStatusDot(color = MaterialTheme.colorScheme.secondary, sizeDp = 7)
                                LtrMonoText(
                                    text = "CH${uiState.selectedSlot} • #${uiState.framesSent}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }

                // Hardware & Utility Controls Strip
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        CameraControlButton(
                            icon = Icons.Rounded.Cameraswitch,
                            label = "العدسة",
                            active = uiState.useFrontCamera,
                            activeColor = MaterialTheme.colorScheme.primary,
                            onClick = { viewModel.toggleLensFacing() },
                        )
                        CameraControlButton(
                            icon = if (uiState.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            label = "الفلاش",
                            active = uiState.torchEnabled,
                            activeColor = MaterialTheme.colorScheme.tertiary,
                            onClick = { viewModel.toggleTorch() },
                        )
                        CameraControlButton(
                            icon = if (uiState.audioEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                            label = "الصوت",
                            active = uiState.audioEnabled,
                            activeColor = MaterialTheme.colorScheme.secondary,
                            onClick = {
                                if (!hasAudioPermission && !uiState.audioEnabled) {
                                    permissionsLauncher.launch(PermissionHelper.cameraNodePermissions())
                                }
                                viewModel.toggleAudioStreaming(hasAudioPermission)
                            },
                        )
                        CameraControlButton(
                            icon = Icons.Rounded.Sensors,
                            label = "الحركة",
                            active = uiState.motionEnabled,
                            activeColor = MaterialTheme.colorScheme.error,
                            onClick = { viewModel.toggleMotionDetection() },
                        )
                        CameraControlButton(
                            icon = Icons.Rounded.DarkMode,
                            label = "توفير طاقة",
                            active = uiState.dimModeEnabled,
                            activeColor = MaterialTheme.colorScheme.primary,
                            onClick = { viewModel.toggleDimMode(true) },
                        )
                    }
                }

                // Smart Darkness Flash Toggle & Luminance Readout
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (uiState.isSmartFlashCapturing) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    uiState.isSmartFlashCapturing -> "جارٍ التقاط لقطة بالفلاش الذكي…"
                                    uiState.currentLuminance < AppConstants.DARKNESS_LUMINANCE_THRESHOLD -> "الإضاءة منخفضة (ظلام)"
                                    else -> "مستوى الإضاءة: جيد"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (uiState.isSmartFlashCapturing || uiState.currentLuminance < AppConstants.DARKNESS_LUMINANCE_THRESHOLD) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = "إضاءة: ${uiState.currentLuminance.toInt()}/255 • يُطفأ الفلاش تلقائياً بعد اللقطة",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = uiState.smartFlashEnabled,
                            onClick = { viewModel.toggleSmartFlash() },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.FlashAuto,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = if (uiState.smartFlashEnabled) "فلاش ذكي" else "متوقف",
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.tertiary,
                            ),
                            modifier = Modifier.testTag("smart_flash_toggle_chip"),
                        )
                    }
                }

                // Connection Setup Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "الاتصال بشاشة المراقبة",
                            style = MaterialTheme.typography.titleMedium,
                        )

                        // Quick QR & Auto-Discovery Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.setQrScannerActive(!uiState.qrScannerActive) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("scan_qr_button"),
                            ) {
                                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (uiState.qrScannerActive) "إغلاق الماسح" else "مسح QR", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { viewModel.startDiscovery() },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("discover_nsd_button"),
                            ) {
                                if (uiState.isDiscovering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text("بحث تلقائي", maxLines = 1)
                            }
                        }

                        // Discovered Hubs List (via NSD)
                        AnimatedVisibility(visible = uiState.discoveredHubs.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "الأجهزة المكتشفة في الشبكة:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                                uiState.discoveredHubs.forEach { hub ->
                                    Surface(
                                        onClick = { viewModel.selectDiscoveredHub(hub) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(hub.name, style = MaterialTheme.typography.labelLarge)
                                            LtrMonoText(
                                                text = "${hub.host}:${hub.port}",
                                                color = MaterialTheme.colorScheme.secondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Scanned Wi-Fi Credential Reminder (if QR carried SSID/pass)
                        if (uiState.lastQrSsid.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "تمت قراءة بيانات شبكة شاشة المراقبة:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    LtrMonoText(
                                        text = "SSID: ${uiState.lastQrSsid}  |  PASS: ${uiState.lastQrPassword.ifBlank { "-" }}",
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = uiState.serverIpPort,
                            onValueChange = { viewModel.updateServerIpPort(it) },
                            label = { Text("عنوان الخادم (IP:Port)") },
                            singleLine = true,
                            enabled = !uiState.isStreaming,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("camera_ip_input"),
                        )

                        OutlinedTextField(
                            value = uiState.cameraName,
                            onValueChange = { viewModel.updateCameraName(it) },
                            label = { Text("اسم هذه الكاميرا") },
                            singleLine = true,
                            enabled = !uiState.isStreaming,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("camera_name_input"),
                        )

                        // Channel Slot Picker (1..4)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "اختر رقم القناة (1 – 4):",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                (1..4).forEach { slot ->
                                    FilterChip(
                                        selected = uiState.selectedSlot == slot,
                                        onClick = { if (!uiState.isStreaming) viewModel.updateSelectedSlot(slot) },
                                        enabled = !uiState.isStreaming,
                                        label = {
                                            Text(
                                                text = "قناة $slot",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("camera_slot_chip_$slot"),
                                    )
                                }
                            }
                        }

                        // Primary Connect / Disconnect Button
                        Button(
                            onClick = {
                                if (!hasCameraPermission) {
                                    permissionsLauncher.launch(PermissionHelper.cameraNodePermissions())
                                    return@Button
                                }
                                viewModel.toggleStreaming()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (uiState.isStreaming) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                contentColor = if (uiState.isStreaming) Color.White else MaterialTheme.colorScheme.onSecondary,
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("camera_stream_toggle_button"),
                        ) {
                            Icon(
                                imageVector = if (uiState.isStreaming) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (uiState.isStreaming) "إيقاف البث" else "بدء الاتصال والبث",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
            }
        }

        // Battery-Saving OLED Black Dim Screen Overlay (keeps CameraX & streaming alive!)
        if (uiState.dimModeEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { viewModel.toggleDimMode(false) },
                        )
                    }
                    .testTag("battery_dim_overlay"),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsingStatusDot(
                        color = if (uiState.isStreaming) Color(0xFF0A4D38) else Color(0xFF222222),
                        sizeDp = 10,
                    )
                    Text(
                        text = if (uiState.isStreaming) "وضع توفير البطارية • البث مستمر" else "وضع الشاشة الخافتة",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF334155),
                    )
                    Text(
                        text = "انقر مرتين لإعادة إضاءة الشاشة",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF1E293B),
                    )
                }
            }
        }
    }

    if (showPermissionRationale) {
        PermissionRationaleDialog(
            title = "صلاحيات الكاميرا والميكروفون",
            message = "يحتاج وضع كاميرا المراقبة إلى الوصول للكاميرا لبث الفيديو المباشر ومسح رمز QR، والميكروفون عند تفعيل البث الصوتي المحلي.",
            onConfirm = {
                showPermissionRationale = false
                permissionsLauncher.launch(PermissionHelper.cameraNodePermissions())
            },
            onDismiss = { showPermissionRationale = false },
        )
    }
}

@Composable
private fun CameraControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (active) activeColor.copy(alpha = 0.16f) else Color.Transparent,
        border = if (active) BorderStroke(1.dp, activeColor.copy(alpha = 0.5f)) else null,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
@Suppress("DEPRECATION")
private fun CameraXStreamPreview(
    useFrontCamera: Boolean,
    qrScannerMode: Boolean,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCameraBound: (Camera?) -> Unit,
    onFrameAvailable: (androidx.camera.core.ImageProxy) -> Unit,
    onQrDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember { BarcodeScanning.getClient() }
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { analysisExecutor.shutdown() }
            runCatching { barcodeScanner.close() }
        }
    }

    LaunchedEffect(useFrontCamera, qrScannerMode) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                runCatching {
                    val cameraProvider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setTargetResolution(Size(640, 480))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    if (qrScannerMode) {
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            val mediaImage = imageProxy.image
                            if (mediaImage != null) {
                                val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                barcodeScanner.process(input)
                                    .addOnSuccessListener { barcodes ->
                                        val firstRaw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                        if (firstRaw != null) {
                                            onQrDetected(firstRaw)
                                        }
                                    }
                                    .addOnCompleteListener {
                                        imageProxy.close()
                                    }
                            } else {
                                imageProxy.close()
                            }
                        }
                    } else {
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            onFrameAvailable(imageProxy)
                        }
                    }

                    val selector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    cameraProvider.unbindAll()
                    val cam = cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                    onCameraBound(cam)
                }.onFailure {
                    onCameraBound(null)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}
