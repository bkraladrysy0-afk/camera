package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.LocalMonitorApp
import com.example.core.AppConstants
import com.example.core.PermissionHelper
import com.example.network.CameraSlotState
import com.example.ui.components.LtrMonoText
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.PremiumBadgePill
import com.example.ui.components.PulsingStatusDot
import com.example.ui.viewmodel.MonitorViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    onBack: () -> Unit,
    onOpenPremium: () -> Unit,
    viewModel: MonitorViewModel = viewModel(),
) {
    val context = LocalContext.current
    val app = context.applicationContext as LocalMonitorApp
    val uiState by viewModel.uiState.collectAsState()
    val licenseState by viewModel.licenseState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showHotspotRationale by remember { mutableStateOf(false) }

    val hotspotPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val ok = grants.values.all { it }
        viewModel.startMonitorHub(hasHotspotPermission = ok)
        if (!ok) {
            Toast.makeText(context, "يمكنك تشغيل نقطة الاتصال يدوياً من الإعدادات", Toast.LENGTH_LONG).show()
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { }

    LaunchedEffect(Unit) {
        val hasHotspot = PermissionHelper.hasAll(context, PermissionHelper.monitorHotspotPermissions())
        viewModel.startMonitorHub(hasHotspotPermission = hasHotspot)
        if (!hasHotspot) {
            showHotspotRationale = true
        }
        val storageNeeded = PermissionHelper.legacyStoragePermissionsIfNeeded()
        if (storageNeeded.isNotEmpty() && !PermissionHelper.hasAll(context, storageNeeded)) {
            storagePermissionLauncher.launch(storageNeeded)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(enabled = uiState.fullscreenSlot != null) {
        viewModel.closeFullscreen()
    }

    val maxAllowed = if (licenseState.isPremium) AppConstants.PREMIUM_MAX_CAMERAS else AppConstants.FREE_MAX_CAMERAS
    val activeCount = uiState.slots.count { it.isConnected && it.slot <= maxAllowed }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("شاشة المراقبة", style = MaterialTheme.typography.titleLarge)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PulsingStatusDot(
                                color = if (uiState.isServerRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                sizeDp = 7,
                            )
                            Text(
                                text = "متصل: $activeCount / $maxAllowed كاميرات",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("monitor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    PremiumBadgePill(
                        isPremium = licenseState.isPremium,
                        onClick = onOpenPremium,
                        modifier = Modifier.padding(end = 8.dp),
                    )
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
            // Active Alarm Stop Bar (instant stop control)
            AnimatedVisibility(visible = uiState.isAlarmPlaying) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.error,
                    border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("alarm_active_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = Color.White,
                            )
                            Text(
                                text = "الإنذار الصوتي قيد التشغيل!",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                            )
                        }
                        Button(
                            onClick = { viewModel.stopAlarm() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("stop_alarm_button"),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إيقاف الإنذار", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Person / Object Detection Live Banner
            AnimatedVisibility(visible = uiState.lastDetectionBanner != null) {
                uiState.lastDetectionBanner?.let { banner ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (banner.isPerson) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        border = BorderStroke(
                            1.5.dp,
                            if (banner.isPerson) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detection_alert_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (banner.isPerson) Icons.Rounded.PersonSearch else Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = if (banner.isPerson) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                text = banner.message,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (banner.isPerson) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                            )
                        }
                    }
                }
            }

            // Motion Alert Live Banner
            AnimatedVisibility(visible = uiState.lastMotionBanner != null) {
                uiState.lastMotionBanner?.let { event ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "تم رصد حركة في ${event.cameraName} (قناة ${event.slot})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            // Global Grid Action Bar
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { viewModel.toggleGridRecording() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (uiState.isRecordingGrid) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            contentColor = if (uiState.isRecordingGrid) {
                                Color.White
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("record_all_button"),
                    ) {
                        Icon(
                            imageVector = if (uiState.isRecordingGrid) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (uiState.isRecordingGrid) "إيقاف تسجيل الكل" else "تسجيل الكل (4)",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }

                    OutlinedButton(
                        onClick = { viewModel.takeGridSnapshot() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("snapshot_all_button"),
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("لقطة الشبكة", maxLines = 1)
                    }
                }
            }

            // Smart Alarm & Smart Limited Capture Controls Strip
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = uiState.smartAlarmEnabled,
                            onClick = { viewModel.toggleSmartAlarmEnabled() },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (uiState.smartAlarmEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = if (uiState.smartAlarmEnabled) "إنذار صوتي: مفعّل" else "إنذار صوتي: مكتوم",
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("smart_alarm_toggle_chip"),
                        )
                        FilterChip(
                            selected = uiState.smartCaptureEnabled,
                            onClick = { viewModel.toggleSmartCaptureEnabled() },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = "التقاط ذكي (${uiState.smartCaptureTotalCount})",
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.secondary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("smart_capture_toggle_chip"),
                        )
                    }
                    if (uiState.lastSmartCaptureSummary != null) {
                        Text(
                            text = "آخر التقاط ذكي: ${uiState.lastSmartCaptureSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (uiState.alarmAssetMissing && uiState.smartAlarmEnabled) {
                        Text(
                            text = "ملاحظة: أضف ملف res/raw/${AppConstants.ALARM_SOUND_RES_NAME}.mp3 لتفعيل صوت الإنذار المخصص.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            // 2x2 Multi-Camera Grid
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CameraGridTile(
                        slotState = uiState.slots[0],
                        isLocked = 1 > maxAllowed,
                        isRecording = uiState.recordingSlots.contains(1),
                        isUnmuted = uiState.unmutedSlots.contains(1),
                        onExpand = { viewModel.openFullscreen(1) },
                        onSnapshot = { viewModel.takeSlotSnapshot(1) },
                        onToggleRecord = { viewModel.toggleSlotRecording(1) },
                        onToggleAudio = { viewModel.toggleSlotAudio(1) },
                        onUnlockClick = onOpenPremium,
                        modifier = Modifier.weight(1f),
                    )
                    CameraGridTile(
                        slotState = uiState.slots[1],
                        isLocked = 2 > maxAllowed,
                        isRecording = uiState.recordingSlots.contains(2),
                        isUnmuted = uiState.unmutedSlots.contains(2),
                        onExpand = { viewModel.openFullscreen(2) },
                        onSnapshot = { viewModel.takeSlotSnapshot(2) },
                        onToggleRecord = { viewModel.toggleSlotRecording(2) },
                        onToggleAudio = { viewModel.toggleSlotAudio(2) },
                        onUnlockClick = onOpenPremium,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CameraGridTile(
                        slotState = uiState.slots[2],
                        isLocked = 3 > maxAllowed,
                        isRecording = uiState.recordingSlots.contains(3),
                        isUnmuted = uiState.unmutedSlots.contains(3),
                        onExpand = { viewModel.openFullscreen(3) },
                        onSnapshot = { viewModel.takeSlotSnapshot(3) },
                        onToggleRecord = { viewModel.toggleSlotRecording(3) },
                        onToggleAudio = { viewModel.toggleSlotAudio(3) },
                        onUnlockClick = onOpenPremium,
                        modifier = Modifier.weight(1f),
                    )
                    CameraGridTile(
                        slotState = uiState.slots[3],
                        isLocked = 4 > maxAllowed,
                        isRecording = uiState.recordingSlots.contains(4),
                        isUnmuted = uiState.unmutedSlots.contains(4),
                        onExpand = { viewModel.openFullscreen(4) },
                        onSnapshot = { viewModel.takeSlotSnapshot(4) },
                        onToggleRecord = { viewModel.toggleSlotRecording(4) },
                        onToggleAudio = { viewModel.toggleSlotAudio(4) },
                        onUnlockClick = onOpenPremium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Collapsible Hotspot / Local Connection Info + QR Code Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (uiState.hotspotInfo.isActive) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleConnectionPanel() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (uiState.hotspotInfo.isActive) Icons.Rounded.WifiTethering else Icons.Rounded.Router,
                                contentDescription = null,
                                tint = if (uiState.hotspotInfo.isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                            )
                            Column {
                                Text(
                                    text = "معلومات الاتصال المحلي ورمز QR",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (uiState.hotspotInfo.isActive) {
                                        "نقطة الاتصال نشطة • جاهز للربط"
                                    } else {
                                        "الخادم يعمل محلياً على المنفذ ${uiState.boundPort}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (uiState.showConnectionPanel) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "إظهار أو إخفاء بيانات الاتصال",
                        )
                    }

                    AnimatedVisibility(visible = uiState.showConnectionPanel) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (uiState.hotspotInfo.statusMessage.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = uiState.hotspotInfo.statusMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Credentials Column
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ConnectionInfoRow(
                                        label = "عنوان الخادم (IP)",
                                        value = "${uiState.hotspotInfo.localIp}:${uiState.boundPort}",
                                        highlight = true,
                                    )
                                    ConnectionInfoRow(
                                        label = "اسم الشبكة (SSID)",
                                        value = uiState.hotspotInfo.ssid.ifBlank { "نفس شبكة الواي فاي" },
                                    )
                                    ConnectionInfoRow(
                                        label = "كلمة المرور",
                                        value = uiState.hotspotInfo.password.ifBlank { "حسب إعدادات الراوتر" },
                                    )
                                }

                                // QR Code Box
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color(0xFFF1F5F9),
                                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                        modifier = Modifier.size(122.dp),
                                    ) {
                                        val qr = uiState.qrBitmap
                                        if (qr != null) {
                                            Image(
                                                bitmap = qr.asImageBitmap(),
                                                contentDescription = "رمز QR لربط هاتف الكاميرا",
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(6.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "امسح للربط الفوري",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            // Network action buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { viewModel.refreshNetworkInfo() },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("refresh_network_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تحديث IP", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(app.container.networkManager.openHotspotSettingsIntent())
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("open_hotspot_settings_button"),
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("نقطة الاتصال", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(app.container.networkManager.openWifiSettingsIntent())
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("open_wifi_settings_button"),
                                ) {
                                    Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("واي فاي", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }

    // Fullscreen Camera Modal with Pinch-to-Zoom & Pan
    uiState.fullscreenSlot?.let { slotNum ->
        val slotState = uiState.slots.getOrNull(slotNum - 1) ?: CameraSlotState(slot = slotNum)
        FullscreenCameraDialog(
            slotState = slotState,
            isRecording = uiState.recordingSlots.contains(slotNum),
            isUnmuted = uiState.unmutedSlots.contains(slotNum),
            onSnapshot = { viewModel.takeSlotSnapshot(slotNum) },
            onToggleRecord = { viewModel.toggleSlotRecording(slotNum) },
            onToggleAudio = { viewModel.toggleSlotAudio(slotNum) },
            onDismiss = { viewModel.closeFullscreen() },
        )
    }

    if (showHotspotRationale) {
        PermissionRationaleDialog(
            title = "تفعيل نقطة الاتصال المحلية",
            message = "لتشغيل نقطة اتصال محلية بدون إنترنت وربط هواتف الكاميرا تلقائياً، يحتاج النظام إلى صلاحية الأجهزة القريبة والموقع. يمكنك أيضاً تخطي ذلك واستخدام نفس شبكة الواي فاي.",
            onConfirm = {
                showHotspotRationale = false
                hotspotPermissionsLauncher.launch(PermissionHelper.monitorHotspotPermissions())
            },
            onDismiss = {
                showHotspotRationale = false
                viewModel.startMonitorHub(hasHotspotPermission = false)
            },
        )
    }
}

@Composable
private fun ConnectionInfoRow(
    label: String,
    value: String,
    highlight: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (highlight || value.any { it.isDigit() } && !value.any { it in '\u0600'..'\u06FF' }) {
            LtrMonoText(
                text = value,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontSize = if (highlight) 14.sp else 12.sp,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            )
        } else {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CameraGridTile(
    slotState: CameraSlotState,
    isLocked: Boolean,
    isRecording: Boolean,
    isUnmuted: Boolean,
    onExpand: () -> Unit,
    onSnapshot: () -> Unit,
    onToggleRecord: () -> Unit,
    onToggleAudio: () -> Unit,
    onUnlockClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionPulse = rememberInfiniteTransition(label = "motion_border")
    val borderAlpha by if (slotState.motionDetected) {
        motionPulse.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
            label = "border_alpha",
        )
    } else {
        motionPulse.animateFloat(1f, 1f, infiniteRepeatable(tween(1000)), label = "static_alpha")
    }

    val borderColor = when {
        isLocked -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        slotState.motionDetected -> MaterialTheme.colorScheme.error.copy(alpha = borderAlpha)
        isRecording -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
        slotState.isConnected -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (slotState.motionDetected) 2.5.dp else 1.dp, borderColor),
        modifier = modifier
            .aspectRatio(4f / 3.4f)
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (isLocked) onUnlockClick() else onExpand()
            }
            .testTag("camera_tile_${slotState.slot}"),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                isLocked -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.tertiaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "مقفل لبريميوم",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "قناة ${slotState.slot} — بريميوم",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "انقر لترقية وفتح 4 كاميرات",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                slotState.isConnected && slotState.frame != null && !slotState.frame.isRecycled -> {
                    Image(
                        bitmap = slotState.frame.asImageBitmap(),
                        contentDescription = slotState.cameraName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideocamOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "بانتظار الكاميرا ${slotState.slot}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            // Top overlay chips
            if (!isLocked) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xCC060B14),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PulsingStatusDot(
                                color = when {
                                    isRecording -> MaterialTheme.colorScheme.error
                                    slotState.isConnected -> MaterialTheme.colorScheme.secondary
                                    else -> Color(0xFF64748B)
                                },
                                isPulsing = slotState.isConnected || isRecording,
                                sizeDp = 6,
                            )
                            Text(
                                text = slotState.cameraName,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (slotState.isConnected) {
                        val badgeText = when {
                            slotState.personDetected -> "شخص!"
                            slotState.objectDetected -> "جسم!"
                            slotState.motionDetected -> "حركة!"
                            else -> null
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = when {
                                slotState.personDetected || slotState.motionDetected -> MaterialTheme.colorScheme.error
                                slotState.objectDetected -> MaterialTheme.colorScheme.tertiary
                                else -> Color(0xCC060B14)
                            },
                        ) {
                            if (badgeText != null) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (slotState.objectDetected && !slotState.personDetected) {
                                        MaterialTheme.colorScheme.onTertiary
                                    } else {
                                        Color.White
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            } else {
                                LtrMonoText(
                                    text = "${slotState.fps} FPS",
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontSize = 9.sp,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                // Bottom quick controls (48dp touch targets preserved inside IconButton)
                if (slotState.isConnected) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color(0xB8060B14)),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onToggleRecord) {
                            Icon(
                                imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                                contentDescription = if (isRecording) "إيقاف التسجيل" else "تسجيل فيديو",
                                tint = if (isRecording) MaterialTheme.colorScheme.error else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onSnapshot) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = "لقطة صورة",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onToggleAudio) {
                            Icon(
                                imageVector = if (isUnmuted) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = if (isUnmuted) "كتم الصوت" else "تشغيل الصوت",
                                tint = if (isUnmuted) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            } else {
                // Premium corner chip on locked slot
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WorkspacePremium,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FullscreenCameraDialog(
    slotState: CameraSlotState,
    isRecording: Boolean,
    isUnmuted: Boolean,
    onSnapshot: () -> Unit,
    onToggleRecord: () -> Unit,
    onToggleAudio: () -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (slotState.frame != null && !slotState.frame.isRecycled) {
                Image(
                    bitmap = slotState.frame.asImageBitmap(),
                    contentDescription = slotState.cameraName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    scale = 1f
                                    offset = Offset.Zero
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = newScale
                                offset = if (newScale > 1f) {
                                    Offset(
                                        (offset.x + pan.x).coerceIn(-600f * newScale, 600f * newScale),
                                        (offset.y + pan.y).coerceIn(-600f * newScale, 600f * newScale),
                                    )
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = Color.Gray,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("لا يوجد بث مباشر حالياً", color = Color.LightGray)
                }
            }

            // Top bar overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x99060B14))
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PulsingStatusDot(
                        color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    )
                    Column {
                        Text(
                            text = "${slotState.cameraName} (قناة ${slotState.slot})",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        Text(
                            text = "استخدم إصبعيك للتكبير (${String.format("%.1f", scale)}x) • نقر مزدوج لإعادة الضبط",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.LightGray,
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("fullscreen_close_button")) {
                    Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = Color.White)
                }
            }

            // Bottom control bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xB8060B14))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FullscreenActionChip(
                    icon = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                    label = if (isRecording) "إيقاف" else "تسجيل",
                    tint = if (isRecording) MaterialTheme.colorScheme.error else Color.White,
                    onClick = onToggleRecord,
                )
                FullscreenActionChip(
                    icon = Icons.Rounded.PhotoCamera,
                    label = "لقطة صورة",
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onSnapshot,
                )
                FullscreenActionChip(
                    icon = if (isUnmuted) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                    label = if (isUnmuted) "كتم الصوت" else "سماع الصوت",
                    tint = if (isUnmuted) MaterialTheme.colorScheme.secondary else Color.White,
                    onClick = onToggleAudio,
                )
                FullscreenActionChip(
                    icon = Icons.Rounded.Fullscreen,
                    label = "إعادة ضبط",
                    tint = Color.LightGray,
                    onClick = {
                        scale = 1f
                        offset = Offset.Zero
                    },
                )
            }
        }
    }
}

@Composable
private fun FullscreenActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xCC142033),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}
