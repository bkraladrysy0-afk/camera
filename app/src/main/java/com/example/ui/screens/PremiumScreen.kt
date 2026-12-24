package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.R
import com.example.core.AppConstants
import com.example.core.PermissionHelper
import com.example.security.ActivationDiagnostic
import com.example.security.LicenseState
import com.example.security.PremiumLicenseManager
import com.example.ui.components.LtrMonoText
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.PulsingStatusDot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PremiumScreen(
    licenseState: LicenseState,
    licenseManager: PremiumLicenseManager,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var phoneInput by remember(licenseState.userPhone) { mutableStateOf(licenseState.userPhone) }
    var manualCodeInput by remember { mutableStateOf("") }
    var manualFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var hasSmsPermission by remember { mutableStateOf(PermissionHelper.hasSmsPermissions(context)) }
    var showSmsRationale by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasSmsPermission = grants.values.all { it }
        if (hasSmsPermission) {
            Toast.makeText(context, "تم تفعيل الاستماع التلقائي لرسالة المطور بنجاح", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "مطلوب منح صلاحية قراءة الرسائل للتفعيل التلقائي عبر SMS", Toast.LENGTH_LONG).show()
        }
    }

    // Refresh license state & diagnostic log whenever screen resumes (in case SMS arrived in background)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSmsPermission = PermissionHelper.hasSmsPermissions(context)
                licenseManager.refreshState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        hasSmsPermission = PermissionHelper.hasSmsPermissions(context)
        licenseManager.refreshState()
        if (!licenseState.isPremium && !hasSmsPermission) {
            showSmsRationale = true
        }
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_premium_shield)
    } else {
        null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("نسخة بريميوم", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("premium_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Hero Banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f),
                            RoundedCornerShape(24.dp),
                        ),
                ) {
                    AsyncImage(
                        model = R.drawable.img_premium_shield,
                        contentDescription = "درع نسخة بريميوم",
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0x66060B14), Color(0xE0060B14)),
                                ),
                            ),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (licenseState.isPremium) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                            border = BorderStroke(
                                1.dp,
                                if (licenseState.isPremium) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (licenseState.isPremium) Icons.Rounded.Verified else Icons.Rounded.WorkspacePremium,
                                    contentDescription = null,
                                    tint = if (licenseState.isPremium) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (licenseState.isPremium) "الحالة: مفعلة على هذا الجهاز" else "الترقية الاحترافية",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (licenseState.isPremium) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        }
                        Column {
                            Text(
                                text = if (licenseState.isPremium) "نسخة بريميوم مفعلة" else "افتح قوة 4 كاميرات متزامنة",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "تفعيل تلقائي عبر SMS من ${AppConstants.DEVELOPER_PHONE_LOCAL} أو إدخال يدوي احتياطي",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Features Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "مزايا نسخة بريميوم",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        PremiumFeatureRow(Icons.Rounded.GridView, "فتح القناتين 3 و 4 لعرض 4 كاميرات مباشرة معاً")
                        PremiumFeatureRow(Icons.Rounded.Videocam, "تسجيل فيديو كامل للشبكة (4 شاشات) بدقة عالية")
                        PremiumFeatureRow(Icons.Rounded.NotificationsActive, "تنبيهات اكتشاف الحركة الفورية لجميع القنوات")
                        PremiumFeatureRow(Icons.Rounded.Mic, "مراقبة صوتية مستقلة مع كتم/تفعيل لكل كاميرا")
                        PremiumFeatureRow(Icons.Rounded.AllInclusive, "تفعيل دائم بدون إنترنت مرتبط بمعرف جهازك")
                    }
                }

                if (!licenseState.isPremium) {
                    // Device ID & Registered Phone Card
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "معرف جهازك الفريد",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    LtrMonoText(
                                        text = licenseState.deviceId,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = phoneInput,
                                onValueChange = {
                                    phoneInput = licenseManager.normalizeDigitsToEnglish(it)
                                        .filter { ch -> ch.isDigit() || ch == '+' }.take(15)
                                    licenseManager.saveUserPhone(phoneInput)
                                },
                                label = { Text("رقم هاتفك المسجّل") },
                                placeholder = { Text("مثال: 717183824") },
                                leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("premium_phone_input"),
                            )

                            // SMS Permission & Privacy Notice
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (hasSmsPermission) {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (hasSmsPermission) {
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (hasSmsPermission) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                                            contentDescription = null,
                                            tint = if (hasSmsPermission) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = if (hasSmsPermission) {
                                                "الاستماع التلقائي لرسالة المطور مفعل"
                                            } else {
                                                "صلاحية قراءة الرسائل مطلوبة للتفعيل التلقائي"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    Text(
                                        text = "يقرأ التطبيق تلقائياً رمز BKR-XXXX-XXXX من الرسائل الواردة من رقم المطور (${AppConstants.DEVELOPER_PHONE_LOCAL}) عبر مطابقة آخر 9 أرقام وبصمة SHA-256.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (!hasSmsPermission) {
                                        OutlinedButton(
                                            onClick = {
                                                smsPermissionLauncher.launch(PermissionHelper.smsActivationPermissions())
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("grant_sms_permission_button"),
                                        ) {
                                            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("منح صلاحية استقبال رسائل التفعيل")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Two Prominent Request Buttons
                    Button(
                        onClick = {
                            if (phoneInput.isNotBlank()) licenseManager.saveUserPhone(phoneInput)
                            licenseManager.markWaitingForSms(true)
                            launchSafeIntent(context, licenseManager.buildSmsRequestIntent(), "تعذر فتح تطبيق الرسائل")
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("request_premium_sms_button"),
                    ) {
                        Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "انقر لطلب رمز البريميوم عبر رسالة نصية",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    Button(
                        onClick = {
                            if (phoneInput.isNotBlank()) licenseManager.saveUserPhone(phoneInput)
                            licenseManager.markWaitingForSms(true)
                            launchSafeIntent(context, licenseManager.buildWhatsAppRequestIntent(), "يرجى التأكد من تثبيت واتساب على جهازك")
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("request_premium_whatsapp_button"),
                    ) {
                        Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "انقر لطلب رمز البريميوم عبر رسالة واتساب",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }

                    // Manual Code Activation Fallback Card (uses exact same SHA-256 verifier)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "تفعيل احتياطي بإدخال الرمز يدوياً",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Text(
                                text = "في حال لم تصل رسالة SMS تلقائياً، يمكنك إدخال رمز التفعيل بصيغة BKR-XXXX-XXXX هنا. يخضع الرمز لنفس التحقق الأمني ويُمنع إعادة استخدامه على نفس الجهاز.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            OutlinedTextField(
                                value = manualCodeInput,
                                onValueChange = { raw ->
                                    manualCodeInput = licenseManager.normalizeDigitsToEnglish(raw)
                                        .uppercase(Locale.US)
                                        .filter { it.isLetterOrDigit() || it == '-' }
                                        .take(16)
                                    manualFeedback = null
                                },
                                label = { Text("رمز التفعيل (BKR-XXXX-XXXX)") },
                                placeholder = { Text("BKR-XXXX-XXXX") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Characters,
                                    keyboardType = KeyboardType.Ascii,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manual_activation_code_input"),
                            )

                            AnimatedVisibility(visible = manualFeedback != null) {
                                manualFeedback?.let { (ok, text) ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (ok) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.errorContainer
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (ok) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            },
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    when (val res = licenseManager.tryActivateManually(manualCodeInput)) {
                                        PremiumLicenseManager.ActivationResult.Success -> {
                                            manualCodeInput = ""
                                            manualFeedback = true to "تم التفعيل بنجاح!"
                                        }
                                        PremiumLicenseManager.ActivationResult.AlreadyUsed -> {
                                            manualFeedback = false to "هذا الرمز مستخدم مسبقاً على هذا الجهاز."
                                        }
                                        PremiumLicenseManager.ActivationResult.AlreadyPremium -> {
                                            manualFeedback = true to "النسخة الاحترافية مفعلة مسبقاً."
                                        }
                                        else -> {
                                            manualFeedback = false to "الرمز غير صحيح أو لا يطابق صيغة BKR-XXXX-XXXX."
                                        }
                                    }
                                },
                                enabled = manualCodeInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("manual_activate_button"),
                            ) {
                                Text("تحقق وتفعيل الرمز", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    // Live waiting status indicator
                    AnimatedVisibility(visible = licenseState.isWaitingForSms || hasSmsPermission) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PulsingStatusDot(color = MaterialTheme.colorScheme.primary, sizeDp = 12)
                                Column {
                                    Text(
                                        text = "بانتظار رسالة التفعيل التلقائية…",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "سيتم فتح نسخة بريميوم تلقائياً فور وصول رمز BKR-XXXX-XXXX من الرقم ${AppConstants.DEVELOPER_PHONE_LOCAL}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Already activated confirmation card
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = "تم تفعيل النسخة الاحترافية بنجاح",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                                Text(
                                    text = "جميع القنوات الأربعة والتسجيل الكامل مفتوحة الآن على جهازك.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                // Compact Diagnostic Log Card
                ActivationDiagnosticCard(
                    diagnostic = licenseState.diagnostic,
                    onRefresh = { licenseManager.refreshState() },
                    onClear = { licenseManager.clearDiagnostics() },
                )

                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showSmsRationale && !hasSmsPermission && !licenseState.isPremium) {
        PermissionRationaleDialog(
            title = "لماذا نحتاج صلاحية قراءة الرسائل؟",
            message = "يقرأ التطبيق فقط الرسائل الواردة من رقم المطور الرسمي (${AppConstants.DEVELOPER_PHONE_LOCAL}) للتحقق التلقائي من رمز تفعيل بريميوم وحفظه مشفراً على جهازك.",
            onConfirm = {
                showSmsRationale = false
                smsPermissionLauncher.launch(PermissionHelper.smsActivationPermissions())
            },
            onDismiss = { showSmsRationale = false },
        )
    }

    if (licenseState.justActivated) {
        AlertDialog(
            onDismissRequest = { licenseManager.clearJustActivated() },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(44.dp),
                )
            },
            title = { Text("مبارك! تم تفعيل نسخة بريميوم") },
            text = {
                Text(
                    text = "تم التحقق من رمز التفعيل بنجاح وربطه بأمان بهذا الجهاز. يمكنك الآن استخدام 4 كاميرات متزامنة والتسجيل الكامل.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        licenseManager.clearJustActivated()
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.testTag("premium_unlocked_ok_button"),
                ) {
                    Text("بدء الاستخدام الآن")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        )
    }
}

@Composable
private fun ActivationDiagnosticCard(
    diagnostic: ActivationDiagnostic,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    val timeText = remember(diagnostic.timestampMs) {
        if (diagnostic.timestampMs > 0L) {
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(diagnostic.timestampMs))
        } else {
            "—"
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diagnostic_log_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "سجل التشخيص للتفعيل",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("diag_refresh_button")) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "تحديث التشخيص",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onClear, modifier = Modifier.testTag("diag_clear_button")) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "مسح السجل",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            DiagnosticRow(
                label = "التقاط رسالة SMS:",
                value = if (diagnostic.hasCapturedSms) "نعم ✓" else "لا",
                valueColor = if (diagnostic.hasCapturedSms) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DiagnosticRow(
                label = "مصدر آخر محاولة:",
                value = diagnostic.lastSource,
            )
            DiagnosticRow(
                label = "المرسل المطبّع (آخر 9 أرقام):",
                value = diagnostic.lastNormalizedSender.ifBlank { "—" },
                mono = true,
                valueColor = when (diagnostic.senderMatched) {
                    true -> MaterialTheme.colorScheme.secondary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            DiagnosticRow(
                label = "تطابق رقم المرسل:",
                value = when (diagnostic.senderMatched) {
                    true -> "مطابق ✓"
                    false -> "غير مطابق ✗"
                    null -> "—"
                },
                valueColor = when (diagnostic.senderMatched) {
                    true -> MaterialTheme.colorScheme.secondary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            DiagnosticRow(
                label = "بصمة SHA-256 (بادئة):",
                value = diagnostic.computedHashPrefix.ifBlank { "—" },
                mono = true,
            )
            DiagnosticRow(
                label = "تطابق الهاش:",
                value = when (diagnostic.hashMatched) {
                    true -> "مطابق ✓"
                    false -> "غير مطابق ✗"
                    null -> "—"
                },
                valueColor = when (diagnostic.hashMatched) {
                    true -> MaterialTheme.colorScheme.secondary
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            DiagnosticRow(
                label = "الوقت:",
                value = timeText,
                mono = true,
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = diagnostic.resultSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    mono: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (mono) {
            LtrMonoText(text = value, color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        } else {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = valueColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun PremiumFeatureRow(icon: ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.tertiaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun launchSafeIntent(context: Context, intent: android.content.Intent, errorMessage: String) {
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, errorMessage, Toast.LENGTH_SHORT).show()
    }
}
