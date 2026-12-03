package com.example.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.winCoreDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wincore_preferences"
)

data class GlobalEmulatorPrefs(
    val globalTelemetryHud: Boolean = true,
    val controllerHaptics: Boolean = true,
    val autoTuneBox64: Boolean = true,
    val highContrastHud: Boolean = false,
    val telemetryIntervalMs: Int = 1500
)

class AppPreferences(private val context: Context) {

    private object Keys {
        val GLOBAL_HUD = booleanPreferencesKey("global_telemetry_hud")
        val HAPTICS = booleanPreferencesKey("controller_haptics")
        val AUTO_TUNE = booleanPreferencesKey("auto_tune_box64")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast_hud")
        val TELEMETRY_MS = intPreferencesKey("telemetry_interval_ms")
    }

    val prefsFlow: Flow<GlobalEmulatorPrefs> = context.winCoreDataStore.data.map { prefs ->
        GlobalEmulatorPrefs(
            globalTelemetryHud = prefs[Keys.GLOBAL_HUD] ?: true,
            controllerHaptics = prefs[Keys.HAPTICS] ?: true,
            autoTuneBox64 = prefs[Keys.AUTO_TUNE] ?: true,
            highContrastHud = prefs[Keys.HIGH_CONTRAST] ?: false,
            telemetryIntervalMs = prefs[Keys.TELEMETRY_MS] ?: 1500
        )
    }

    suspend fun setGlobalHud(enabled: Boolean) {
        context.winCoreDataStore.edit { it[Keys.GLOBAL_HUD] = enabled }
    }

    suspend fun setControllerHaptics(enabled: Boolean) {
        context.winCoreDataStore.edit { it[Keys.HAPTICS] = enabled }
    }

    suspend fun setAutoTuneBox64(enabled: Boolean) {
        context.winCoreDataStore.edit { it[Keys.AUTO_TUNE] = enabled }
    }

    suspend fun setHighContrastHud(enabled: Boolean) {
        context.winCoreDataStore.edit { it[Keys.HIGH_CONTRAST] = enabled }
    }

    suspend fun setTelemetryInterval(ms: Int) {
        context.winCoreDataStore.edit { it[Keys.TELEMETRY_MS] = ms }
    }
}
