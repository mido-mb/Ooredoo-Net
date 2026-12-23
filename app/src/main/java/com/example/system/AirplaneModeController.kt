package com.example.system

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class AirplaneControlCapability {
    /** App has WRITE_SECURE_SETTINGS granted (e.g. via ADB) and can toggle system airplane mode directly. */
    SECURE_SETTINGS,

    /** User enabled accessibility service; presses the real Quick Settings airplane tile. */
    ACCESSIBILITY,

    /** Root execution fallback enabled by user; invokes fixed connectivity shell command. */
    ROOT_SHELL,

    /** Standard unprivileged Android device: cannot silently switch radio, opens settings / cues user. */
    ASSISTED_SETTINGS,
}

data class ToggleResult(
    val appliedDirectly: Boolean,
    val capabilityUsed: AirplaneControlCapability,
    val targetOn: Boolean,
    val message: String,
)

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

    fun buildBatteryOptimizationIntent(): Intent {
        return try {
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } catch (_: Exception) {
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
    }

    fun buildAirplaneSettingsIntent(): Intent {
        return Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun isAccessibilityEnabled(): Boolean = AirplaneAccessibilityService.isEnabled()

    fun buildAccessibilitySettingsIntent(): Intent {
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun adbGrantCommand(): String {
        return "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    }

    fun resolveCapability(useRootFallback: Boolean): AirplaneControlCapability {
        return when {
            hasWriteSecureSettings() -> AirplaneControlCapability.SECURE_SETTINGS
            AirplaneAccessibilityService.isEnabled() -> AirplaneControlCapability.ACCESSIBILITY
            useRootFallback -> AirplaneControlCapability.ROOT_SHELL
            else -> AirplaneControlCapability.ASSISTED_SETTINGS
        }
    }

    @Suppress("DEPRECATION")
    suspend fun setAirplaneMode(enabled: Boolean, useRootFallback: Boolean): ToggleResult =
        withContext(Dispatchers.IO) {
            // 1. Real privileged toggle via WRITE_SECURE_SETTINGS
            if (hasWriteSecureSettings()) {
                return@withContext try {
                    Settings.Global.putInt(
                        context.contentResolver,
                        Settings.Global.AIRPLANE_MODE_ON,
                        if (enabled) 1 else 0,
                    )
                    val intent = Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED).apply {
                        putExtra("state", enabled)
                    }
                    try {
                        context.sendBroadcast(intent)
                    } catch (se: SecurityException) {
                        // On newer Android versions, broadcasting ACTION_AIRPLANE_MODE_CHANGED directly
                        // can be restricted to system processes even after updating Global setting.
                        Log.i(TAG, "Broadcast restricted after Global setting write: ${se.message}")
                    }
                    ToggleResult(
                        appliedDirectly = true,
                        capabilityUsed = AirplaneControlCapability.SECURE_SETTINGS,
                        targetOn = enabled,
                        message = if (enabled) "تم تفعيل وضع الطائرة مباشرة" else "تم إيقاف وضع الطائرة مباشرة",
                    )
                } catch (e: SecurityException) {
                    Log.w(TAG, "SecurityException writing AIRPLANE_MODE_ON", e)
                    ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.ASSISTED_SETTINGS,
                        targetOn = enabled,
                        message = "رفض النظام تعديل وضع الطائرة — يتطلب صلاحية ADB أو Root",
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Error writing AIRPLANE_MODE_ON", e)
                    ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.ASSISTED_SETTINGS,
                        targetOn = enabled,
                        message = "تعذّر تغيير وضع الطائرة تلقائياً",
                    )
                }
            }

            // 2. Accessibility route (no ADB/root): press the real Quick Settings airplane tile
            // and verify the system state actually changed before claiming success.
            AirplaneAccessibilityService.instance?.let { service ->
                val ok = service.toggleViaQuickSettings(enabled) { isSystemAirplaneModeOn() }
                if (ok) {
                    return@withContext ToggleResult(
                        appliedDirectly = true,
                        capabilityUsed = AirplaneControlCapability.ACCESSIBILITY,
                        targetOn = enabled,
                        message = if (enabled) "تم تفعيل وضع الطائرة عبر زر اللوحة السريعة" else "تم إيقاف وضع الطائرة عبر زر اللوحة السريعة",
                    )
                }
                if (!useRootFallback) {
                    return@withContext ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.ACCESSIBILITY,
                        targetOn = enabled,
                        message = "ما تبدّلش وضع الطائرة: تأكد بلي زر وضع الطائرة ظاهر في اللوحة السريعة (اسحب من الأعلى ورتّب الأزرار)",
                    )
                }
            }

            // 3. Optional user-enabled Root shell toggle (strictly fixed literal commands)
            if (useRootFallback) {
                val cmd = if (enabled) {
                    arrayOf("su", "-c", "cmd connectivity airplane-mode enable")
                } else {
                    arrayOf("su", "-c", "cmd connectivity airplane-mode disable")
                }
                return@withContext try {
                    val process = Runtime.getRuntime().exec(cmd)
                    val exitCode = process.waitFor()
                    if (exitCode == 0) {
                        ToggleResult(
                            appliedDirectly = true,
                            capabilityUsed = AirplaneControlCapability.ROOT_SHELL,
                            targetOn = enabled,
                            message = if (enabled) "تم التفعيل عبر Root" else "تم الإيقاف عبر Root",
                        )
                    } else {
                        ToggleResult(
                            appliedDirectly = false,
                            capabilityUsed = AirplaneControlCapability.ASSISTED_SETTINGS,
                            targetOn = enabled,
                            message = "صلاحية Root غير متاحة أو مرفوضة",
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Root toggle unavailable", e)
                    ToggleResult(
                        appliedDirectly = false,
                        capabilityUsed = AirplaneControlCapability.ASSISTED_SETTINGS,
                        targetOn = enabled,
                        message = "لم يتم العثور على صلاحية Root على هذا الجهاز",
                    )
                }
            }

            // 3. Honest unprivileged Android fallback: report status clearly without faking OS switch
            ToggleResult(
                appliedDirectly = false,
                capabilityUsed = AirplaneControlCapability.ASSISTED_SETTINGS,
                targetOn = enabled,
                message = if (enabled) {
                    "موعد التفعيل — منح WRITE_SECURE_SETTINGS يتيح التبديل التلقائي"
                } else {
                    "موعد الإيقاف — منح WRITE_SECURE_SETTINGS يتيح التبديل التلقائي"
                },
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
 * directly; this service only opens Quick Settings and presses the system airplane
 * tile, then the caller verifies the system state changed.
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

    /** Returns true only when the system airplane state reaches [targetOn]. */
    fun toggleViaQuickSettings(targetOn: Boolean, isOn: () -> Boolean): Boolean {
        if (isOn() == targetOn) return true
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) return false
        try {
            repeat(30) {
                Thread.sleep(150)
                val root = rootInActiveWindow ?: return@repeat
                val node = findAirplaneNode(root) ?: return@repeat
                var clickable: AccessibilityNodeInfo? = node
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                if (clickable != null &&
                    clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ) {
                    repeat(20) {
                        if (isOn() == targetOn) return true
                        Thread.sleep(150)
                    }
                    return isOn() == targetOn
                }
            }
            return false
        } catch (_: Exception) {
            return false
        } finally {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun findAirplaneNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val needles = listOf("airplane", "flight mode", "وضع الطائرة", "mode avion", "avion")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 600) {
            val node = queue.removeFirst()
            visited++
            val label = listOfNotNull(node.text, node.contentDescription).joinToString(" ").lowercase()
            if (needles.any { label.contains(it) }) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    companion object {
        @Volatile
        var instance: AirplaneAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }
}

private object UnusedTagHolder {
    const val TAG2 = "x"
    }
}
