package com.example.system

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class AirplaneControlCapability {
    SECURE_SETTINGS,
    ACCESSIBILITY,
    ROOT_SHELL,
    ASSISTED_SETTINGS,
}

data class ToggleResult(
    val appliedDirectly: Boolean,
    val capabilityUsed: AirplaneControlCapability,
    val targetOn: Boolean,
    val message: String,
)

enum class AccessibilityToggleOutcome {
    SUCCESS,
    QS_NOT_OPENED,
    TILE_NOT_FOUND,
    CLICK_FAILED,
    STATE_UNCHANGED,
}

class AirplaneModeController(private val context: Context) {

    fun isSystemAirplaneModeOn(): Boolean {
        return try {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0,
            ) != 0
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read AIRPLANE_MODE_ON", e)
            false
        }
    }

    fun isKeyguardLocked(): Boolean = try { context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true } catch (_: Exception) { false }

    fun hasWriteSecureSettings(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        return try {
            val powerManager = context.getSystemService(PowerManager::class.java)
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (e: Exception) {
            Log.w(TAG, "Unable to check battery optimization state", e)
            false
        }
    }

    /** True when Android itself restricts this app's background work. */
    fun isBackgroundRestricted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val activityManager = context.getSystemService(ActivityManager::class.java)
            activityManager?.isBackgroundRestricted == true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to check background restriction", e)
            false
        }
    }

    fun buildBatteryOptimizationIntent(): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    }

    fun buildBatterySettingsIntent(): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Exact app-info screen: battery usage, background/autostart on most OEM ROMs. */
    fun buildAppDetailsIntent(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildNotificationSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            buildAppDetailsIntent()
        }
    }

    fun buildAirplaneSettingsIntent(): Intent {
        return Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Real enabled state from system settings, not merely whether the service
     * object happens to be bound in this process right now. The old check
     * (instance != null) reported "not enabled" after process death and made
     * the app fall through to a misleading fallback message.
     */
    fun isAccessibilityEnabled(): Boolean {
        return try {
            if (Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0,
                ) != 1
            ) {
                return false
            }
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val expected = ComponentName(context, AirplaneAccessibilityService::class.java)
            enabled.split(':').any { entry ->
                val component = ComponentName.unflattenFromString(entry)
                component != null &&
                    component.packageName == expected.packageName &&
                    (component.className == expected.className ||
                        component.className == ".system.AirplaneAccessibilityService")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to check accessibility state", e)
            AirplaneAccessibilityService.instance != null
        }
    }

    fun buildAccessibilitySettingsIntent(): Intent {
        val component = ComponentName(context, AirplaneAccessibilityService::class.java)
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Ask Settings to highlight/open this service where supported.
            putExtra(":settings:fragment_args_key", component.flattenToString())
            putExtra(
                ":settings:show_fragment_args",
                Bundle().apply {
                    putString(":settings:fragment_args_key", component.flattenToString())
                },
            )
        }
    }

    fun adbGrantCommand(): String {
        return "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    }

    fun resolveCapability(useRootFallback: Boolean): AirplaneControlCapability {
        return when {
            hasWriteSecureSettings() -> AirplaneControlCapability.SECURE_SETTINGS
            isAccessibilityEnabled() -> AirplaneControlCapability.ACCESSIBILITY
            useRootFallback -> AirplaneControlCapability.ROOT_SHELL
            else -> AirplaneControlCapability.ASSISTED_SETTINGS
        }
    }

    private suspend fun waitForState(targetOn: Boolean, timeoutMs: Long = 4_000L): Boolean {
        var waited = 0L
        while (waited <= timeoutMs) {
            if (isSystemAirplaneModeOn() == targetOn) return true
            delay(120L)
            waited += 120L
        }
        return isSystemAirplaneModeOn() == targetOn
    }

    @Suppress("DEPRECATION")
    suspend fun setAirplaneMode(enabled: Boolean, useRootFallback: Boolean): ToggleResult =
        withContext(Dispatchers.IO) {
            if (isSystemAirplaneModeOn() == enabled) {
                return@withContext ToggleResult(
                    appliedDirectly = true,
                    capabilityUsed = resolveCapability(useRootFallback),
                    targetOn = enabled,
                    message = if (enabled) {
                        "وضع الطائرة مفعّل من قبل — ما احتاجش تبديل"
                    } else {
                        "وضع الطائرة مطفي من قبل — ما احتاجش تبديل"
                    },
                )
            }

            // 1. Privileged direct toggle, verified against the real system state.
            if (hasWriteSecureSettings()) {
                try {
                    Settings.Global.putInt(
                        context.contentResolver,
                        Settings.Global.AIRPLANE_MODE_ON,
                        if (enabled) 1 else 0,
                    )
                    try {
                        context.sendBroadcast(
                            Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED).apply {
                                putExtra("state", enabled)
                            },
                        )
                    } catch (se: SecurityException) {
                        Log.i(TAG, "Broadcast restricted after Global setting write: ${se.message}")
                    }
                    if (waitForState(enabled, 2_500L)) {
                        return@withContext ToggleResult(
                            appliedDirectly = true,
                            capabilityUsed = AirplaneControlCapability.SECURE_SETTINGS,
                            targetOn = enabled,
                            message = if (enabled) "تم تفعيل وضع الطائرة مباشرة وتأكدنا من حالة النظام" else "تم إيقاف وضع الطائرة مباشرة وتأكدنا من حالة النظام",
                        )
                    }
                    return@withContext ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.SECURE_SETTINGS,
                        targetOn = enabled,
                        message = "ما تبدّلش وضع الطائرة: كتبنا الإعداد بصح حالة النظام بقات كيما هي. جرّب تفعيل إمكانية الوصول من شاشة الأذونات.",
                    )
                } catch (e: SecurityException) {
                    Log.w(TAG, "SecurityException writing AIRPLANE_MODE_ON", e)
                } catch (e: Exception) {
                    Log.w(TAG, "Error writing AIRPLANE_MODE_ON", e)
                }
            }

            // 2. Accessibility route: press the real Quick Settings tile, then verify.
            if (!useRootFallback && isKeyguardLocked() && (AirplaneAccessibilityService.instance != null || isAccessibilityEnabled())) {
                return@withContext failure(
                    enabled,
                    "ما تبدّلش وضع الطائرة: الشاشة مقفلة، واللوحة السريعة ما تتفتحش فوق قفل الشاشة بهذه الطريقة. افتح قفل الشاشة وخلي التطبيق يعاود المحاولة وحدو؛ ما حسبناهاش دورة.",
                )
            }
            val service = AirplaneAccessibilityService.instance
            if (service != null) {
                when (service.toggleViaQuickSettings(enabled) { isSystemAirplaneModeOn() }) {
                    AccessibilityToggleOutcome.SUCCESS -> {
                        return@withContext ToggleResult(
                            appliedDirectly = true,
                            capabilityUsed = AirplaneControlCapability.ACCESSIBILITY,
                            targetOn = enabled,
                            message = if (enabled) "تم تفعيل وضع الطائرة عبر زر اللوحة السريعة وتأكدنا بلي تبدّلت الحالة" else "تم إيقاف وضع الطائرة عبر زر اللوحة السريعة وتأكدنا بلي تبدّلت الحالة",
                        )
                    }
                    AccessibilityToggleOutcome.QS_NOT_OPENED -> if (!useRootFallback) {
                        return@withContext failure(
                            enabled,
                            "ما تبدّلش وضع الطائرة: ما قدرناش نفتحو اللوحة السريعة. افتح قفل الشاشة وعاود المحاولة.",
                        )
                    }
                    AccessibilityToggleOutcome.TILE_NOT_FOUND -> if (!useRootFallback) {
                        return@withContext failure(
                            enabled,
                            "ما تبدّلش وضع الطائرة: ما لقيناش زر وضع الطائرة في اللوحة السريعة. اسحب من الأعلى، اضغط تعديل الأزرار (القلم)، وزيد زر «وضع الطائرة» في الصفحة الأولى، وبعدها عاود.",
                        )
                    }
                    AccessibilityToggleOutcome.CLICK_FAILED -> if (!useRootFallback) {
                        return@withContext failure(
                            enabled,
                            "ما تبدّلش وضع الطائرة: زر وضع الطائرة بان في اللوحة السريعة بصح النظام ما قبلش الضغطة. عاود المحاولة، وإذا بقات، بدّل بلاصة الزر في اللوحة السريعة.",
                        )
                    }
                    AccessibilityToggleOutcome.STATE_UNCHANGED -> if (!useRootFallback) {
                        return@withContext failure(
                            enabled,
                            "ما تبدّلش وضع الطائرة: ضغطنا على الزر بصح حالة النظام ما تبدّلتش. تأكد بلي الزر اللي في اللوحة السريعة هو زر وضع الطائرة الحقيقي، وجرّب تضغط عليه بيدك مرة وحدة باش تتأكد بلي يخدم.",
                        )
                    }
                }
            } else if (isAccessibilityEnabled() && !useRootFallback) {
                return@withContext failure(
                    enabled,
                    "ما تبدّلش وضع الطائرة: إمكانية الوصول مفعّلة في الإعدادات بصح الخدمة ما هيش خدامة دروك. ادخل لإعدادات إمكانية الوصول، طفّي خدمة Ooredoo Net وعاود فعّلها، ولا عاود تشغيل الهاتف.",
                )
            }

            // 3. Optional user-enabled Root shell toggle (fixed literal commands), verified.
            if (useRootFallback) {
                val cmd = if (enabled) {
                    arrayOf("su", "-c", "cmd connectivity airplane-mode enable")
                } else {
                    arrayOf("su", "-c", "cmd connectivity airplane-mode disable")
                }
                try {
                    val process = Runtime.getRuntime().exec(cmd)
                    val exitCode = process.waitFor()
                    if (exitCode == 0 && waitForState(enabled, 2_500L)) {
                        return@withContext ToggleResult(
                            appliedDirectly = true,
                            capabilityUsed = AirplaneControlCapability.ROOT_SHELL,
                            targetOn = enabled,
                            message = if (enabled) "تم التفعيل عبر Root وتأكدنا من حالة النظام" else "تم الإيقاف عبر Root وتأكدنا من حالة النظام",
                        )
                    }
                    return@withContext ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.ROOT_SHELL,
                        targetOn = enabled,
                        message = "ما تبدّلش وضع الطائرة عبر Root: الصلاحية مرفوضة ولا حالة النظام ما تبدّلتش.",
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Root toggle unavailable", e)
                    return@withContext ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.ROOT_SHELL,
                        targetOn = enabled,
                        message = "ما تبدّلش وضع الطائرة: ما لقيناش صلاحية Root على هذا الجهاز.",
                    )
                }
            }

            // 4. Honest fallback: never claim a switch that did not happen.
            ToggleResult(
                appliedDirectly = false,
                capabilityUsed = AirplaneControlCapability.ASSISTED_SETTINGS,
                targetOn = enabled,
                message = "ما تبدّلش وضع الطائرة: إمكانية الوصول ما هيش مفعّلة. ادخل للتطبيق وكمّل خطوات الأذونات، خاصة خطوة إمكانية الوصول، باش يقدر يضغط على زر وضع الطائرة وحدو.",
            )
        }

    private fun failure(targetOn: Boolean, message: String): ToggleResult {
        return ToggleResult(
            appliedDirectly = false,
            capabilityUsed = AirplaneControlCapability.ACCESSIBILITY,
            targetOn = targetOn,
            message = message,
        )
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    companion object {
        private const val TAG = "AirplaneModeController"
    }
}

/**
 * User-enabled accessibility service. A normal app cannot toggle airplane mode
 * directly; this service opens Quick Settings, expands it until the real
 * airplane tile is visible, presses it, and the caller verifies the system
 * state actually changed before claiming success.
 */
class AirplaneAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    fun toggleViaQuickSettings(
        targetOn: Boolean,
        isOn: () -> Boolean,
    ): AccessibilityToggleOutcome {
        if (isOn() == targetOn) return AccessibilityToggleOutcome.SUCCESS
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) {
            return AccessibilityToggleOutcome.QS_NOT_OPENED
        }
        try {
            Thread.sleep(800L)
            var tile = findAirplaneTile()
            var expansion = 0
            while (tile == null && expansion < 4) {
                when (expansion) {
                    // First pull often shows notifications only: expand again.
                    0 -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                    1 -> swipeDown()
                    2 -> scrollQuickSettingsForward()
                    else -> swipeLeft()
                }
                expansion++
                Thread.sleep(700L)
                if (isOn() == targetOn) return AccessibilityToggleOutcome.SUCCESS
                tile = findAirplaneTile()
            }
            if (tile == null) return AccessibilityToggleOutcome.TILE_NOT_FOUND

            if (!clickTile(tile)) return AccessibilityToggleOutcome.CLICK_FAILED
            if (waitForState(targetOn, isOn, 4_000L)) {
                return AccessibilityToggleOutcome.SUCCESS
            }

            // One careful retry, only if the tile still shows the old state
            // (or does not report a state), so we never toggle it back.
            val retryTile = findAirplaneTile()
            if (retryTile != null && (!retryTile.isCheckable || retryTile.isChecked != targetOn)) {
                if (clickTile(retryTile) && waitForState(targetOn, isOn, 4_000L)) {
                    return AccessibilityToggleOutcome.SUCCESS
                }
            }
            return if (isOn() == targetOn) {
                AccessibilityToggleOutcome.SUCCESS
            } else {
                AccessibilityToggleOutcome.STATE_UNCHANGED
            }
        } catch (e: Exception) {
            Log.w(TAG, "Quick Settings toggle failed", e)
            return AccessibilityToggleOutcome.STATE_UNCHANGED
        } finally {
            closeShade()
        }
    }

    private fun waitForState(targetOn: Boolean, isOn: () -> Boolean, timeoutMs: Long): Boolean {
        var waited = 0L
        while (waited <= timeoutMs) {
            if (isOn() == targetOn) return true
            Thread.sleep(150L)
            waited += 150L
        }
        return isOn() == targetOn
    }

    private fun closeShade() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        } catch (_: Exception) {
        }
    }

    private fun clickTile(tile: AccessibilityNodeInfo): Boolean {
        if (tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val bounds = Rect()
        tile.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false
        return tap(bounds.centerX().toFloat(), bounds.centerY().toFloat())
    }

    private fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 90L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun swipeDown(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val path = Path().apply {
            moveTo(x, metrics.heightPixels * 0.08f)
            lineTo(x, metrics.heightPixels * 0.55f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 320L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun swipeLeft(): Boolean {
        val metrics = resources.displayMetrics
        val y = metrics.heightPixels * 0.30f
        val path = Path().apply {
            moveTo(metrics.widthPixels * 0.85f, y)
            lineTo(metrics.widthPixels * 0.15f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 320L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun scrollQuickSettingsForward(): Boolean {
        for (root in allRoots()) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 500) {
                val node = queue.removeFirst()
                visited++
                if (node.isScrollable &&
                    node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                ) {
                    return true
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        return false
    }

    private fun allRoots(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        try {
            for (window in windows) {
                window.root?.let { roots.add(it) }
            }
        } catch (_: Exception) {
        }
        rootInActiveWindow?.let { roots.add(it) }
        return roots
    }

    /**
     * Finds the real tile, scoring candidates so a status-bar icon or a
     * notification mentioning airplane mode is not clicked by mistake.
     */
    private fun findAirplaneTile(): AccessibilityNodeInfo? {
        val needles = listOf(
            "airplane",
            "flight mode",
            "وضع الطائرة",
            "mode avion",
            "avion",
            "modo avión",
            "modo avion",
        )
        var best: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE
        for (root in allRoots()) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 900) {
                val node = queue.removeFirst()
                visited++
                val label = listOfNotNull(node.text, node.contentDescription)
                    .joinToString(" ")
                    .lowercase()
                val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                val labelMatches = needles.any { label.contains(it) }
                val idMatches = viewId.contains("airplane") || viewId.contains("flight")
                if (labelMatches || idMatches) {
                    var clickable: AccessibilityNodeInfo? = node
                    var hops = 0
                    while (clickable != null && !clickable.isClickable && hops < 6) {
                        clickable = clickable.parent
                        hops++
                    }
                    val target = clickable ?: node
                    val bounds = Rect()
                    target.getBoundsInScreen(bounds)
                    var score = 0
                    if (idMatches) score += 50
                    if (labelMatches) score += 40
                    if (target.isClickable) score += 25
                    if (target.isCheckable || node.isCheckable) score += 20
                    if (bounds.height() >= 90) score += 12
                    if (bounds.width() >= 90) score += 8
                    if (target.packageName?.toString() == "com.android.systemui") score += 5
                    // Status-bar icon, not a tile.
                    if (bounds.top < 90 && bounds.height() in 1..89) score -= 60
                    if (bounds.isEmpty) score -= 30
                    if (score > bestScore) {
                        bestScore = score
                        best = target
                    }
                }
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
        }
        return if (bestScore >= 40) best else null
    }

    companion object {
        private const val TAG = "AirplaneAccessibility"

        @Volatile
        var instance: AirplaneAccessibilityService? = null
            private set
    }
}
