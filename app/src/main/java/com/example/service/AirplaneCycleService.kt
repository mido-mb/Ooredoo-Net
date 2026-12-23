package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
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

/**
 * Foreground service that keeps toggling airplane mode.
 *
 * v1.5 background fixes:
 * - The schedule is anchored to the session start (see [CycleScheduler]):
 *   the Quick Settings press happens inside the phase, so intervals no
 *   longer drift by the press duration.
 * - Running state + settings are persisted synchronously, so when
 *   Android kills the process and restarts this sticky service with an
 *   empty intent, the cycle resumes instead of stopping.
 * - The WakeLock is renewed long before its timeout, forever, while
 *   the cycle runs (it used to expire silently after 12 hours).
 * - The counter ticks at 100 ms only while the UI is visible, and once
 *   per second in the background.
 * - A failed toggle is never counted, never flips the target, and is
 *   retried with backoff against the real system state.
 */
class AirplaneCycleService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var cycleJob: Job? = null
    private var wakeLockJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeLockExpiresAtElapsed: Long = 0L
    private lateinit var controller: AirplaneModeController
    private var notificationManager: NotificationManager? = null

    private var intervalOnSeconds: Int = 5
    private var intervalOffSeconds: Int = 5
    private var useRootFallback: Boolean = false
    private var vibrateOnToggle: Boolean = true

    // Live phase bookkeeping, mirrored to disk by persistSession().
    private var sessionStartMillis: Long = 0L
    private var phaseScheduledStartMillis: Long = 0L
    private var phaseEndMillis: Long = 0L
    private var currentTargetOn: Boolean = false
    private var phaseApplied: Boolean = false
    private var completedToggles: Int = 0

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
                _state.update { it.copy(activeCapability = controller.resolveCapability(useRootFallback)) }
                if (cycleJob?.isActive == true) {
                    // Re-anchor the current phase end to the new intervals.
                    if (phaseApplied) {
                        phaseEndMillis = CycleScheduler.anchoredPhaseEndMillis(
                            phaseScheduledStartMillis, currentTargetOn,
                            intervalOnSeconds, intervalOffSeconds, System.currentTimeMillis(),
                        )
                    }
                    persistSession(running = true)
                    updateNotification(_state.value)
                } else if (!restoreIfNeeded()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                return START_STICKY
            }
            ACTION_START -> {
                intervalOnSeconds = intent.getIntExtra(EXTRA_INTERVAL_ON, 5).coerceIn(1, 86400)
                intervalOffSeconds = intent.getIntExtra(EXTRA_INTERVAL_OFF, 5).coerceIn(1, 86400)
                useRootFallback = intent.getBooleanExtra(EXTRA_USE_ROOT, false)
                vibrateOnToggle = intent.getBooleanExtra(EXTRA_VIBRATE, true)
                startCycling(restored = null)
                return START_STICKY
            }
            else -> {
                // Empty intent: Android killed the process and restarted
                // this sticky service. Resume the persisted cycle if one
                // was running; only stop when there is nothing to resume.
                return if (restoreIfNeeded()) START_STICKY else {
                    stopSelf()
                    START_NOT_STICKY
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Swiping the app away must not stop a running cycle. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        // Intentionally keep cycling: the foreground service + persistent
        // notification stay, and the persisted session can restore us.
        super.onTaskRemoved(rootIntent)
    }

    private fun restoreIfNeeded(): Boolean {
        if (cycleJob?.isActive == true) return true
        val persisted = loadPersistedSession()
        val plan = CycleScheduler.restorePlan(
            persisted, System.currentTimeMillis(), controller.isSystemAirplaneModeOn(),
        ) ?: return false
        intervalOnSeconds = persisted.intervalOnSeconds
        intervalOffSeconds = persisted.intervalOffSeconds
        useRootFallback = persisted.useRootFallback
        vibrateOnToggle = persisted.vibrateOnToggle
        startCycling(restored = plan)
        return true
    }

    private fun startCycling(restored: RestorePlan?) {
        cycleJob?.cancel()
        acquireWakeLock()
        startWakeLockRenewal()

        val now = System.currentTimeMillis()
        if (restored != null) {
            sessionStartMillis = restored.sessionStartMillis
            phaseScheduledStartMillis = restored.phaseScheduledStartMillis
            phaseEndMillis = restored.phaseEndMillis
            currentTargetOn = restored.targetOn
            phaseApplied = restored.phaseApplied
            completedToggles = restored.completedToggles
        } else {
            sessionStartMillis = now
            phaseScheduledStartMillis = now
            currentTargetOn = !controller.isSystemAirplaneModeOn()
            phaseApplied = false
            completedToggles = 0
            phaseEndMillis = now + CycleScheduler.phaseDurationMillis(
                currentTargetOn, intervalOnSeconds, intervalOffSeconds,
            )
        }
        persistSession(running = true)

        val phaseMs = CycleScheduler.phaseDurationMillis(currentTargetOn, intervalOnSeconds, intervalOffSeconds)
        val initialState = CycleServiceState(
            isRunning = true,
            targetAirplaneOn = currentTargetOn,
            remainingMillis = (phaseEndMillis - now).coerceAtLeast(0L),
            currentPhaseTotalMillis = phaseMs,
            completedToggles = completedToggles,
            elapsedMillis = (now - sessionStartMillis).coerceAtLeast(0L),
            activeCapability = controller.resolveCapability(useRootFallback),
            lastStatusMessage = if (restored != null) {
                "رجعنا نكملو الدورة بعد ما النظام وقّف التطبيق في الخلفية"
            } else {
                ""
            },
            logs = _state.value.logs,
        )
        _state.value = initialState
        startForegroundSafely(buildNotification(initialState))

        cycleJob = serviceScope.launch {
            var failedAttempts = 0
            var lastNotifSecond = -1L

            while (isActive) {
                if (!phaseApplied) {
                    // Reconcile with reality first: if the system is
                    // already in the target state, do not press anything
                    // and do not count a toggle we did not make.
                    if (controller.isSystemAirplaneModeOn() == currentTargetOn) {
                        phaseApplied = true
                        failedAttempts = 0
                        phaseEndMillis = CycleScheduler.anchoredPhaseEndMillis(
                            phaseScheduledStartMillis, currentTargetOn,
                            intervalOnSeconds, intervalOffSeconds, System.currentTimeMillis(),
                        )
                        persistSession(running = true)
                        publishState(
                            message = "حالة النظام مطابقة للهدف من قبل — ما احتاجش تبديل",
                            applied = true,
                        )
                    } else {
                        val result = controller.setAirplaneMode(currentTargetOn, useRootFallback)
                        val verified = result.appliedDirectly &&
                            controller.isSystemAirplaneModeOn() == currentTargetOn
                        val nowAfter = System.currentTimeMillis()
                        if (verified) {
                            if (vibrateOnToggle) triggerShortHaptic()
                            completedToggles += 1
                            phaseApplied = true
                            failedAttempts = 0
                            // Anchored: the press time is inside the phase.
                            phaseEndMillis = CycleScheduler.anchoredPhaseEndMillis(
                                phaseScheduledStartMillis, currentTargetOn,
                                intervalOnSeconds, intervalOffSeconds, nowAfter,
                            )
                            persistSession(running = true)
                            publishState(result.message, applied = true, logNote = result.message)
                        } else {
                            // Honest failure: not counted, target NOT
                            // flipped, retried with backoff. The message
                            // says why (e.g. locked screen) in Arabic.
                            failedAttempts += 1
                            val retryMs = CycleScheduler.retryDelayMillis(failedAttempts)
                            val reason = if (result.appliedDirectly) {
                                "ما تبدّلش وضع الطائرة: الحالة الحقيقية في النظام ما تطابقش الهدف. ما حسبناهاش دورة."
                            } else {
                                result.message
                            }
                            val message = reason +
                                " غادي نعاودو المحاولة بعد " + (retryMs / 1000) +
                                " ثواني، بلا ما نحسبوها دورة وبلا ما نبدلو الهدف."
                            persistSession(running = true)
                            publishState(message, applied = false, logNote = message)
                            updateNotification(_state.value)
                            delay(retryMs)
                            continue
                        }
                    }
                    updateNotification(_state.value)
                }

                // Wait until the anchored deadline. 100 ms ticks only
                // while the UI is visible; 1 s ticks in the background.
                while (isActive) {
                    val tickNow = System.currentTimeMillis()
                    val remaining = (phaseEndMillis - tickNow).coerceAtLeast(0L)
                    _state.update { prev ->
                        prev.copy(
                            remainingMillis = remaining,
                            elapsedMillis = (tickNow - sessionStartMillis).coerceAtLeast(0L),
                            completedToggles = completedToggles,
                            targetAirplaneOn = currentTargetOn,
                        )
                    }
                    val sec = (remaining + 999L) / 1000L
                    if (sec != lastNotifSecond && (sec <= 10L || sec % 5L == 0L || !uiVisible)) {
                        lastNotifSecond = sec
                        updateNotification(_state.value)
                    }
                    if (remaining <= 0L) break
                    delay(CycleScheduler.tickDelayMillis(uiVisible, remaining))
                }
                if (!isActive) break

                // Next phase starts at the previous deadline (anchor),
                // not at "now", so press time never accumulates drift.
                phaseScheduledStartMillis = phaseEndMillis
                currentTargetOn = !currentTargetOn
                phaseApplied = false
                phaseEndMillis = phaseScheduledStartMillis + CycleScheduler.phaseDurationMillis(
                    currentTargetOn, intervalOnSeconds, intervalOffSeconds,
                )
                persistSession(running = true)
            }
        }
    }

    private fun publishState(message: String, applied: Boolean, logNote: String? = null) {
        val now = System.currentTimeMillis()
        _state.update { prev ->
            prev.copy(
                isRunning = true,
                targetAirplaneOn = currentTargetOn,
                remainingMillis = (phaseEndMillis - now).coerceAtLeast(0L),
                currentPhaseTotalMillis = CycleScheduler.phaseDurationMillis(
                    currentTargetOn, intervalOnSeconds, intervalOffSeconds,
                ),
                completedToggles = completedToggles,
                elapsedMillis = (now - sessionStartMillis).coerceAtLeast(0L),
                lastAppliedDirectly = applied,
                lastStatusMessage = message,
                activeCapability = controller.resolveCapability(useRootFallback),
                pulseEventId = if (applied) prev.pulseEventId + 1L else prev.pulseEventId,
                logs = if (logNote != null) {
                    (listOf(
                        CycleLogEntry(now, now, currentTargetOn, applied, logNote),
                    ) + prev.logs).take(30)
                } else {
                    prev.logs
                },
            )
        }
    }

    private fun stopCycling() {
        cycleJob?.cancel()
        cycleJob = null
        wakeLockJob?.cancel()
        wakeLockJob = null
        releaseWakeLock()
        // Clear the persisted session first, so a sticky restart after
        // an explicit stop does not resurrect the cycle.
        persistSession(running = false)
        _state.update { prev ->
            prev.copy(isRunning = false, remainingMillis = 0L, lastStatusMessage = "تم إيقاف الدورة")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // --- Persistence (synchronous commit: apply() can be lost on kill) ---

    private fun sessionPrefs(): SharedPreferences =
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persistSession(running: Boolean) {
        try {
            sessionPrefs().edit()
                .putBoolean(KEY_RUNNING, running)
                .putInt(KEY_INTERVAL_ON, intervalOnSeconds)
                .putInt(KEY_INTERVAL_OFF, intervalOffSeconds)
                .putBoolean(KEY_USE_ROOT, useRootFallback)
                .putBoolean(KEY_VIBRATE, vibrateOnToggle)
                .putLong(KEY_SESSION_START, sessionStartMillis)
                .putLong(KEY_PHASE_START, phaseScheduledStartMillis)
                .putLong(KEY_PHASE_END, phaseEndMillis)
                .putBoolean(KEY_TARGET_ON, currentTargetOn)
                .putBoolean(KEY_PHASE_APPLIED, phaseApplied)
                .putInt(KEY_COMPLETED, completedToggles)
                .commit()
        } catch (_: Exception) {
            // Never crash the cycle over persistence.
        }
    }

    private fun loadPersistedSession(): PersistedCycle {
        val prefs = sessionPrefs()
        return PersistedCycle(
            running = prefs.getBoolean(KEY_RUNNING, false),
            intervalOnSeconds = prefs.getInt(KEY_INTERVAL_ON, 5).coerceIn(1, 86400),
            intervalOffSeconds = prefs.getInt(KEY_INTERVAL_OFF, 5).coerceIn(1, 86400),
            useRootFallback = prefs.getBoolean(KEY_USE_ROOT, false),
            vibrateOnToggle = prefs.getBoolean(KEY_VIBRATE, true),
            sessionStartMillis = prefs.getLong(KEY_SESSION_START, 0L),
            phaseScheduledStartMillis = prefs.getLong(KEY_PHASE_START, 0L),
            phaseEndMillis = prefs.getLong(KEY_PHASE_END, 0L),
            targetOn = prefs.getBoolean(KEY_TARGET_ON, false),
            phaseApplied = prefs.getBoolean(KEY_PHASE_APPLIED, false),
            completedToggles = prefs.getInt(KEY_COMPLETED, 0),
        )
    }

    // --- WakeLock with renewal ---

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    packageName + ":AirplaneCycleWakeLock",
                )?.apply { setReferenceCounted(false) }
            }
            // Re-acquire even if held: this extends the timeout, so the
            // lock never silently expires mid-cycle like the old 12 h cap.
            wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MILLIS)
            wakeLockExpiresAtElapsed = SystemClock.elapsedRealtime() + WAKE_LOCK_TIMEOUT_MILLIS
        } catch (_: Exception) {
            // Do not crash if the vendor restricts wake locks.
        }
    }

    private fun startWakeLockRenewal() {
        wakeLockJob?.cancel()
        wakeLockJob = serviceScope.launch {
            while (isActive) {
                delay(WAKE_LOCK_RENEW_MILLIS)
                if (_state.value.isRunning) acquireWakeLock()
            }
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
            // Ignore.
        }
        wakeLockExpiresAtElapsed = 0L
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
            // Safe ignore if vibration service unavailable.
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
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, AirplaneCycleService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val phaseLabel = if (state.targetAirplaneOn) "وضع الطائرة: تشغيل" else "وضع الطائرة: إيقاف"
        val secsLeft = ((state.remainingMillis + 999L) / 1000L).coerceAtLeast(0L)
        val failed = state.lastAppliedDirectly == false && state.lastStatusMessage.isNotEmpty()
        val contentText = if (failed) {
            state.lastStatusMessage
        } else {
            phaseLabel + " • التبديل التالي خلال " + formatDurationShort(secsLeft) +
                " • دورات: " + state.completedToggles
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_airplane)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notif_stop_action), stopPendingIntent)
            .build()
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIFICATION_ID, notification)
            } catch (_: Exception) {
                // The cycle still runs; the notification update below
                // keeps the user informed where the system allows it.
            }
        }
    }

    private fun updateNotification(state: CycleServiceState) {
        if (!controller.hasNotificationPermission()) return
        try {
            notificationManager?.notify(NOTIFICATION_ID, buildNotification(state))
        } catch (_: Exception) {
            // Safe ignore.
        }
    }

    override fun onDestroy() {
        cycleJob?.cancel()
        wakeLockJob?.cancel()
        releaseWakeLock()
        // Do NOT clear the persisted session here: onDestroy also runs
        // when Android kills us, and the sticky restart must resume.
        // Only an explicit stop (stopCycling) clears it.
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

        private const val PREFS_NAME = "airplane_cycle_session"
        private const val KEY_RUNNING = "running"
        private const val KEY_INTERVAL_ON = "interval_on"
        private const val KEY_INTERVAL_OFF = "interval_off"
        private const val KEY_USE_ROOT = "use_root"
        private const val KEY_VIBRATE = "vibrate"
        private const val KEY_SESSION_START = "session_start"
        private const val KEY_PHASE_START = "phase_start"
        private const val KEY_PHASE_END = "phase_end"
        private const val KEY_TARGET_ON = "target_on"
        private const val KEY_PHASE_APPLIED = "phase_applied"
        private const val KEY_COMPLETED = "completed"

        private const val WAKE_LOCK_TIMEOUT_MILLIS = 60L * 60L * 1000L
        private const val WAKE_LOCK_RENEW_MILLIS = 25L * 60L * 1000L

        private val _state = MutableStateFlow(CycleServiceState())
        val state: StateFlow<CycleServiceState> = _state.asStateFlow()

        /** Set by MainActivity; drives the 100 ms vs 1 s tick cadence. */
        @Volatile
        var uiVisible: Boolean = false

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
            val persistedRunning = context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_RUNNING, false)
            if (_state.value.isRunning || persistedRunning) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (_: Exception) {
                    try {
                        context.startService(intent)
                    } catch (_: Exception) {
                        // Service will pick the settings up on restore.
                    }
                }
            }
        }

        fun stop(context: Context) {
            // Clear the persisted flag immediately, even if the service
            // process is currently dead, so it cannot resurrect.
            try {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_RUNNING, false).commit()
            } catch (_: Exception) {
                // Ignore.
            }
            _state.update { it.copy(isRunning = false, remainingMillis = 0L) }
            try {
                val intent = Intent(context, AirplaneCycleService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            } catch (_: Exception) {
                // Already dead; the cleared flag above is what matters.
            }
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
