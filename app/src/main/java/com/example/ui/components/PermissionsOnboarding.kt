package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.SystemStatusSnapshot
import com.example.ui.theme.CockpitWhite
import com.example.ui.theme.CrimsonCore
import com.example.ui.theme.DeepSlateSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.delay

private data class PermissionStep(
    val title: String,
    val description: String,
    val granted: Boolean,
    val icon: ImageVector,
    val actionLabel: String,
    val action: () -> Unit,
    val secondaryLabel: String? = null,
    val secondaryAction: (() -> Unit)? = null,
)

/**
 * Asked on entry whenever anything is missing: walks the user through every
 * permission the app needs, one at a time, in Arabic, with a button opening
 * the exact system screen for each and a clear granted / not-granted state.
 * Skipping only skips this entry; the next entry asks again while missing.
 */
@Composable
fun PermissionsOnboardingDialog(
    system: SystemStatusSnapshot,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenBackgroundSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    val steps = listOf(
        PermissionStep(
            title = "الإشعارات",
            description = "باش يبان العداد وزر الإيقاف في شريط الإشعارات وانت خارج التطبيق. اضغط الزر واختر «سماح».",
            granted = system.hasNotificationPermission,
            icon = Icons.Rounded.NotificationsActive,
            actionLabel = "اطلب إذن الإشعارات",
            action = onRequestNotifications,
            secondaryLabel = "فتح إعدادات إشعارات التطبيق",
            secondaryAction = onOpenNotificationSettings,
        ),
        PermissionStep(
            title = "استثناء البطارية",
            description = "باش النظام ما يوقفش التطبيق في الخلفية وما يتعطلش تبديل وضع الطائرة. اضغط الزر واختر «سماح».",
            granted = system.isBatteryExempt,
            icon = Icons.Rounded.BatteryChargingFull,
            actionLabel = "اسمح باستثناء البطارية",
            action = onRequestBatteryExemption,
            secondaryLabel = "فتح قائمة استثناءات البطارية",
            secondaryAction = onOpenBatterySettings,
        ),
        PermissionStep(
            title = "العمل في الخلفية",
            description = "الزر يفتح صفحة معلومات التطبيق مباشرة. ادخل لـ«البطارية» واختر «غير مقيّد / Unrestricted»، وإذا لقيت «التشغيل التلقائي / Autostart» ولا «العمل في الخلفية» فعّلهم، وبعدها ارجع للتطبيق.",
            granted = !system.isBackgroundRestricted,
            icon = Icons.Rounded.PlayArrow,
            actionLabel = "افتح إعدادات العمل في الخلفية",
            action = onOpenBackgroundSettings,
        ),
        PermissionStep(
            title = "إمكانية الوصول — أهم خطوة",
            description = "بلا هذي الخدمة التطبيق ما يقدرش يضغط وحدو على زر وضع الطائرة. الزر يفتح إعدادات إمكانية الوصول: اختر «Ooredoo Net» وفعّل الخدمة واختر «سماح». إذا كانت الخدمة رمادية ومكتوب «إعدادات مقيدة»، ارجع لصفحة معلومات التطبيق، اضغط ⋮ واختر «السماح بالإعدادات المقيدة»، وبعدها عاود هذي الخطوة. وزيد تأكد بلي زر «وضع الطائرة» ظاهر في الصفحة الأولى تاع اللوحة السريعة (اسحب من الأعلى واضغط تعديل الأزرار).",
            granted = system.isAccessibilityEnabled,
            icon = Icons.Rounded.Settings,
            actionLabel = "افتح إعدادات إمكانية الوصول",
            action = onOpenAccessibilitySettings,
        ),
    )

    var dismissedThisEntry by rememberSaveable { mutableStateOf(false) }
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }

    if (dismissedThisEntry) return
    if (steps.all { it.granted } && stepIndex == 0) return

    // Keep the granted / not-granted state live while returning from Settings.
    LaunchedEffect(Unit) {
        while (true) {
            onRefresh()
            delay(1_000L)
        }
    }

    val isSummary = stepIndex >= steps.size
    val grantedCount = steps.count { it.granted }

    Dialog(
        onDismissRequest = { dismissedThisEntry = true },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("permissions_onboarding_dialog"),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = DeepSlateSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, HairlineBorder),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "أذونات التطبيق",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = CockpitWhite,
                )
                Text(
                    text = if (isSummary) {
                        "هذي هي حالة كل إذن. تقدر تبدا الاستعمال، ولا تعاود الخطوات الناقصة."
                    } else {
                        "خطوة ${stepIndex + 1} من ${steps.size} — كمّلهم وحدة بوحدة باش يخدم تبديل وضع الطائرة صح. ممنوح: $grantedCount من ${steps.size}."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted,
                )
                LinearProgressIndicator(
                    progress = { grantedCount.toFloat() / steps.size.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                    color = SignalEmerald,
                )

                if (isSummary) {
                    steps.forEach { step ->
                        PermissionStateRow(step.title, step.granted)
                    }
                    Spacer(Modifier.height(4.dp))
                    if (grantedCount < steps.size) {
                        OutlinedButton(
                            onClick = {
                                stepIndex = steps.indexOfFirst { !it.granted }
                                    .coerceAtLeast(0)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("permissions_review_missing_button"),
                        ) {
                            Text("عاود الخطوات الناقصة", color = WarningAmber)
                        }
                    }
                    Button(
                        onClick = { dismissedThisEntry = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("permissions_finish_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                    ) {
                        Text("ابدأ الاستعمال", color = CockpitWhite)
                    }
                } else {
                    val step = steps[stepIndex]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = step.icon,
                            contentDescription = null,
                            tint = if (step.granted) SignalEmerald else WarningAmber,
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = CockpitWhite,
                        )
                    }
                    PermissionStateRow(
                        label = if (step.granted) "هذا الإذن ممنوح" else "هذا الإذن مازال ما تمنحش",
                        granted = step.granted,
                    )
                    Text(
                        text = step.description,
                        style = MaterialTheme.typography.bodyLarge,
                        color = SlateMuted,
                    )
                    if (step.granted) {
                        Button(
                            onClick = { stepIndex++ },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("permissions_next_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                        ) {
                            Text(
                                if (stepIndex == steps.lastIndex) "شوف الملخص" else "التالي",
                                color = CockpitWhite,
                            )
                        }
                    } else {
                        Button(
                            onClick = step.action,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("permissions_action_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonCore),
                        ) {
                            Text(step.actionLabel, color = CockpitWhite)
                        }
                        if (step.secondaryLabel != null && step.secondaryAction != null) {
                            OutlinedButton(
                                onClick = step.secondaryAction,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(step.secondaryLabel, color = CockpitWhite)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (stepIndex > 0) {
                                TextButton(onClick = { stepIndex-- }) {
                                    Text("رجوع", color = SlateMuted)
                                }
                            } else {
                                Spacer(Modifier.size(1.dp))
                            }
                            TextButton(
                                onClick = { stepIndex++ },
                                modifier = Modifier.testTag("permissions_skip_step_button"),
                            ) {
                                Text("تخطي هذي الخطوة", color = WarningAmber)
                            }
                        }
                    }
                }

                TextButton(
                    onClick = { dismissedThisEntry = true },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("permissions_skip_all_button"),
                ) {
                    Text(
                        "تخطي دروك — التطبيق يعاود يطلب الأذونات الناقصة عند الدخول الجاي",
                        color = SlateMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionStateRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                color = if (granted) {
                    SignalEmerald.copy(alpha = 0.14f)
                } else {
                    WarningAmber.copy(alpha = 0.14f)
                },
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
            contentDescription = null,
            tint = if (granted) SignalEmerald else WarningAmber,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (granted) SignalEmerald else WarningAmber,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = if (granted) "ممنوح ✓" else "غير ممنوح ✗",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (granted) SignalEmerald else WarningAmber,
        )
    }
}
