package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map import com.example.system.AppUpdateManager

private val Context.cyclerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "airplane_cycler_prefs"
)

data class CyclerPreferences(
    val intervalOnSeconds: Int = 5,
    val intervalOffSeconds: Int = 5,
    val useSplitIntervals: Boolean = false,
    val useRootFallback: Boolean = false,
    val vibrateOnToggle: Boolean = true,
    val batteryPromptShownOnce: Boolean = false,
    val updateFeedUrl: String = AppUpdateManager.UPDATE_FEED_URL,
    val autoCheckUpdates: Boolean = false,
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val INTERVAL_ON_SECONDS = intPreferencesKey("interval_on_seconds")
        val INTERVAL_OFF_SECONDS = intPreferencesKey("interval_off_seconds")
        val USE_SPLIT_INTERVALS = booleanPreferencesKey("use_split_intervals")
        val USE_ROOT_FALLBACK = booleanPreferencesKey("use_root_fallback")
        val VIBRATE_ON_TOGGLE = booleanPreferencesKey("vibrate_on_toggle")
        val BATTERY_PROMPT_SHOWN = booleanPreferencesKey("battery_prompt_shown_once")
        val UPDATE_FEED_URL = androidx.datastore.preferences.core.stringPreferencesKey("update_feed_url")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    }

    val preferencesFlow: Flow<CyclerPreferences> = context.cyclerDataStore.data.map { prefs ->
        CyclerPreferences(
            intervalOnSeconds = (prefs[Keys.INTERVAL_ON_SECONDS] ?: 5).coerceIn(1, 86400),
            intervalOffSeconds = (prefs[Keys.INTERVAL_OFF_SECONDS] ?: 5).coerceIn(1, 86400),
            useSplitIntervals = prefs[Keys.USE_SPLIT_INTERVALS] ?: false,
            useRootFallback = prefs[Keys.USE_ROOT_FALLBACK] ?: false,
            vibrateOnToggle = prefs[Keys.VIBRATE_ON_TOGGLE] ?: true,
            batteryPromptShownOnce = prefs[Keys.BATTERY_PROMPT_SHOWN] ?: false,
            updateFeedUrl = AppUpdateManager.UPDATE_FEED_URL, // fixed; any stored value is ignored
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: false,
        )
    }

    suspend fun setSameIntervalSeconds(seconds: Int) {
        val safe = seconds.coerceIn(1, 86400)
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.INTERVAL_ON_SECONDS] = safe
            prefs[Keys.INTERVAL_OFF_SECONDS] = safe
        }
    }

    suspend fun setIntervalOnSeconds(seconds: Int) {
        val safe = seconds.coerceIn(1, 86400)
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.INTERVAL_ON_SECONDS] = safe
        }
    }

    suspend fun setIntervalOffSeconds(seconds: Int) {
        val safe = seconds.coerceIn(1, 86400)
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.INTERVAL_OFF_SECONDS] = safe
        }
    }

    suspend fun setUseSplitIntervals(enabled: Boolean) {
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.USE_SPLIT_INTERVALS] = enabled
        }
    }

    suspend fun setUseRootFallback(enabled: Boolean) {
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.USE_ROOT_FALLBACK] = enabled
        }
    }

    suspend fun setVibrateOnToggle(enabled: Boolean) {
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.VIBRATE_ON_TOGGLE] = enabled
        }
    }

    suspend fun markBatteryPromptShown() {
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.BATTERY_PROMPT_SHOWN] = true
        }
    }

    suspend fun setUpdateFeedUrl(url: String) {
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.UPDATE_FEED_URL] = AppUpdateManager.UPDATE_FEED_URL // locked, not user-editable
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.cyclerDataStore.edit { prefs ->
            prefs[Keys.AUTO_CHECK_UPDATES] = enabled
        }
    }
}
