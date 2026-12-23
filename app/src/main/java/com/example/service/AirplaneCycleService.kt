package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.system.AirplaneControlCapability
import com.example.system.AirplaneModeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class CycleLogEntry(
    val id: Long,
    val timestampMillis: Long,
    val targetOn: Boolean,
    val appliedDirectly: Boolean,
    val note: String,
)

data class CycleServiceState(
    val isRunning: Boolean = false,
    val targetAirplaneOn: Boolean = false,
    val remainingMillis: Long = 0L,
    val currentPhaseTotalMillis: Long = 5000L,
    val completedToggles: Int = 0,
    val elapsedMillis: Long = 0L,
    val lastAppliedDirectly: Boolean? = null,
    val lastStatusMessage: String = "",
    val activeCapability: AirplaneControlCapability = AirplaneControlCapability.ASSISTED_SETTINGS,
    val pulseEventId: Long = 0L,
    val logs: List<CycleLogEntry> = emptyList(),
)

class AirplaneCycleService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var cycleJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var controller: AirplaneModeController
    private var notificationManager: NotificationManager? = null

    private var intervalOnSeconds: Int = 5
    private var intervalOffSeconds: Int = 5
    private var useRootFallback: Boolean = false
    private var vibrateOnToggle: Boolean = true

    override fun onCreate() {
        super.onCreate()
        controller = AirplaneModeController(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCycling()
                return START_NOT_STICKY
            }

            ACTION_UPDATE_CONFIG -> {
                intervalOnSeconds = intent.getIntExtra(EXTRA_INTERVAL_ON, intervalOnSeconds).coerceIn(1, 86400)
                intervalOffSeconds = intent.getIntExtra(EXTRA_INTERVAL_OFF, intervalOffSeconds).coerceIn(1, 86400)
                useRootFallback = intent.getBooleanExtra(EXTRA_USE_ROOT, useRootFallback)
                vibrateOnToggle = intent.getBooleanExtra(EXTRA_VIBRATE, vibrateOnToggle)
                _state.update {
                    it.copy(activeCapability = controller.resolveCapability(useRootFallback))
                }
                if (_state.value.isRunning) {
                    updateNotification(_state.value)
                }
                return START_STICKY
            }

            ACTION_START -> {
                intervalOnSeconds = intent.getIntExtra(EXTRA_INTERVAL_ON, 5).coerceIn(1, 86400)
                intervalOffSeconds = intent.getIntExtra(EXTRA_INTERVAL_OFF, 5).coerceIn(1, 86400)
                useRootFallback = intent.getBooleanExtra(EXTRA_USE_ROOT, false)
                vibrateOnToggle = intent.getBooleanExtra(EXTRA_VIBRATE, true)
                startCycling()
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startCycling() {
        cycleJob?.cancel()
        acquireWakeLock()

        val startTargetOn = !controller.isSystemAirplaneModeOn()
        val initialPhaseMs = (if (startTargetOn) intervalOnSeconds else intervalOffSeconds) * 1000L
        val capability = controller.resolveCapability(useRootFallback)

        val initialState = CycleServiceState(
            isRunning = true,
            targetAirplaneOn = startTargetOn,
            remainingMillis = initialPhaseMs,
            currentPhaseTotalMillis = initialPhaseMs,
            completedToggles = 0,
            elapsedMillis = 0L,
            activeCapability = capability,
            lastStatusMessage = "",
            logs = _state.value.logs,
        )
        _state.value = initialState

        val notification = buildNotification(initialState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val sessionStartTime = System.currentTimeMillis()
        cycleJob = serviceScope.launch {
            var currentTargetOn = startTargetOn
            var lastNotifSecond = -1L

            while (isActive) {
                // Execute the toggle for currentTargetOn
                val result = controller.setAirplaneMode(
                    enabled = currentTargetOn,
                    useRootFallback = useRootFallback,
                )
                if (vibrateOnToggle && result.appliedDirectly) triggerShortHaptic()

                val now = System.currentTimeMillis()
                val newEntry = CycleLogEntry(
                    id = now,
                    timestampMillis = now,
                    targetOn = currentTargetOn,
                    appliedDirectly = result.appliedDirectly,
                    note = result.message,
                )

                val phaseDurationMs = (if (currentTargetOn) intervalOnSeconds else intervalOffSeconds) * 1000L
                val phaseEndTime = now + phaseDurationMs

                _state.update { prev ->
                    prev.copy(
                        isRunning = true,
                        targetAirplaneOn = currentTargetOn,
                        remainingMillis = phaseDurationMs,
                        currentPhaseTotalMillis = phaseDurationMs,
                        completedToggles = prev.completedToggles + if (result.appliedDirectly) 1 else 0,
                        elapsedMillis = now - sessionStartTime,
                        lastAppliedDirectly = result.appliedDirectly,
                        lastStatusMessage = result.message,
                        activeCapability = result.capabilityUsed,
                        pulseEventId = prev.pulseEventId + 1L,
                        logs = (listOf(newEntry) + prev.logs).take(30),
                    )
                }
                updateNotification(_state.value)

                // Countdown tick at ~10Hz for buttery-smooth progress ring animation
                while (isActive) {
                    val tickNow = System.currentTimeMillis()
                    val remaining = (phaseEndTime - tickNow).coerceAtLeast(0L)
                    val elapsed = tickNow - sessionStartTime

                    _state.update { prev ->
                        prev.copy(
                            remainingMillis = remaining,
                            elapsedMillis = elapsed,
                        )
                    }

                    val sec = (remaining + 999L) / 1000L
                    if (sec != lastNotifSecond) {
                        lastNotifSecond = sec
                        updateNotification(_state.value)
                    }

                    if (remaining <= 0L) break
                    delay(minOf(100L, remaining))
                }

                currentTargetOn = if (result.appliedDirectly) !currentTargetOn else !controller.isSystemAirplaneModeOn()
            }
        }
    }

    private fun stopCycling() {
        cycleJob?.cancel()
        cycleJob = null
        releaseWakeLock()

        _state.update { prev ->
            prev.copy(
                isRunning = false,
                remainingMillis = 0L,
                lastStatusMessage = "تم إيقاف الدورة",
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun triggerShortHaptic() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(60L)
                }
            }
        } catch (_: Exception) {
            // Safe ignore if vibration service unavailable
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "$packageName:AirplaneCycleWakeLock",
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                // Bounded wake lock refreshed safely for continuous cycling
                wakeLock?.acquire(12 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {
            // Do not crash if vendor restricts wake locks
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
            // Ignore
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: CycleServiceState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, AirplaneCycleService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val phaseLabel = if (state.targetAirplaneOn) "وضع الطائرة: تشغيل" else "وضع الطائرة: إيقاف"
        val secsLeft = ((state.remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
        val contentText = "$phaseLabel • التبديل التالي خلال ${formatDurationShort(secsLeft)} • دورات: ${state.completedToggles}"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_airplane)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notif_stop_action), stopPendingIntent)
            .build()
    }

    private fun updateNotification(state: CycleServiceState) {
        if (!controller.hasNotificationPermission()) return
        try {
            notificationManager?.notify(NOTIFICATION_ID, buildNotification(state))
        } catch (_: Exception) {
            // Safe ignore
        }
    }

    override fun onDestroy() {
        cycleJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "airplane_cycle_channel"
        const val NOTIFICATION_ID = 1042

        const val ACTION_START = "com.example.action.START_CYCLE"
        const val ACTION_STOP = "com.example.action.STOP_CYCLE"
        const val ACTION_UPDATE_CONFIG = "com.example.action.UPDATE_CONFIG"

        const val EXTRA_INTERVAL_ON = "extra_interval_on"
        const val EXTRA_INTERVAL_OFF = "extra_interval_off"
        const val EXTRA_USE_ROOT = "extra_use_root"
        const val EXTRA_VIBRATE = "extra_vibrate"

        private val _state = MutableStateFlow(CycleServiceState())
        val state: StateFlow<CycleServiceState> = _state.asStateFlow()

        fun start(
            context: Context,
            intervalOnSeconds: Int,
            intervalOffSeconds: Int,
            useRootFallback: Boolean,
            vibrateOnToggle: Boolean,
        ) {
            val intent = Intent(context, AirplaneCycleService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_INTERVAL_ON, intervalOnSeconds)
                putExtra(EXTRA_INTERVAL_OFF, intervalOffSeconds)
                putExtra(EXTRA_USE_ROOT, useRootFallback)
                putExtra(EXTRA_VIBRATE, vibrateOnToggle)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun updateConfig(
            context: Context,
            intervalOnSeconds: Int,
            intervalOffSeconds: Int,
            useRootFallback: Boolean,
            vibrateOnToggle: Boolean,
        ) {
            val intent = Intent(context, AirplaneCycleService::class.java).apply {
                action = ACTION_UPDATE_CONFIG
                putExtra(EXTRA_INTERVAL_ON, intervalOnSeconds)
                putExtra(EXTRA_INTERVAL_OFF, intervalOffSeconds)
                putExtra(EXTRA_USE_ROOT, useRootFallback)
                putExtra(EXTRA_VIBRATE, vibrateOnToggle)
            }
            if (_state.value.isRunning) {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AirplaneCycleService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun clearLogs() {
            _state.update { it.copy(logs = emptyList()) }
        }

        fun formatDurationShort(totalSeconds: Long): String {
            val h = totalSeconds / 3600
            val m = (totalSeconds % 3600) / 60
            val s = totalSeconds % 60
            return when {
                h > 0 -> String.format("%d:%02d:%02d", h, m, s)
                else -> String.format("%02d:%02d", m, s)
            }
        }
    }
}
