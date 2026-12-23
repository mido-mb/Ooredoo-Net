package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AirplanemodeInactive
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.service.CycleLogEntry
import com.example.system.AirplaneControlCapability
import com.example.system.AppUpdateManager
import com.example.system.UpdateCheckState
import com.example.ui.MainUiState
import com.example.ui.theme.CockpitWhite
import com.example.ui.theme.CrimsonBright
import com.example.ui.theme.CrimsonCore
import com.example.ui.theme.DeepSlateSurface
import com.example.ui.theme.ElevatedCarbonCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RecessedDialBg
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupBottomSheet(
    uiState: MainUiState,
    initialTab: Int,
    adbCommand: String,
    onDismiss: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenAirplaneSettings: () -> Unit,
    onToggleRootFallback: (Boolean) -> Unit,
    onToggleVibrate: (Boolean) -> Unit,
    onCheckForUpdates: (String) -> Unit,
    onSaveUpdateFeedUrl: (String) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onDownloadUpdate: (String) -> Unit,
    onClearLogs: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeepSlateSurface,
        contentColor = CockpitWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "الإعدادات والتحديثات",
                style = MaterialTheme.typography.headlineSmall,
                color = CockpitWhite,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))

            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = DeepSlateSurface,
                contentColor = CrimsonBright,
                divider = { HorizontalDivider(color = HairlineBorder) },
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("الصلاحيات") },
                    icon = { Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("sheet_tab_permissions"),
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("التحديثات")
                            if (uiState.updateState is UpdateCheckState.Available) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(SignalEmerald),
                                )
                            }
                        }
                    },
                    icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("sheet_tab_updates"),
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("السجل") },
                    icon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("sheet_tab_logs"),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (selectedTab) {
                0 -> PermissionsTabContent(
                    uiState = uiState,
                    adbCommand = adbCommand,
                    onRequestBatteryExemption = onRequestBatteryExemption,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onOpenAirplaneSettings = onOpenAirplaneSettings,
                    onToggleRootFallback = onToggleRootFallback,
                    onToggleVibrate = onToggleVibrate,
                )

                1 -> UpdatesTabContent(
                    feedUrl = uiState.prefs.updateFeedUrl,
                    autoCheck = uiState.prefs.autoCheckUpdates,
                    updateState = uiState.updateState,
                    onSaveFeedUrl = onSaveUpdateFeedUrl,
                    onToggleAutoCheck = onToggleAutoCheckUpdates,
                    onCheckNow = onCheckForUpdates,
                    onDownload = onDownloadUpdate,
                )

                2 -> LogsTabContent(
                    logs = uiState.service.logs,
                    onClear = onClearLogs,
                )
            }
        }
    }
}

@Composable
private fun PermissionsTabContent(
    uiState: MainUiState,
    adbCommand: String,
    onRequestBatteryExemption: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenAirplaneSettings: () -> Unit,
    onToggleRootFallback: (Boolean) -> Unit,
    onToggleVibrate: (Boolean) -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Battery optimization card
        StatusActionCard(
            icon = Icons.Rounded.BatteryChargingFull,
            title = "الوصول إلى البطارية (العمل الدائم)",
            subtitle = if (uiState.system.isBatteryExempt) {
                "مُفعّل — التطبيق مستثنى من قيود توفير الطاقة وسيبقى يعمل في الخلفية."
            } else {
                "غير مُفعّل — اضغط للسماح باستثناء البطارية حتى لا يتوقف العداد."
            },
            granted = uiState.system.isBatteryExempt,
            actionLabel = if (uiState.system.isBatteryExempt) "مُفعّل" else "سماح الآن",
            onAction = onRequestBatteryExemption,
            testTag = "sheet_battery_button",
        )

        // Notification permission card
        StatusActionCard(
            icon = Icons.Rounded.NotificationsActive,
            title = "إشعارات الخلفية",
            subtitle = if (uiState.system.hasNotificationPermission) {
                "مُفعّلة — سيظهر العداد وزر الإيقاف في شريط الإشعارات."
            } else {
                "مطلوبة لإظهار العداد الحي وزر الإيقاف أثناء عمل الخدمة."
            },
            granted = uiState.system.hasNotificationPermission,
            actionLabel = if (uiState.system.hasNotificationPermission) "مُفعّل" else "تفعيل",
            onAction = onRequestNotificationPermission,
            testTag = "sheet_notif_button",
        )

        // Airplane mode control capability card
        val directReady = uiState.system.capability != AirplaneControlCapability.ASSISTED_SETTINGS ||
            uiState.system.capability == AirplaneControlCapability.ROOT_SHELL
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElevatedCarbonCard,
            border = BorderStroke(
                1.dp,
                if (directReady) SignalEmerald.copy(alpha = 0.5f) else WarningAmber.copy(alpha = 0.45f),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (directReady) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (directReady) SignalEmerald else WarningAmber,
                    )
                    Text(
                        text = when (uiState.system.capability) {
                            AirplaneControlCapability.SECURE_SETTINGS -> "تحكم مباشر: صلاحية النظام مُفعّلة"
                            AirplaneControlCapability.ACCESSIBILITY -> "التبديل الحقيقي مُفعّل عبر إمكانية الوصول"
                            AirplaneControlCapability.ROOT_SHELL -> "وضع Root مُفعّل للتبديل التلقائي"
                            AirplaneControlCapability.ASSISTED_SETTINGS -> "مطلوب إذن إضافي لتبديل وضع الطائرة تلقائياً"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = CockpitWhite,
                    )
                }

                Text(
                    text = "أندرويد ما يسمحش لتطبيق عادي يبدّل وضع الطائرة وحدو. الحل بلا كمبيوتر وبلا Root: فعّل خدمة إمكانية الوصول تاع Ooredoo Net من الزر لتحت، وخلي زر وضع الطائرة ظاهر في اللوحة السريعة (اسحب من الأعلى). التطبيق يضغط على هذاك الزر الحقيقي كل مرة يوصل الوقت اللي خترتو (مثال: كل 5 ثواني يبدّل مرة)، ويتأكد بلي الحالة تبدلت صح. بلا هاذ التفعيل، وبلا ADB ولا Root، التطبيق ما يقدرش يبدّل وحدو وما راحش يدّعي العكس.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted,
                )

                // Copyable ADB command box
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RecessedDialBg,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = adbCommand,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                ),
                                color = CockpitWhite,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        IconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("ADB Command", adbCommand))
                                Toast.makeText(context, "تم نسخ أمر ADB", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("copy_adb_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "نسخ أمر ADB",
                                tint = CrimsonBright,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        } catch (_: Exception) {
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_accessibility_settings_button"),
                ) {
                    Text(
                        if (uiState.system.capability == AirplaneControlCapability.ACCESSIBILITY) {
                            "إمكانية الوصول مُفعّلة ✓"
                        } else {
                            "فعّل إمكانية الوصول باش يبدّل وحدو"
                        },
                        color = CockpitWhite,
                    )
                }

                OutlinedButton(
                    onClick = onOpenAirplaneSettings,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_airplane_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("فتح إعدادات وضع الطائرة", color = CockpitWhite)
                }
            }
        }

        // Toggle switches
        ToggleRowCard(
            icon = Icons.Rounded.Security,
            title = "استخدام Root للتبديل (اختياري)",
            subtitle = "يعمل فقط على الهواتف التي تحتوي على صلاحية Root",
            checked = uiState.prefs.useRootFallback,
            onCheckedChange = onToggleRootFallback,
            testTag = "toggle_root_switch",
        )

        ToggleRowCard(
            icon = Icons.Rounded.Vibration,
            title = "اهتزاز خفيف عند كل تبديل",
            subtitle = "تنبيه لمسي سريع لحظة التشغيل والإيقاف",
            checked = uiState.prefs.vibrateOnToggle,
            onCheckedChange = onToggleVibrate,
            testTag = "toggle_vibrate_switch",
        )
    }
}

@Composable
private fun UpdatesTabContent(
    feedUrl: String,
    autoCheck: Boolean,
    updateState: UpdateCheckState,
    onSaveFeedUrl: (String) -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onCheckNow: (String) -> Unit,
    onDownload: (String) -> Unit,
) {
    // Locked: always the fixed repository feed, never user-editable.
    val draftUrl = AppUpdateManager.UPDATE_FEED_URL

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Current version banner
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElevatedCarbonCard,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "الإصدار المثبّت حالياً",
                        style = MaterialTheme.typography.labelMedium,
                        color = SlateMuted,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMonoFamily,
                            ),
                            color = CockpitWhite,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = CrimsonBright,
                    modifier = Modifier.size(30.dp),
                )
            }
        }

        // Real HTTPS update feed URL input
        Text(
            text = "رابط التحديثات (ثابت ومقفل 🔒)",
            style = MaterialTheme.typography.titleSmall,
            color = CockpitWhite,
        )
        Text(
            text = "الرابط محطوط من عندنا على مستودع mido-mb/Ooredoo-Net وما يتبدّلش. التطبيق يفحص آخر إصدار من تما مباشرة.",
            style = MaterialTheme.typography.bodyMedium,
            color = SlateMuted,
        )

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
                value = draftUrl,
                onValueChange = {},
                readOnly = true,
                enabled = false,
                trailingIcon = {
                    Icon(Icons.Rounded.Lock, contentDescription = "مقفل", tint = SlateMuted)
                },
                placeholder = {
                    Text(
                        text = "https://api.github.com/repos/user/repo/releases/latest",
                        fontSize = 12.sp,
                        color = SlateDim,
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("update_feed_url_input"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { onCheckNow(draftUrl) },
                enabled = updateState !is UpdateCheckState.Checking,
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                modifier = Modifier
                    .weight(1f)
                    .testTag("check_updates_button"),
            ) {
                if (updateState is UpdateCheckState.Checking) {
                    CircularProgressIndicator(
                        color = CockpitWhite,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("التحقق الآن", color = CockpitWhite)
            }

            OutlinedButton(
                onClick = {},
                enabled = false,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.testTag("save_update_url_button"),
            ) {
                Text("مقفل 🔒", color = CockpitWhite)
            }
        }

        ToggleRowCard(
            icon = Icons.Rounded.SystemUpdate,
            title = "فحص تلقائي عند فتح التطبيق",
            subtitle = "يبحث تلقائياً من مستودع mido-mb/Ooredoo-Net عند فتح التطبيق",
            checked = autoCheck,
            onCheckedChange = onToggleAutoCheck,
            testTag = "toggle_auto_update_switch",
        )

        // Update check state card
        when (updateState) {
            is UpdateCheckState.Idle -> {
                Text(
                    text = "اضغط على «التحقق الآن» لفحص توفر إصدار جديد.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateDim,
                )
            }

            is UpdateCheckState.Checking -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ElevatedCarbonCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = CrimsonBright,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp),
                        )
                        Text("جارٍ التحقق من وجود تحديثات...", color = CockpitWhite)
                    }
                }
            }

            is UpdateCheckState.NotConfigured -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = WarningAmberContainer,
                    border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = WarningAmber)
                        Column {
                            Text("لم يتم إعداد رابط التحديثات بعد", style = MaterialTheme.typography.titleSmall, color = CockpitWhite)
                            Text(
                                text = "الإصدار الحالي v${updateState.currentVersion}. أدخل رابط HTTPS أعلاه لبدء الفحص الحقيقي.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateMuted,
                            )
                        }
                    }
                }
            }

            is UpdateCheckState.UpToDate -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SignalEmeraldContainer,
                    border = BorderStroke(1.dp, SignalEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SignalEmerald)
                        Column {
                            Text("التطبيق محدث لآخر إصدار", style = MaterialTheme.typography.titleSmall, color = CockpitWhite)
                            Text("v${updateState.currentVersion}", style = MaterialTheme.typography.bodyMedium, color = SignalEmerald)
                        }
                    }
                }
            }

            is UpdateCheckState.Available -> {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = SignalEmeraldContainer,
                    border = BorderStroke(1.5.dp, SignalEmerald),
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
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = SignalEmerald)
                            Text(
                                text = "تحديث جديد متوفر: v${updateState.info.versionName}",
                                style = MaterialTheme.typography.titleMedium,
                                color = CockpitWhite,
                            )
                        }
                        if (updateState.info.changelog.isNotBlank()) {
                            Text(
                                text = updateState.info.changelog,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SlateMuted,
                            )
                        }
                        Button(
                            onClick = { onDownload(updateState.info.downloadUrl) },
                            colors = ButtonDefaults.buttonColors(containerColor = SignalEmerald),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_update_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = Color(0xFF06251B),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "تنزيل التحديث الآن",
                                color = Color(0xFF06251B),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            is UpdateCheckState.Error -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ElevatedCarbonCard,
                    border = BorderStroke(1.dp, CrimsonBright.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = CrimsonBright)
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CockpitWhite,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogsTabContent(
    logs: List<CycleLogEntry>,
    onClear: () -> Unit,
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .padding(horizontal = 20.dp),
    ) {
        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = SlateDim,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "لا توجد عمليات تبديل بعد",
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateMuted,
                    )
                    Text(
                        text = "اضغط على الزر الأحمر الكبير لبدء الدورة وسيظهر السجل هنا.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlateDim,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "آخر ${logs.size} عملية",
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted,
                )
                TextButton(onClick = onClear, modifier = Modifier.testTag("clear_logs_button")) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = CrimsonBright)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("مسح", color = CrimsonBright)
                }
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(logs, key = { it.id }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ElevatedCarbonCard,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (entry.targetOn) {
                                    Icons.Rounded.AirplanemodeActive
                                } else {
                                    Icons.Rounded.AirplanemodeInactive
                                },
                                contentDescription = null,
                                tint = if (entry.targetOn) CrimsonBright else SignalEmerald,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (entry.targetOn) "تفعيل وضع الطائرة" else "إيقاف وضع الطائرة",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CockpitWhite,
                                )
                                Text(
                                    text = entry.note,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (entry.appliedDirectly) SignalEmerald else WarningAmber,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = timeFormatter.format(Date(entry.timestampMillis)),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = SlateDim,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ElevatedCarbonCard,
        border = BorderStroke(1.dp, if (granted) SignalEmerald.copy(alpha = 0.45f) else WarningAmber.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) SignalEmerald else WarningAmber,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = CockpitWhite)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
            }
            if (granted) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = actionLabel,
                    tint = SignalEmerald,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                    modifier = Modifier.testTag(testTag),
                ) {
                    Text(actionLabel, color = Color(0xFF1A1203), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ToggleRowCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ElevatedCarbonCard,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SlateMuted,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = CockpitWhite)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = SlateDim)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = CockpitWhite,
                    checkedTrackColor = CrimsonCore,
                ),
                modifier = Modifier.testTag(testTag),
            )
        }
    }
}
