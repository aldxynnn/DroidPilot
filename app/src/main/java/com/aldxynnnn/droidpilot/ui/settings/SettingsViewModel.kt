package com.aldxynnnn.droidpilot.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aldxynnnn.droidpilot.bridge.MissionControlBridge
import com.aldxynnnn.droidpilot.bridge.MissionControlBridgeStatus
import com.aldxynnnn.droidpilot.core.agent.LlmClient
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository
import com.aldxynnnn.droidpilot.core.model.AppSettings
import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.DefaultSafetyConfig
import com.aldxynnnn.droidpilot.core.model.LlmMode
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianMonitor
import com.aldxynnnn.droidpilot.guardian.ScreenGuardianStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ConnectionTestUiState {
    data object Idle : ConnectionTestUiState
    data object Testing : ConnectionTestUiState
    data class Completed(val result: ConnectionTestResult) : ConnectionTestUiState
}

data class SettingsUiState(
    val isLoaded: Boolean = false,
    val mode: LlmMode = LlmMode.MANAGED_PROXY,
    val proxyUrl: String = "",
    val deviceId: String = "",
    val apiKey: String = "",
    val baseUrl: String = LlmProviderConfig.DEFAULT_OPENAI_BASE_URL,
    val modelName: String = LlmProviderConfig.DEFAULT_GEMINI_MODEL,
    val maxSteps: Int = AppSettings.DEFAULT_MAX_STEPS,
    val stepDelayMs: Long = AppSettings.DEFAULT_STEP_DELAY_MS,
    val blockedPackages: Set<String> = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES,
    val remainingDailyQuota: Int? = null,
    val voiceSummaryEnabled: Boolean = true,
    val useMockAiInDebug: Boolean = false,
    val missionControlEnabled: Boolean = false,
    val missionControlPortInput: String = AppSettings.DEFAULT_MISSION_CONTROL_PORT.toString(),
    val missionControlBridgeStatus: MissionControlBridgeStatus = MissionControlBridgeStatus(),
    val screenGuardianEnabled: Boolean = false,
    val screenGuardianStatus: ScreenGuardianStatus = ScreenGuardianStatus(),
    val liveVoiceBargeInEnabled: Boolean = true,
    val newPackageInput: String = "",
    val connectionTestState: ConnectionTestUiState = ConnectionTestUiState.Idle,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val llmClient: LlmClient,
    private val missionControlBridge: MissionControlBridge? = null,
    private val screenGuardianMonitor: ScreenGuardianMonitor? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.ensureInitialized()
            settingsRepository.settingsFlow.collect { settings ->
                _uiState.update { current ->
                    if (!current.isLoaded) {
                        current.copy(
                            isLoaded = true,
                            mode = settings.llmConfig.mode,
                            proxyUrl = settings.llmConfig.proxyUrl,
                            deviceId = settings.llmConfig.deviceId,
                            apiKey = settings.llmConfig.apiKey,
                            baseUrl = settings.llmConfig.baseUrl,
                            modelName = settings.llmConfig.modelName,
                            maxSteps = settings.maxSteps,
                            stepDelayMs = settings.stepDelayMs,
                            blockedPackages = settings.blockedPackages,
                            remainingDailyQuota = settings.remainingDailyQuota,
                            voiceSummaryEnabled = settings.voiceSummaryEnabled,
                            useMockAiInDebug = settings.useMockAiInDebug,
                            missionControlEnabled = settings.missionControlEnabled,
                            missionControlPortInput = settings.missionControlPort.toString(),
                            screenGuardianEnabled = settings.screenGuardianEnabled,
                            liveVoiceBargeInEnabled = settings.liveVoiceBargeInEnabled,
                        )
                    } else {
                        current.copy(
                            mode = settings.llmConfig.mode,
                            deviceId = settings.llmConfig.deviceId,
                            maxSteps = settings.maxSteps,
                            stepDelayMs = settings.stepDelayMs,
                            blockedPackages = settings.blockedPackages,
                            remainingDailyQuota = settings.remainingDailyQuota,
                            voiceSummaryEnabled = settings.voiceSummaryEnabled,
                            useMockAiInDebug = settings.useMockAiInDebug,
                            missionControlEnabled = settings.missionControlEnabled,
                            screenGuardianEnabled = settings.screenGuardianEnabled,
                            liveVoiceBargeInEnabled = settings.liveVoiceBargeInEnabled,
                        )
                    }
                }
            }
        }
        missionControlBridge?.let { bridge ->
            viewModelScope.launch {
                bridge.status.collect { bridgeStatus ->
                    _uiState.update { it.copy(missionControlBridgeStatus = bridgeStatus) }
                }
            }
        }
        screenGuardianMonitor?.let { monitor ->
            viewModelScope.launch {
                monitor.status.collect { guardianStatus ->
                    _uiState.update { it.copy(screenGuardianStatus = guardianStatus) }
                }
            }
        }
    }

    fun selectHybridMode(useByok: Boolean) {
        val targetMode = if (useByok) {
            if (_uiState.value.mode == LlmMode.BYOK_OPENAI_COMPATIBLE) {
                LlmMode.BYOK_OPENAI_COMPATIBLE
            } else {
                LlmMode.BYOK_GEMINI
            }
        } else {
            LlmMode.MANAGED_PROXY
        }
        selectMode(targetMode)
    }

    fun selectMode(mode: LlmMode) {
        val currentModel = _uiState.value.modelName
        val nextModel = when (mode) {
            LlmMode.BYOK_GEMINI -> if (currentModel.isBlank() || currentModel == LlmProviderConfig.DEFAULT_OPENAI_MODEL) {
                LlmProviderConfig.DEFAULT_GEMINI_MODEL
            } else {
                currentModel
            }
            LlmMode.BYOK_OPENAI_COMPATIBLE -> if (currentModel.isBlank() || currentModel == LlmProviderConfig.DEFAULT_GEMINI_MODEL) {
                LlmProviderConfig.DEFAULT_OPENAI_MODEL
            } else {
                currentModel
            }
            LlmMode.MANAGED_PROXY -> currentModel
        }
        _uiState.update {
            it.copy(
                mode = mode,
                modelName = nextModel,
                connectionTestState = ConnectionTestUiState.Idle,
            )
        }
        viewModelScope.launch {
            settingsRepository.updateLlmMode(mode)
        }
    }

    fun onProxyUrlChanged(value: String) {
        _uiState.update { it.copy(proxyUrl = value, connectionTestState = ConnectionTestUiState.Idle) }
        viewModelScope.launch {
            settingsRepository.updateProxyUrl(value)
        }
    }

    fun resetProxyUrlToDefault() {
        viewModelScope.launch {
            settingsRepository.resetProxyUrlToDefault()
            val refreshed = settingsRepository.settingsFlow.first()
            _uiState.update {
                it.copy(
                    proxyUrl = refreshed.llmConfig.proxyUrl,
                    connectionTestState = ConnectionTestUiState.Idle,
                )
            }
        }
    }

    fun onApiKeyChanged(value: String) {
        _uiState.update { it.copy(apiKey = value, connectionTestState = ConnectionTestUiState.Idle) }
        viewModelScope.launch {
            settingsRepository.updateApiKey(value)
        }
    }

    fun onBaseUrlChanged(value: String) {
        _uiState.update { it.copy(baseUrl = value, connectionTestState = ConnectionTestUiState.Idle) }
        viewModelScope.launch {
            settingsRepository.updateByokBaseUrl(value)
        }
    }

    fun onModelNameChanged(value: String) {
        _uiState.update { it.copy(modelName = value, connectionTestState = ConnectionTestUiState.Idle) }
        viewModelScope.launch {
            settingsRepository.updateModelName(value)
        }
    }

    fun onMaxStepsChanged(value: Int) {
        val clamped = value.coerceIn(AppSettings.MIN_MAX_STEPS, AppSettings.MAX_MAX_STEPS)
        _uiState.update { it.copy(maxSteps = clamped) }
        viewModelScope.launch {
            settingsRepository.updateMaxSteps(clamped)
        }
    }

    fun onStepDelayChanged(value: Long) {
        val clamped = value.coerceIn(AppSettings.MIN_STEP_DELAY_MS, AppSettings.MAX_STEP_DELAY_MS)
        _uiState.update { it.copy(stepDelayMs = clamped) }
        viewModelScope.launch {
            settingsRepository.updateStepDelayMs(clamped)
        }
    }

    fun onVoiceSummaryEnabledChanged(enabled: Boolean) {
        _uiState.update { it.copy(voiceSummaryEnabled = enabled) }
        viewModelScope.launch {
            settingsRepository.updateVoiceSummaryEnabled(enabled)
        }
    }

    fun onLiveVoiceBargeInEnabledChanged(enabled: Boolean) {
        _uiState.update { it.copy(liveVoiceBargeInEnabled = enabled) }
        viewModelScope.launch {
            settingsRepository.updateLiveVoiceBargeInEnabled(enabled)
        }
    }

    fun onScreenGuardianEnabledChanged(enabled: Boolean) {
        _uiState.update { it.copy(screenGuardianEnabled = enabled) }
        viewModelScope.launch {
            settingsRepository.updateScreenGuardianEnabled(enabled)
        }
    }

    fun triggerGuardianDebugSimulation() {
        screenGuardianMonitor?.triggerDebugSampleAlert()
    }

    fun onUseMockAiInDebugChanged(enabled: Boolean) {
        _uiState.update { it.copy(useMockAiInDebug = enabled) }
        viewModelScope.launch {
            settingsRepository.updateUseMockAiInDebug(enabled)
        }
    }

    fun onMissionControlEnabledChanged(enabled: Boolean) {
        _uiState.update { it.copy(missionControlEnabled = enabled) }
        viewModelScope.launch {
            settingsRepository.updateMissionControlEnabled(enabled)
        }
    }

    fun onMissionControlPortInputChanged(rawValue: String) {
        val digitsOnly = rawValue.filter { it.isDigit() }.take(5)
        _uiState.update { it.copy(missionControlPortInput = digitsOnly) }
        val parsed = digitsOnly.toIntOrNull() ?: return
        if (parsed in AppSettings.MIN_MISSION_CONTROL_PORT..AppSettings.MAX_MISSION_CONTROL_PORT) {
            viewModelScope.launch {
                settingsRepository.updateMissionControlPort(parsed)
            }
        }
    }

    fun regenerateMissionControlToken() {
        missionControlBridge?.regenerateToken()
    }

    fun applyEmulatorOllamaPreset() {
        _uiState.update {
            it.copy(
                mode = LlmMode.BYOK_OPENAI_COMPATIBLE,
                baseUrl = LlmProviderConfig.EMULATOR_OLLAMA_BASE_URL,
                modelName = LlmProviderConfig.EMULATOR_OLLAMA_MODEL,
                connectionTestState = ConnectionTestUiState.Idle,
            )
        }
        viewModelScope.launch {
            settingsRepository.updateLlmMode(LlmMode.BYOK_OPENAI_COMPATIBLE)
            settingsRepository.updateByokBaseUrl(LlmProviderConfig.EMULATOR_OLLAMA_BASE_URL)
            settingsRepository.updateModelName(LlmProviderConfig.EMULATOR_OLLAMA_MODEL)
        }
    }

    fun onNewPackageInputChanged(value: String) {
        _uiState.update { it.copy(newPackageInput = value) }
    }

    fun addBlockedPackage() {
        val candidate = _uiState.value.newPackageInput.trim().lowercase()
        if (candidate.isBlank()) return
        _uiState.update { it.copy(newPackageInput = "") }
        viewModelScope.launch {
            settingsRepository.addBlockedPackage(candidate)
        }
    }

    fun removeBlockedPackage(packageName: String) {
        viewModelScope.launch {
            settingsRepository.removeBlockedPackage(packageName)
        }
    }

    fun resetBlockedPackagesToDefault() {
        viewModelScope.launch {
            settingsRepository.resetBlockedPackagesToDefault()
        }
    }

    fun testConnection() {
        val snapshot = _uiState.value
        val config = LlmProviderConfig(
            mode = snapshot.mode,
            proxyUrl = snapshot.proxyUrl.trim(),
            deviceId = snapshot.deviceId,
            apiKey = snapshot.apiKey.trim(),
            baseUrl = snapshot.baseUrl.trim(),
            modelName = snapshot.modelName.trim(),
        )
        _uiState.update { it.copy(connectionTestState = ConnectionTestUiState.Testing) }
        viewModelScope.launch {
            val result = llmClient.testConnection(config)
            if (result is ConnectionTestResult.Success && result.remainingDailyQuota != null) {
                settingsRepository.updateRemainingDailyQuota(result.remainingDailyQuota)
            }
            _uiState.update {
                it.copy(connectionTestState = ConnectionTestUiState.Completed(result))
            }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val llmClient: LlmClient,
        private val missionControlBridge: MissionControlBridge? = null,
        private val screenGuardianMonitor: ScreenGuardianMonitor? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                settingsRepository = settingsRepository,
                llmClient = llmClient,
                missionControlBridge = missionControlBridge,
                screenGuardianMonitor = screenGuardianMonitor,
            ) as T
        }
    }
}
