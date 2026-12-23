package com.example.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CyclerPreferences
import com.example.data.PreferencesRepository
import com.example.service.AirplaneCycleService
import com.example.service.CycleServiceState
import com.example.system.AirplaneControlCapability
import com.example.system.AirplaneModeController
import com.example.system.AppUpdateManager
import com.example.system.UpdateCheckState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SystemStatusSnapshot(
    val isSystemAirplaneOn: Boolean = false,
    val isBatteryExempt: Boolean = false,
    val hasWriteSecureSettings: Boolean = false,
    val hasNotificationPermission: Boolean = true, val isAccessibilityEnabled: Boolean = false, val isBackgroundRestricted: Boolean = false,
    val capability: AirplaneControlCapability = AirplaneControlCapability.ASSISTED_SETTINGS,
)

data class MainUiState(
    val prefs: CyclerPreferences = CyclerPreferences(),
    val service: CycleServiceState = CycleServiceState(),
    val system: SystemStatusSnapshot = SystemStatusSnapshot(),
    val updateState: UpdateCheckState = UpdateCheckState.Idle,
    val activeDialogTarget: DurationTarget? = null,
    val showSetupSheet: Boolean = false,
    val setupSheetInitialTab: Int = 0,
    val showBatteryPromptDialog: Boolean = false,
)

enum class DurationTarget {
    SAME,
    ON_PHASE,
    OFF_PHASE,
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferencesRepo = PreferencesRepository(appContext)
    val controller = AirplaneModeController(appContext)
    val updateManager = AppUpdateManager(appContext)

    private val _systemStatus = MutableStateFlow(readSystemSnapshot(useRootFallback = false))
    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    private val _activeDialogTarget = MutableStateFlow<DurationTarget?>(null)
    private val _showSetupSheet = MutableStateFlow(false)
    private val _setupSheetTab = MutableStateFlow(0)
    private val _showBatteryPromptDialog = MutableStateFlow(false)

    private var didAutoCheckThisSession = false
    private var didCheckFirstLaunchBattery = false

    val uiState: StateFlow<MainUiState> = combine(
        preferencesRepo.preferencesFlow,
        AirplaneCycleService.state,
        _systemStatus,
        _updateState,
        combine(
            _activeDialogTarget,
            _showSetupSheet,
            _setupSheetTab,
            _showBatteryPromptDialog,
        ) { target, sheet, tab, batDialog ->
            DialogState(target, sheet, tab, batDialog)
        },
    ) { prefs, service, system, update, dialogs ->
        val updatedSystem = system.copy(
            capability = controller.resolveCapability(prefs.useRootFallback),
        )
        // First-launch gentle battery permission prompt if not yet exempt
        if (false && !didCheckFirstLaunchBattery && !system.isBatteryExempt && !prefs.batteryPromptShownOnce) {
            didCheckFirstLaunchBattery = true
            _showBatteryPromptDialog.value = true
        }
        // Optional auto-check for real updates when a valid HTTPS feed URL is configured
        if (!didAutoCheckThisSession && prefs.autoCheckUpdates) {
            didAutoCheckThisSession = true
            checkForUpdates()
        }
        MainUiState(
            prefs = prefs,
            service = service,
            system = updatedSystem,
            updateState = update,
            activeDialogTarget = dialogs.target,
            showSetupSheet = dialogs.sheet,
            setupSheetInitialTab = dialogs.tab,
            showBatteryPromptDialog = dialogs.batteryDialog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(system = readSystemSnapshot(false)),
    )

    private data class DialogState(
        val target: DurationTarget?,
        val sheet: Boolean,
        val tab: Int,
        val batteryDialog: Boolean,
    )

    private fun readSystemSnapshot(useRootFallback: Boolean): SystemStatusSnapshot {
        return SystemStatusSnapshot(
            isSystemAirplaneOn = controller.isSystemAirplaneModeOn(),
            isBatteryExempt = controller.isIgnoringBatteryOptimizations(),
            hasWriteSecureSettings = controller.hasWriteSecureSettings(),
            hasNotificationPermission = controller.hasNotificationPermission(), isAccessibilityEnabled = controller.isAccessibilityEnabled(), isBackgroundRestricted = controller.isBackgroundRestricted(),
            capability = controller.resolveCapability(useRootFallback),
        )
    }

    fun refreshSystemStatus() {
        val currentRoot = uiState.value.prefs.useRootFallback
        _systemStatus.value = readSystemSnapshot(currentRoot)
    }

    fun toggleCycling() {
        val current = uiState.value
        if (current.service.isRunning) {
            AirplaneCycleService.stop(appContext)
        } else {
            val onSec = current.prefs.intervalOnSeconds
            val offSec = if (current.prefs.useSplitIntervals) {
                current.prefs.intervalOffSeconds
            } else {
                onSec
            }
            AirplaneCycleService.start(
                context = appContext,
                intervalOnSeconds = onSec,
                intervalOffSeconds = offSec,
                useRootFallback = current.prefs.useRootFallback,
                vibrateOnToggle = current.prefs.vibrateOnToggle,
            )
        }
    }

    fun setSameIntervalSeconds(seconds: Int) {
        val safe = seconds.coerceIn(1, 86400)
        viewModelScope.launch {
            preferencesRepo.setSameIntervalSeconds(safe)
            syncServiceConfig(onSec = safe, offSec = safe)
        }
    }

    fun setIntervalOnSeconds(seconds: Int) {
        val safe = seconds.coerceIn(1, 86400)
        val current = uiState.value.prefs
        viewModelScope.launch {
            preferencesRepo.setIntervalOnSeconds(safe)
            val effectiveOff = if (current.useSplitIntervals) current.intervalOffSeconds else safe
            syncServiceConfig(onSec = safe, offSec = effectiveOff)
        }
    }

    fun setIntervalOffSeconds(seconds: Int) {
        val safe = seconds.coerceIn(1, 86400)
        val current = uiState.value.prefs
        viewModelScope.launch {
            preferencesRepo.setIntervalOffSeconds(safe)
            syncServiceConfig(onSec = current.intervalOnSeconds, offSec = safe)
        }
    }

    fun stepDuration(target: DurationTarget, deltaSeconds: Int) {
        val prefs = uiState.value.prefs
        when (target) {
            DurationTarget.SAME -> setSameIntervalSeconds(prefs.intervalOnSeconds + deltaSeconds)
            DurationTarget.ON_PHASE -> setIntervalOnSeconds(prefs.intervalOnSeconds + deltaSeconds)
            DurationTarget.OFF_PHASE -> setIntervalOffSeconds(prefs.intervalOffSeconds + deltaSeconds)
        }
    }

    fun setUseSplitIntervals(enabled: Boolean) {
        val current = uiState.value.prefs
        viewModelScope.launch {
            preferencesRepo.setUseSplitIntervals(enabled)
            val offSec = if (enabled) current.intervalOffSeconds else current.intervalOnSeconds
            syncServiceConfig(onSec = current.intervalOnSeconds, offSec = offSec)
        }
    }

    fun setUseRootFallback(enabled: Boolean) {
        val current = uiState.value.prefs
        viewModelScope.launch {
            preferencesRepo.setUseRootFallback(enabled)
            _systemStatus.update {
                it.copy(capability = controller.resolveCapability(enabled))
            }
            val offSec = if (current.useSplitIntervals) current.intervalOffSeconds else current.intervalOnSeconds
            syncServiceConfig(onSec = current.intervalOnSeconds, offSec = offSec, useRoot = enabled)
        }
    }

    fun setVibrateOnToggle(enabled: Boolean) {
        val current = uiState.value.prefs
        viewModelScope.launch {
            preferencesRepo.setVibrateOnToggle(enabled)
            val offSec = if (current.useSplitIntervals) current.intervalOffSeconds else current.intervalOnSeconds
            syncServiceConfig(onSec = current.intervalOnSeconds, offSec = offSec, vibrate = enabled)
        }
    }

    private fun syncServiceConfig(
        onSec: Int,
        offSec: Int,
        useRoot: Boolean = uiState.value.prefs.useRootFallback,
        vibrate: Boolean = uiState.value.prefs.vibrateOnToggle,
    ) {
        AirplaneCycleService.updateConfig(
            context = appContext,
            intervalOnSeconds = onSec,
            intervalOffSeconds = offSec,
            useRootFallback = useRoot,
            vibrateOnToggle = vibrate,
        )
    }

    fun openDurationDialog(target: DurationTarget) {
        _activeDialogTarget.value = target
    }

    fun dismissDurationDialog() {
        _activeDialogTarget.value = null
    }

    fun openSetupSheet(tabIndex: Int = 0) {
        _setupSheetTab.value = tabIndex
        _showSetupSheet.value = true
    }

    fun dismissSetupSheet() {
        _showSetupSheet.value = false
    }

    fun dismissBatteryPromptDialog() {
        _showBatteryPromptDialog.value = false
        viewModelScope.launch {
            preferencesRepo.markBatteryPromptShown()
        }
    }

    fun markBatteryPromptShown() {
        _showBatteryPromptDialog.value = false
        viewModelScope.launch {
            preferencesRepo.markBatteryPromptShown()
        }
    }

    fun batteryOptimizationIntent(): Intent = controller.buildBatteryOptimizationIntent()

    fun airplaneSettingsIntent(): Intent = controller.buildAirplaneSettingsIntent() fun accessibilitySettingsIntent(): Intent = controller.buildAccessibilitySettingsIntent() fun appDetailsIntent(): Intent = controller.buildAppDetailsIntent() fun notificationSettingsIntent(): Intent = controller.buildNotificationSettingsIntent() fun batterySettingsIntent(): Intent = controller.buildBatterySettingsIntent()

    fun adbCommand(): String = controller.adbGrantCommand()

    fun clearLogs() {
        AirplaneCycleService.clearLogs()
    }

    fun saveUpdateFeedUrl(url: String) {
        viewModelScope.launch {
            preferencesRepo.setUpdateFeedUrl(url)
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.setAutoCheckUpdates(enabled)
        }
    }

    fun checkForUpdates(@Suppress("UNUSED_PARAMETER") urlOverride: String? = null) { // argument ignored: feed is locked
        // Feed is fixed in AppUpdateManager.UPDATE_FEED_URL and cannot be changed by the user.
        _updateState.value = UpdateCheckState.Checking
        viewModelScope.launch {
            if (false) {
                preferencesRepo.setUpdateFeedUrl(AppUpdateManager.UPDATE_FEED_URL)
            }
            _updateState.value = updateManager.checkForUpdate()
        }
    }

    fun downloadUpdate(url: String): Boolean = updateManager.openDownloadUrl(url)
}
