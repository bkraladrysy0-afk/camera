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
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.AppConstants
import com.example.core.PermissionHelper
import com.example.security.LicenseState
import com.example.security.PremiumLicenseManager
import com.example.ui.components.LtrMonoText
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.PulsingStatusDot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PremiumScreen(
    licenseState: LicenseState,
    licenseManager: PremiumLicenseManager,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var phoneInput by remember(licenseState.userPhone) { mutableStateOf(licenseState.userPhone) }
    var hasSmsPermission by remember { mutableStateOf(PermissionHelper.hasSmsPermissions(context)) }
    var showSmsRationale by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        hasSmsPermission = grants.values.all { it }
        if (hasSmsPermission) {
            Toast.makeText(context, "تم تفعيل الاستماع التلقائي لرسالة المطور بنجاح", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "مطلوب منح صلاحية قراءة الرسائل للتفعيل التلقائي الآمن", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        hasSmsPermission = PermissionHelper.hasSmsPermissions(context)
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
                        .height(172.dp)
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
                                text = "تفعيل تلقائي آمن عبر SMS مرتبط بجهازك فقط",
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
                    // Device ID & Phone Input Card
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
                                    phoneInput = it.filter { ch -> ch.isDigit() || ch == '+' }.take(15)
                                    licenseManager.saveUserPhone(phoneInput)
                                },
                                label = { Text("رقم هاتفك للتفعيل الآمن") },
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
                                        text = "يتحقق التطبيق حصرياً من الرسائل الواردة من رقم المطور الرسمي (${AppConstants.DEVELOPER_PHONE_LOCAL}) لاستخراج رمز التفعيل وتفعيله تلقائياً بدون أي إدخال يدوي لمنع المشاركة غير المصرح بها.",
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
                            .height(56.dp)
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
                            .height(56.dp)
                            .testTag("request_premium_whatsapp_button"),
                    ) {
                        Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "انقر لطلب رمز البريميوم عبر رسالة واتساب",
                            style = MaterialTheme.typography.labelLarge,
                        )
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
                                        text = "سيتم فتح نسخة بريميوم تلقائياً فور وصول الرمز من الرقم ${AppConstants.DEVELOPER_PHONE_LOCAL} دون الحاجة لكتابته.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    // Anti-sharing notice
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "نظام حماية مشفر — الرمز مرتبط بهذا الجهاز ولا يُقبل الإدخال اليدوي",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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

                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showSmsRationale && !hasSmsPermission && !licenseState.isPremium) {
        PermissionRationaleDialog(
            title = "لماذا نحتاج صلاحية قراءة الرسائل؟",
            message = "يقرأ التطبيق فقط الرسائل الواردة من رقم المطور الرسمي (${AppConstants.DEVELOPER_PHONE_LOCAL}) للتحقق التلقائي من رمز تفعيل بريميوم وحفظه مشفراً على جهازك. لا يتم قراءة أو مشاركة أي رسائل شخصية إطلاقاً.",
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
                    text = "تم التحقق من رسالة المطور بنجاح وربط التفعيل بأمان بهذا الجهاز. يمكنك الآن استخدام 4 كاميرات متزامنة والتسجيل الكامل.",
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
