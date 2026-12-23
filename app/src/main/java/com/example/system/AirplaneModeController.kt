package com.example.system

import android.Manifest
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

    fun adbGrantCommand(): String {
        return "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    }

    fun resolveCapability(useRootFallback: Boolean): AirplaneControlCapability {
        return when {
            hasWriteSecureSettings() -> AirplaneControlCapability.SECURE_SETTINGS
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

            // 2. Optional user-enabled Root shell toggle (strictly fixed literal commands)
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
