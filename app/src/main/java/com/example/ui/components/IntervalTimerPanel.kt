package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CyclerPreferences
import com.example.service.AirplaneCycleService
import com.example.service.CycleServiceState
import com.example.ui.DurationTarget
import com.example.ui.theme.CockpitWhite
import com.example.ui.theme.CrimsonBright
import com.example.ui.theme.CrimsonCore
import com.example.ui.theme.DeepSlateSurface
import com.example.ui.theme.ElevatedCarbonCard
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.HairlineBorderStrong
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RecessedDialBg
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateDim
import com.example.ui.theme.SlateMuted

private val QUICK_PRESETS = listOf(
    3 to "3 ث",
    5 to "5 ث",
    10 to "10 ث",
    30 to "30 ث",
    60 to "1 د",
    300 to "5 د",
    600 to "10 د",
)

@Composable
fun IntervalTimerPanel(
    prefs: CyclerPreferences,
    service: CycleServiceState,
    onStepDuration: (DurationTarget, Int) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onOpenPicker: (DurationTarget) -> Unit,
    onToggleSplitMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeAccent by animateColorAsState(
        targetValue = when {
            !service.isRunning -> HairlineBorderStrong
            service.targetAirplaneOn -> CrimsonCore.copy(alpha = 0.75f)
            else -> SignalEmerald.copy(alpha = 0.75f)
        },
        animationSpec = tween(320),
        label = "panel_border_accent",
    )

    val liveDisplaySeconds = ((service.remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
    val mainClockSeconds = if (service.isRunning) liveDisplaySeconds else prefs.intervalOnSeconds.toLong()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = DeepSlateSurface,
        border = BorderStroke(1.dp, activeAccent),
        tonalElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header row: Timer icon + label + split toggle pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Timer,
                        contentDescription = null,
                        tint = if (service.isRunning) {
                            if (service.targetAirplaneOn) CrimsonBright else SignalEmerald
                        } else {
                            SlateMuted
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (service.isRunning) {
                            if (service.targetAirplaneOn) {
                                "العد التنازلي قبل الإيقاف"
                            } else {
                                "العد التنازلي قبل التشغيل"
                            }
                        } else {
                            stringResource(R.string.interval_section_title)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateMuted,
                    )
                }

                // Same / Split mode pill (48dp touch height preserved via FilterChip)
                FilterChip(
                    selected = prefs.useSplitIntervals,
                    onClick = { onToggleSplitMode(!prefs.useSplitIntervals) },
                    label = {
                        Text(
                            text = if (prefs.useSplitIntervals) {
                                stringResource(R.string.interval_split_mode)
                            } else {
                                stringResource(R.string.interval_same_mode)
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = ElevatedCarbonCard,
                        labelColor = SlateMuted,
                        selectedContainerColor = CrimsonCore.copy(alpha = 0.22f),
                        selectedLabelColor = CockpitWhite,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = prefs.useSplitIntervals,
                        borderColor = HairlineBorder,
                        selectedBorderColor = CrimsonCore.copy(alpha = 0.65f),
                    ),
                    modifier = Modifier.testTag("split_mode_toggle"),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Main Digital Readout + Steppers when using unified interval (or live countdown)
            if (!prefs.useSplitIntervals || service.isRunning) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = RecessedDialBg,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val target = if (prefs.useSplitIntervals && service.isRunning) {
                            if (service.targetAirplaneOn) DurationTarget.ON_PHASE else DurationTarget.OFF_PHASE
                        } else {
                            DurationTarget.SAME
                        }

                        // Stepper Minus
                        Surface(
                            shape = CircleShape,
                            color = ElevatedCarbonCard,
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.testTag("timer_minus_button"),
                        ) {
                            IconButton(
                                onClick = { onStepDuration(target, -1) },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = "إنقاص ثانية",
                                    tint = CockpitWhite,
                                )
                            }
                        }

                        // Tappable Clock Digits (LTR tabular numerals)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenPicker(target) }
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .testTag("timer_display_tap"),
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                AnimatedContent(
                                    targetState = AirplaneCycleService.formatDurationShort(mainClockSeconds),
                                    transitionSpec = {
                                        (fadeIn(tween(150)) + slideInVertically { it / 4 }) togetherWith
                                            (fadeOut(tween(120)) + slideOutVertically { -it / 4 })
                                    },
                                    label = "clock_digits_anim",
                                ) { formatted ->
                                    Text(
                                        text = formatted,
                                        style = MaterialTheme.typography.displayLarge.copy(
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = if (formatted.length > 5) 36.sp else 44.sp,
                                        ),
                                        color = if (service.isRunning) {
                                            if (service.targetAirplaneOn) CrimsonBright else SignalEmerald
                                        } else {
                                            CockpitWhite
                                        },
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = SlateDim,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = if (service.isRunning) {
                                        "اضغط لضبط المدة (${formatArabicDuration(prefs.intervalOnSeconds)})"
                                    } else {
                                        "اضغط لكتابة أي مدة"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SlateDim,
                                )
                            }
                        }

                        // Stepper Plus
                        Surface(
                            shape = CircleShape,
                            color = ElevatedCarbonCard,
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.testTag("timer_plus_button"),
                        ) {
                            IconButton(
                                onClick = { onStepDuration(target, 1) },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "زيادة ثانية",
                                    tint = CockpitWhite,
                                )
                            }
                        }
                    }
                }
            }

            // Separate ON / OFF duration cards when Split Mode is active
            AnimatedVisibility(visible = prefs.useSplitIntervals) {
                Column {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SplitPhaseCard(
                            label = stringResource(R.string.interval_on_label),
                            seconds = prefs.intervalOnSeconds,
                            accent = CrimsonBright,
                            icon = Icons.Rounded.AirplanemodeActive,
                            onTap = { onOpenPicker(DurationTarget.ON_PHASE) },
                            onMinus = { onStepDuration(DurationTarget.ON_PHASE, -1) },
                            onPlus = { onStepDuration(DurationTarget.ON_PHASE, 1) },
                            modifier = Modifier.weight(1f),
                        )
                        SplitPhaseCard(
                            label = stringResource(R.string.interval_off_label),
                            seconds = prefs.intervalOffSeconds,
                            accent = SignalEmerald,
                            icon = Icons.Rounded.SignalCellularAlt,
                            onTap = { onOpenPicker(DurationTarget.OFF_PHASE) },
                            onMinus = { onStepDuration(DurationTarget.OFF_PHASE, -1) },
                            onPlus = { onStepDuration(DurationTarget.OFF_PHASE, 1) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Quick-select presets row
            AnimatedVisibility(visible = !prefs.useSplitIntervals) {
                Column {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QUICK_PRESETS.forEach { (sec, label) ->
                            val selected = prefs.intervalOnSeconds == sec
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectPreset(sec) },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = ElevatedCarbonCard,
                                    labelColor = SlateMuted,
                                    selectedContainerColor = CrimsonCore,
                                    selectedLabelColor = CockpitWhite,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = HairlineBorder,
                                    selectedBorderColor = CrimsonBright,
                                ),
                                modifier = Modifier.testTag("preset_${sec}s"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitPhaseCard(
    label: String,
    seconds: Int,
    accent: androidx.compose.ui.graphics.Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onTap: () -> Unit,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = RecessedDialBg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onTap)
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = AirplaneCycleService.formatDurationShort(seconds.toLong()),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 22.sp,
                        ),
                        color = CockpitWhite,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = onMinus) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "إنقاص",
                        tint = SlateMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onPlus) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "زيادة",
                        tint = SlateMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun CustomDurationPickerDialog(
    target: DurationTarget,
    initialSeconds: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val initH = initialSeconds / 3600
    val initM = (initialSeconds % 3600) / 60
    val initS = initialSeconds % 60

    var hoursText by remember(initialSeconds) { mutableStateOf(if (initH > 0) initH.toString() else "") }
    var minutesText by remember(initialSeconds) { mutableStateOf(if (initM > 0) initM.toString() else "") }
    var secondsText by remember(initialSeconds) { mutableStateOf(initS.toString()) }

    val title = when (target) {
        DurationTarget.SAME -> "ضبط مدة الفاصل الزمني"
        DurationTarget.ON_PHASE -> "ضبط مدة تشغيل وضع الطائرة"
        DurationTarget.OFF_PHASE -> "ضبط مدة إيقاف وضع الطائرة"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DeepSlateSurface,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = CockpitWhite,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "اكتب المدة التي تريدها (من ثانية واحدة حتى 24 ساعة):",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = hoursText,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) hoursText = it },
                            label = { Text("ساعات") },
                            placeholder = { Text("0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("duration_hours_input"),
                        )
                        OutlinedTextField(
                            value = minutesText,
                            onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) minutesText = it },
                            label = { Text("دقائق") },
                            placeholder = { Text("0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("duration_minutes_input"),
                        )
                        OutlinedTextField(
                            value = secondsText,
                            onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) secondsText = it },
                            label = { Text("ثواني") },
                            placeholder = { Text("5") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("duration_seconds_input"),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val h = hoursText.toIntOrNull() ?: 0
                    val m = minutesText.toIntOrNull() ?: 0
                    val s = secondsText.toIntOrNull() ?: 0
                    val total = (h * 3600 + m * 60 + s).coerceIn(1, 86400)
                    onConfirm(total)
                },
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                modifier = Modifier.testTag("duration_confirm_button"),
            ) {
                Text("حفظ", color = CockpitWhite)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء", color = SlateMuted)
            }
        },
    )
}

fun formatArabicDuration(seconds: Int): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return buildList {
        if (h > 0) add("$h س")
        if (m > 0) add("$m د")
        if (s > 0 || isEmpty()) add("$s ث")
    }.joinToString(" ")
}
