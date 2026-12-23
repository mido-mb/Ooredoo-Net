package com.example

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.service.AirplaneCycleService
import com.example.system.AirplaneControlCapability
import com.example.system.UpdateCheckState
import com.example.ui.DurationTarget
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.components.CustomDurationPickerDialog
import com.example.ui.components.IntervalTimerPanel
import com.example.ui.components.RadarAirplaneButton
import com.example.ui.components.PermissionsOnboardingDialog; import com.example.ui.components.SetupBottomSheet
import com.example.ui.theme.AirplaneCyclerTheme
import com.example.ui.theme.CockpitWhite
import com.example.ui.theme.CrimsonBright
import com.example.ui.theme.CrimsonCore
import com.example.ui.theme.DeepSlateSurface
import com.example.ui.theme.ElevatedCarbonCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SignalEmeraldContainer
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer

class MainActivity : ComponentActivity() {
    override fun onStart() { super.onStart(); AirplaneCycleService.uiVisible = true }
    override fun onStop() { AirplaneCycleService.uiVisible = false; super.onStop() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AirplaneCyclerTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MidoSplash { AirplaneCyclerApp() }
                }
            }
        }
    }
}

@Composable
private fun AirplaneCyclerApp(
    viewModel: MainViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val batteryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshSystemStatus()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshSystemStatus()
    }

    // Refresh permissions & real airplane state on resume
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Listen to real OS airplane mode broadcasts
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_AIRPLANE_MODE_CHANGED) {
                    viewModel.refreshSystemStatus()
                }
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED))
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
        }
    }

    val requestBatteryExemption: () -> Unit = {
        viewModel.markBatteryPromptShown()
        try {
            batteryLauncher.launch(viewModel.batteryOptimizationIntent())
        } catch (_: Exception) {
            Toast.makeText(context, "تعذّر فتح إعدادات البطارية تلقائياً", Toast.LENGTH_SHORT).show()
        }
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val handleMainButtonClick: () -> Unit = {
        if (!uiState.service.isRunning &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !uiState.system.hasNotificationPermission
        ) {
            // Ask for notification permission politely so live countdown stays visible
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.toggleCycling()
    }

    PermissionsOnboardingDialog(system = uiState.system, onRequestNotifications = requestNotifications, onOpenNotificationSettings = { try { context.startActivity(viewModel.notificationSettingsIntent()) } catch (_: Exception) { Toast.makeText(context, "تعذّر فتح إعدادات الإشعارات", Toast.LENGTH_SHORT).show() } }, onRequestBatteryExemption = requestBatteryExemption, onOpenBatterySettings = { try { context.startActivity(viewModel.batterySettingsIntent()) } catch (_: Exception) { Toast.makeText(context, "تعذّر فتح إعدادات البطارية", Toast.LENGTH_SHORT).show() } }, onOpenBackgroundSettings = { try { context.startActivity(viewModel.appDetailsIntent()) } catch (_: Exception) { Toast.makeText(context, "تعذّر فتح إعدادات التطبيق", Toast.LENGTH_SHORT).show() } }, onOpenAccessibilitySettings = { try { context.startActivity(viewModel.accessibilitySettingsIntent()) } catch (_: Exception) { Toast.makeText(context, "تعذّر فتح إعدادات إمكانية الوصول", Toast.LENGTH_SHORT).show() } }, onRefresh = { viewModel.refreshSystemStatus() })
    if (uiState.showBatteryPromptDialog && !uiState.system.isBatteryExempt) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissBatteryPromptDialog() },
            containerColor = DeepSlateSurface,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = WarningAmber,
                    modifier = Modifier.size(32.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.battery_banner_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = CockpitWhite,
                )
            },
            text = {
                Text(
                    text = "حتى يبقى التطبيق شغالاً في الخلفية ويواصل تشغيل وإيقاف وضع الطائرة بدون توقف، اسمح له باستثناء تحسين البطارية.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SlateMuted,
                )
            },
            confirmButton = {
                Button(
                    onClick = requestBatteryExemption,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                    modifier = Modifier.testTag("battery_dialog_allow_button"),
                ) {
                    Text(stringResource(R.string.battery_grant_action), color = CockpitWhite)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissBatteryPromptDialog() },
                    modifier = Modifier.testTag("battery_dialog_later_button"),
                ) {
                    Text("لاحقاً", color = SlateMuted)
                }
            },
        )
    }

    // Custom duration picker dialog (HH:MM:SS)
    uiState.activeDialogTarget?.let { target ->
        val initialSeconds = when (target) {
            DurationTarget.SAME -> uiState.prefs.intervalOnSeconds
            DurationTarget.ON_PHASE -> uiState.prefs.intervalOnSeconds
            DurationTarget.OFF_PHASE -> uiState.prefs.intervalOffSeconds
        }
        CustomDurationPickerDialog(
            target = target,
            initialSeconds = initialSeconds,
            onDismiss = { viewModel.dismissDurationDialog() },
            onConfirm = { newSeconds ->
                when (target) {
                    DurationTarget.SAME -> viewModel.setSameIntervalSeconds(newSeconds)
                    DurationTarget.ON_PHASE -> viewModel.setIntervalOnSeconds(newSeconds)
                    DurationTarget.OFF_PHASE -> viewModel.setIntervalOffSeconds(newSeconds)
                }
                viewModel.dismissDurationDialog()
            },
        )
    }

    // Setup, Permissions, Real Updates & Logs Bottom Sheet
    if (uiState.showSetupSheet) {
        SetupBottomSheet(
            uiState = uiState,
            initialTab = uiState.setupSheetInitialTab,
            adbCommand = viewModel.adbCommand(),
            onDismiss = { viewModel.dismissSetupSheet() },
            onRequestBatteryExemption = requestBatteryExemption,
            onRequestNotificationPermission = requestNotifications,
            onOpenAirplaneSettings = {
                try {
                    context.startActivity(viewModel.airplaneSettingsIntent())
                } catch (_: Exception) {
                    Toast.makeText(context, "تعذّر فتح إعدادات وضع الطائرة", Toast.LENGTH_SHORT).show()
                }
            },
            onToggleRootFallback = { viewModel.setUseRootFallback(it) },
            onToggleVibrate = { viewModel.setVibrateOnToggle(it) },
            onCheckForUpdates = { url -> viewModel.checkForUpdates(url) },
            onSaveUpdateFeedUrl = { url ->
                viewModel.saveUpdateFeedUrl(url)
                Toast.makeText(context, "تم حفظ رابط التحديثات", Toast.LENGTH_SHORT).show()
            },
            onToggleAutoCheckUpdates = { viewModel.setAutoCheckUpdates(it) },
            onDownloadUpdate = { url ->
                val ok = viewModel.downloadUpdate(url)
                if (!ok) Toast.makeText(context, "تعذّر فتح رابط التنزيل", Toast.LENGTH_SHORT).show()
            },
            onClearLogs = { viewModel.clearLogs() },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground),
        containerColor = ObsidianBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF101520),
                            ObsidianBackground,
                            Color(0xFF07090E),
                        ),
                    ),
                )
                .padding(innerPadding),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 680.dp

                val progressFraction = if (uiState.service.isRunning && uiState.service.currentPhaseTotalMillis > 0L) {
                    (uiState.service.remainingMillis.toFloat() / uiState.service.currentPhaseTotalMillis.toFloat())
                        .coerceIn(0f, 1f)
                } else {
                    0f
                }

                if (isWide) {
                    // Adaptive tablet / landscape cockpit layout
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                    ) {
                        TopCockpitBar(
                            uiState = uiState,
                            onBatteryClick = requestBatteryExemption,
                            onUpdatesClick = { viewModel.openSetupSheet(tabIndex = 1) },
                            onSettingsClick = { viewModel.openSetupSheet(tabIndex = 0) },
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    RadarAirplaneButton(
                                        isRunning = uiState.service.isRunning,
                                        targetAirplaneOn = uiState.service.targetAirplaneOn,
                                        progressFraction = progressFraction,
                                        pulseEventId = uiState.service.pulseEventId,
                                        onClick = handleMainButtonClick,
                                        modifier = Modifier.widthIn(max = 300.dp),
                                    )
                                    ActivePhasePill(uiState = uiState)
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                IntervalTimerPanel(
                                    prefs = uiState.prefs,
                                    service = uiState.service,
                                    onStepDuration = viewModel::stepDuration,
                                    onSelectPreset = viewModel::setSameIntervalSeconds,
                                    onOpenPicker = viewModel::openDurationDialog,
                                    onToggleSplitMode = viewModel::setUseSplitIntervals,
                                )
                                BottomStatusSection(
                                    uiState = uiState,
                                    onRequestBattery = requestBatteryExemption,
                                    onOpenPermissions = { viewModel.openSetupSheet(0) },
                                    onOpenUpdates = { viewModel.openSetupSheet(1) },
                                    onDownloadUpdate = { url -> viewModel.downloadUpdate(url) },
                                )
                            }
                        }
                    }
                } else {
                    // Phone portrait layout — Hero Big Red Button centered above the adjustable Timer
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TopCockpitBar(
                            uiState = uiState,
                            onBatteryClick = requestBatteryExemption,
                            onUpdatesClick = { viewModel.openSetupSheet(tabIndex = 1) },
                            onSettingsClick = { viewModel.openSetupSheet(tabIndex = 0) },
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        // Subtle update-available ribbon ONLY when a real remote update is confirmed
                        AnimatedVisibility(
                            visible = uiState.updateState is UpdateCheckState.Available,
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            val available = uiState.updateState as? UpdateCheckState.Available
                            if (available != null) {
                                UpdateAvailableBanner(
                                    versionName = available.info.versionName,
                                    onDownload = { viewModel.downloadUpdate(available.info.downloadUrl) },
                                    modifier = Modifier.padding(bottom = 14.dp),
                                )
                            }
                        }

                        // Real system phase status pill right above the hero button
                        ActivePhasePill(uiState = uiState)

                        Spacer(modifier = Modifier.height(16.dp))

                        // HERO: Big Red Airplane Button with radar/sonar animation
                        RadarAirplaneButton(
                            isRunning = uiState.service.isRunning,
                            targetAirplaneOn = uiState.service.targetAirplaneOn,
                            progressFraction = progressFraction,
                            pulseEventId = uiState.service.pulseEventId,
                            onClick = handleMainButtonClick,
                            modifier = Modifier
                                .fillMaxWidth(0.86f)
                                .widthIn(max = 310.dp),
                        )

                        Spacer(modifier = Modifier.height(22.dp))

                        // ADJUSTABLE TIMER right below the big red button
                        IntervalTimerPanel(
                            prefs = uiState.prefs,
                            service = uiState.service,
                            onStepDuration = viewModel::stepDuration,
                            onSelectPreset = viewModel::setSameIntervalSeconds,
                            onOpenPicker = viewModel::openDurationDialog,
                            onToggleSplitMode = viewModel::setUseSplitIntervals,
                            modifier = Modifier.widthIn(max = 520.dp),
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Compact battery permission & live telemetry footer
                        BottomStatusSection(
                            uiState = uiState,
                            onRequestBattery = requestBatteryExemption,
                            onOpenPermissions = { viewModel.openSetupSheet(0) },
                            onOpenUpdates = { viewModel.openSetupSheet(1) },
                            onDownloadUpdate = { url -> viewModel.downloadUpdate(url) },
                            modifier = Modifier.widthIn(max = 520.dp),
                        )

                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TopCockpitBar(
    uiState: MainUiState,
    onBatteryClick: () -> Unit,
    onUpdatesClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    val hasUpdate = uiState.updateState is UpdateCheckState.Available

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = CockpitWhite,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (uiState.system.isSystemAirplaneOn) WarningAmber else SignalEmerald,
                        ),
                )
                Text(
                    text = if (uiState.system.isSystemAirplaneOn) {
                        stringResource(R.string.status_airplane_on)
                    } else {
                        stringResource(R.string.status_connected)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = SlateMuted,
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Battery status quick button
            IconButton(
                onClick = onBatteryClick,
                modifier = Modifier.testTag("top_battery_button"),
            ) {
                Icon(
                    imageVector = if (uiState.system.isBatteryExempt) {
                        Icons.Rounded.BatteryChargingFull
                    } else {
                        Icons.Rounded.BatteryAlert
                    },
                    contentDescription = if (uiState.system.isBatteryExempt) {
                        stringResource(R.string.battery_granted)
                    } else {
                        stringResource(R.string.battery_restricted)
                    },
                    tint = if (uiState.system.isBatteryExempt) SignalEmerald else WarningAmber,
                )
            }

            // Updates quick button
            IconButton(
                onClick = onUpdatesClick,
                modifier = Modifier.testTag("top_updates_button"),
            ) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = "التحقق من التحديثات",
                        tint = if (hasUpdate) SignalEmerald else SlateMuted,
                    )
                    if (hasUpdate) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(SignalEmerald),
                        )
                    }
                }
            }

            // Settings / Permissions / Log button
            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier.testTag("top_settings_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.settings_sheet_title),
                    tint = CockpitWhite,
                )
            }
        }
    }
}

@Composable
private fun ActivePhasePill(uiState: MainUiState) {
    val bgColor by animateColorAsState(
        targetValue = when {
            !uiState.service.isRunning -> ElevatedCarbonCard
            uiState.service.targetAirplaneOn -> CrimsonCore.copy(alpha = 0.2f)
            else -> SignalEmeraldContainer
        },
        animationSpec = tween(300),
        label = "phase_pill_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !uiState.service.isRunning -> HairlineBorder
            uiState.service.targetAirplaneOn -> CrimsonBright.copy(alpha = 0.65f)
            else -> SignalEmerald.copy(alpha = 0.65f)
        },
        animationSpec = tween(300),
        label = "phase_pill_border",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !uiState.service.isRunning -> SlateMuted
            uiState.service.targetAirplaneOn -> CrimsonBright
            else -> SignalEmerald
        },
        animationSpec = tween(300),
        label = "phase_pill_fg",
    )

    val label = when {
        !uiState.service.isRunning -> "جاهز للتشغيل"
        uiState.service.targetAirplaneOn -> "الدورة نشطة • تشغيل وضع الطائرة"
        else -> "الدورة نشطة • إيقاف وضع الطائرة"
    }

    Surface(
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (uiState.service.isRunning && !uiState.service.targetAirplaneOn) {
                    Icons.Rounded.SignalCellularAlt
                } else {
                    Icons.Rounded.AirplanemodeActive
                },
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun UpdateAvailableBanner(
    versionName: String,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onDownload)
            .testTag("home_update_banner"),
        shape = RoundedCornerShape(16.dp),
        color = SignalEmeraldContainer,
        border = BorderStroke(1.dp, SignalEmerald),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, tint = SignalEmerald)
                Text(
                    text = "تحديث جديد متوفر: v$versionName",
                    style = MaterialTheme.typography.titleSmall,
                    color = CockpitWhite,
                )
            }
            Text(
                text = "تنزيل",
                style = MaterialTheme.typography.labelLarge,
                color = SignalEmerald,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun BottomStatusSection(
    uiState: MainUiState,
    onRequestBattery: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenUpdates: () -> Unit,
    onDownloadUpdate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Live cycle stats card when running or after cycles have completed
        AnimatedVisibility(visible = uiState.service.isRunning || uiState.service.completedToggles > 0) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = DeepSlateSurface,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("عدد التبديلات", style = MaterialTheme.typography.labelSmall, color = SlateDim)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = uiState.service.completedToggles.toString(),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                                color = CockpitWhite,
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("مدة التشغيل", style = MaterialTheme.typography.labelSmall, color = SlateDim)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = AirplaneCycleService.formatDurationShort(uiState.service.elapsedMillis / 1000L),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                                color = CockpitWhite,
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text("الحالة", style = MaterialTheme.typography.labelSmall, color = SlateDim)
                        Text(
                            text = if (uiState.service.lastAppliedDirectly == true) "مباشر" else "مساعد",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (uiState.service.lastAppliedDirectly == true) SignalEmerald else WarningAmber,
                        )
                    }
                }
            }
        }

        // Battery exemption call-to-action banner (stays visible until granted!)
        if (!uiState.system.isBatteryExempt) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = WarningAmberContainer,
                border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryAlert,
                        contentDescription = null,
                        tint = WarningAmber,
                        modifier = Modifier.size(26.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.battery_banner_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = CockpitWhite,
                        )
                        Text(
                            text = stringResource(R.string.battery_banner_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = onRequestBattery,
                        colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                        modifier = Modifier.testTag("footer_battery_allow_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.battery_grant_action),
                            color = Color(0xFF1A1203),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        } else {
            // Subtle battery-ok & permission summary pill
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElevatedCarbonCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenPermissions),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.battery_granted),
                            style = MaterialTheme.typography.labelMedium,
                            color = SignalEmerald,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val direct = uiState.system.capability != AirplaneControlCapability.ASSISTED_SETTINGS
                        Icon(
                            imageVector = if (direct) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = if (direct) SignalEmerald else WarningAmber,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = if (direct) "تبديل مباشر جاهز" else "إعداد التبديل",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (direct) CockpitWhite else WarningAmber,
                        )
                    }
                }
            }
        }

        Surface(shape = RoundedCornerShape(14.dp), color = WarningAmberContainer, modifier = Modifier.fillMaxWidth()) {
            Text(text = "باش نكونو واضحين: بطريقة إمكانية الوصول، التطبيق يخدم في الخلفية بصح يفتح اللوحة السريعة في كل تبديل، يعني راح تشوفها قدامك وتقدر تقاطعك بصرياً وانت تستعمل الهاتف. التبديل الصامت 100% بلا ما يبان يحتاج صلاحية خاصة (WRITE_SECURE_SETTINGS) ولا Root. وإذا كانت الشاشة مقفلة، الضغطة تقدر تفشل: التطبيق ما يحسبهاش دورة، يقولك السبب، ويعاود المحاولة وحدو.", style = MaterialTheme.typography.bodyMedium, color = CockpitWhite, modifier = Modifier.padding(14.dp))
        }

        // Compact update footer link for discoverability
        val avail = uiState.updateState as? UpdateCheckState.Available
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = DeepSlateSurface,
            border = BorderStroke(1.dp, if (avail != null) SignalEmerald else HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (avail != null) onDownloadUpdate(avail.info.downloadUrl) else onOpenUpdates()
                }
                .testTag("footer_updates_row"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (avail != null) Icons.Rounded.Download else Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = if (avail != null) SignalEmerald else SlateMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (avail != null) {
                            "تنزيل التحديث الجديد v${avail.info.versionName}"
                        } else {
                            "تحديث التطبيق (الإصدار v${BuildConfig.VERSION_NAME})"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (avail != null) SignalEmerald else SlateMuted,
                    )
                }
                Text(
                    text = if (avail != null) "تنزيل" else "فحص",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (avail != null) SignalEmerald else CrimsonBright,
                )
            }
        }
    }
}
