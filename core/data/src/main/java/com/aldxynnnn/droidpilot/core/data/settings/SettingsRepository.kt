package com.aldxynnnn.droidpilot.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aldxynnnn.droidpilot.core.model.AppLanguage
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "droidpilot_settings",
)

/**
 * Mengelola konfigurasi Hybrid (Managed Proxy vs BYOK), API key terenkripsi, batas langkah, dan App Blocklist.
 */
class SettingsRepository(
    context: Context,
    private val defaultProxyUrl: String,
    private val secretCipher: SecretCipher = AndroidKeystoreCipher(),
) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.settingsDataStore

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> mapPreferencesToSettings(prefs) }

    suspend fun ensureInitialized() {
        dataStore.edit { prefs ->
            if (prefs[KEY_DEVICE_ID].isNullOrBlank()) {
                prefs[KEY_DEVICE_ID] = UUID.randomUUID().toString()
            }
            if (prefs[KEY_BLOCKLIST_INITIALIZED] != true) {
                prefs[KEY_BLOCKED_PACKAGES] = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
                prefs[KEY_BLOCKLIST_INITIALIZED] = true
            }
        }
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun updateLlmMode(mode: LlmMode) {
        dataStore.edit { prefs ->
            prefs[KEY_LLM_MODE] = mode.name
            val currentModel = prefs[KEY_MODEL_NAME].orEmpty()
            if (mode == LlmMode.BYOK_GEMINI && (currentModel.isBlank() || currentModel == LlmProviderConfig.DEFAULT_OPENAI_MODEL)) {
                prefs[KEY_MODEL_NAME] = LlmProviderConfig.DEFAULT_GEMINI_MODEL
            } else if (mode == LlmMode.BYOK_OPENAI_COMPATIBLE && (currentModel.isBlank() || currentModel == LlmProviderConfig.DEFAULT_GEMINI_MODEL)) {
                prefs[KEY_MODEL_NAME] = LlmProviderConfig.DEFAULT_OPENAI_MODEL
            }
        }
    }

    suspend fun updateProxyUrl(url: String) {
        dataStore.edit { prefs ->
            prefs[KEY_PROXY_URL] = url.trim()
        }
    }

    suspend fun resetProxyUrlToDefault() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_PROXY_URL)
        }
    }

    suspend fun updateApiKey(plainApiKey: String) {
        val trimmed = plainApiKey.trim()
        dataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(KEY_ENCRYPTED_API_KEY)
            } else {
                prefs[KEY_ENCRYPTED_API_KEY] = secretCipher.encrypt(trimmed)
            }
        }
    }

    suspend fun updateByokBaseUrl(baseUrl: String) {
        dataStore.edit { prefs ->
            prefs[KEY_BYOK_BASE_URL] = baseUrl.trim()
        }
    }

    suspend fun updateModelName(modelName: String) {
        dataStore.edit { prefs ->
            prefs[KEY_MODEL_NAME] = modelName.trim()
        }
    }

    suspend fun updateMaxSteps(maxSteps: Int) {
        val clamped = maxSteps.coerceIn(AppSettings.MIN_MAX_STEPS, AppSettings.MAX_MAX_STEPS)
        dataStore.edit { prefs ->
            prefs[KEY_MAX_STEPS] = clamped
        }
    }

    suspend fun updateStepDelayMs(delayMs: Long) {
        val clamped = delayMs.coerceIn(AppSettings.MIN_STEP_DELAY_MS, AppSettings.MAX_STEP_DELAY_MS)
        dataStore.edit { prefs ->
            prefs[KEY_STEP_DELAY_MS] = clamped
        }
    }

    suspend fun addBlockedPackage(packageName: String) {
        val normalized = packageName.trim().lowercase()
        if (normalized.isBlank()) return
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLOCKED_PACKAGES] ?: DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
            prefs[KEY_BLOCKED_PACKAGES] = current + normalized
            prefs[KEY_BLOCKLIST_INITIALIZED] = true
        }
    }

    suspend fun removeBlockedPackage(packageName: String) {
        val normalized = packageName.trim().lowercase()
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLOCKED_PACKAGES] ?: DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
            prefs[KEY_BLOCKED_PACKAGES] = current - normalized
            prefs[KEY_BLOCKLIST_INITIALIZED] = true
        }
    }

    suspend fun resetBlockedPackagesToDefault() {
        dataStore.edit { prefs ->
            prefs[KEY_BLOCKED_PACKAGES] = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
            prefs[KEY_BLOCKLIST_INITIALIZED] = true
        }
    }

    suspend fun updateRemainingDailyQuota(remaining: Int?) {
        dataStore.edit { prefs ->
            if (remaining == null) {
                prefs.remove(KEY_REMAINING_DAILY_QUOTA)
                prefs.remove(KEY_QUOTA_UPDATED_UTC_DAY)
            } else {
                prefs[KEY_REMAINING_DAILY_QUOTA] = remaining.coerceAtLeast(0)
                prefs[KEY_QUOTA_UPDATED_UTC_DAY] = currentUtcDayString()
            }
        }
    }

    suspend fun updateUseMockAiInDebug(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_USE_MOCK_AI_IN_DEBUG] = enabled
        }
    }

    suspend fun updateMissionControlEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_MISSION_CONTROL_ENABLED] = enabled
        }
    }

    suspend fun updateMissionControlPort(port: Int) {
        val clamped = port.coerceIn(AppSettings.MIN_MISSION_CONTROL_PORT, AppSettings.MAX_MISSION_CONTROL_PORT)
        dataStore.edit { prefs ->
            prefs[KEY_MISSION_CONTROL_PORT] = clamped
        }
    }

    suspend fun updateThemeMode(themeMode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = themeMode.name
        }
    }

    suspend fun updateLanguage(language: AppLanguage) {
        dataStore.edit { prefs ->
            prefs[KEY_APP_LANGUAGE] = language.name
        }
    }

    private fun mapPreferencesToSettings(prefs: Preferences): AppSettings {
        val mode = prefs[KEY_LLM_MODE]
            ?.let { raw -> enumValues<LlmMode>().firstOrNull { it.name == raw } }
            ?: LlmMode.MANAGED_PROXY

        val storedProxyUrl = prefs[KEY_PROXY_URL].orEmpty().trim()
        val effectiveProxyUrl = storedProxyUrl.ifBlank { defaultProxyUrl }

        val deviceId = prefs[KEY_DEVICE_ID].orEmpty()
        val decryptedApiKey = prefs[KEY_ENCRYPTED_API_KEY]?.let { secretCipher.decrypt(it) }.orEmpty()
        val baseUrl = prefs[KEY_BYOK_BASE_URL]?.takeIf { it.isNotBlank() }
            ?: LlmProviderConfig.DEFAULT_OPENAI_BASE_URL
        val defaultModel = if (mode == LlmMode.BYOK_OPENAI_COMPATIBLE) {
            LlmProviderConfig.DEFAULT_OPENAI_MODEL
        } else {
            LlmProviderConfig.DEFAULT_GEMINI_MODEL
        }
        val modelName = prefs[KEY_MODEL_NAME]?.takeIf { it.isNotBlank() } ?: defaultModel

        val maxSteps = (prefs[KEY_MAX_STEPS] ?: AppSettings.DEFAULT_MAX_STEPS)
            .coerceIn(AppSettings.MIN_MAX_STEPS, AppSettings.MAX_MAX_STEPS)
        val stepDelayMs = (prefs[KEY_STEP_DELAY_MS] ?: AppSettings.DEFAULT_STEP_DELAY_MS)
            .coerceIn(AppSettings.MIN_STEP_DELAY_MS, AppSettings.MAX_STEP_DELAY_MS)

        val blockedPackages = if (prefs[KEY_BLOCKLIST_INITIALIZED] == true) {
            prefs[KEY_BLOCKED_PACKAGES] ?: emptySet()
        } else {
            DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES
        }

        val missionControlPort = (prefs[KEY_MISSION_CONTROL_PORT] ?: AppSettings.DEFAULT_MISSION_CONTROL_PORT)
            .coerceIn(AppSettings.MIN_MISSION_CONTROL_PORT, AppSettings.MAX_MISSION_CONTROL_PORT)

        val themeMode = prefs[KEY_THEME_MODE]
            ?.let { raw -> enumValues<ThemeMode>().firstOrNull { it.name == raw } }
            ?: ThemeMode.SYSTEM

        val language = prefs[KEY_APP_LANGUAGE]
            ?.let { raw -> enumValues<AppLanguage>().firstOrNull { it.name == raw } }
            ?: AppLanguage.INDONESIAN

        val quotaDay = prefs[KEY_QUOTA_UPDATED_UTC_DAY]
        val remainingDailyQuota = if (quotaDay != null && quotaDay != currentUtcDayString()) {
            null
        } else {
            prefs[KEY_REMAINING_DAILY_QUOTA]
        }

        return AppSettings(
            llmConfig = LlmProviderConfig(
                mode = mode,
                proxyUrl = effectiveProxyUrl,
                deviceId = deviceId,
                apiKey = decryptedApiKey,
                baseUrl = baseUrl,
                modelName = modelName,
            ),
            maxSteps = maxSteps,
            stepDelayMs = stepDelayMs,
            blockedPackages = blockedPackages.toSortedSet(),
            remainingDailyQuota = remainingDailyQuota,
            useMockAiInDebug = prefs[KEY_USE_MOCK_AI_IN_DEBUG] ?: false,
            missionControlEnabled = prefs[KEY_MISSION_CONTROL_ENABLED] ?: false,
            missionControlPort = missionControlPort,
            themeMode = themeMode,
            language = language,
        )
    }

    private fun currentUtcDayString(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        formatter.timeZone = TimeZone.getTimeZone("UTC")
        return formatter.format(Date())
    }

    private companion object {
        val KEY_DEVICE_ID = stringPreferencesKey("device_id")
        val KEY_LLM_MODE = stringPreferencesKey("llm_mode")
        val KEY_PROXY_URL = stringPreferencesKey("proxy_url")
        val KEY_ENCRYPTED_API_KEY = stringPreferencesKey("encrypted_api_key")
        val KEY_BYOK_BASE_URL = stringPreferencesKey("byok_base_url")
        val KEY_MODEL_NAME = stringPreferencesKey("model_name")
        val KEY_MAX_STEPS = intPreferencesKey("max_steps")
        val KEY_STEP_DELAY_MS = longPreferencesKey("step_delay_ms")
        val KEY_BLOCKED_PACKAGES = stringSetPreferencesKey("blocked_packages")
        val KEY_BLOCKLIST_INITIALIZED = booleanPreferencesKey("blocklist_initialized")
        val KEY_REMAINING_DAILY_QUOTA = intPreferencesKey("remaining_daily_quota")
        val KEY_QUOTA_UPDATED_UTC_DAY = stringPreferencesKey("quota_updated_utc_day")
        val KEY_USE_MOCK_AI_IN_DEBUG = booleanPreferencesKey("use_mock_ai_in_debug")
        val KEY_MISSION_CONTROL_ENABLED = booleanPreferencesKey("mission_control_enabled")
        val KEY_MISSION_CONTROL_PORT = intPreferencesKey("mission_control_port")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
    }
}
