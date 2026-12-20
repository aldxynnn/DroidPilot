package com.aldxynnnn.droidpilot.core.model

/**
 * Mode koneksi LLM Hybrid: Siap Pakai (Managed Proxy) atau BYOK.
 */
enum class LlmMode {
    MANAGED_PROXY,
    BYOK_GEMINI,
    BYOK_OPENAI_COMPATIBLE;

    val isByok: Boolean
        get() = this != MANAGED_PROXY
}

/**
 * Konfigurasi penyedia LLM aktif.
 */
data class LlmProviderConfig(
    val mode: LlmMode = LlmMode.MANAGED_PROXY,
    val proxyUrl: String = "",
    val deviceId: String = "",
    val apiKey: String = "",
    val baseUrl: String = DEFAULT_OPENAI_BASE_URL,
    val modelName: String = DEFAULT_GEMINI_MODEL,
) {
    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"
        const val DEFAULT_OPENAI_MODEL = "openai/gpt-oss-20b"
        const val DEFAULT_OPENAI_BASE_URL = "https://api.groq.com/openai/v1"
        const val EMULATOR_OLLAMA_BASE_URL = "http://10.0.2.2:11434/v1"
        const val EMULATOR_OLLAMA_MODEL = "qwen2.5:7b"

        /**
         * Mengembalikan true jika URL mengarah ke host lokal/Android Emulator (mis. 10.0.2.2 / localhost)
         * sehingga API key bersifat opsional untuk server lokal seperti Ollama / LM Studio.
         */
        fun isLocalEmulatorEndpoint(rawUrl: String): Boolean {
            val normalized = rawUrl.trim().lowercase()
            return normalized.startsWith("http://10.0.2.2") ||
                normalized.startsWith("https://10.0.2.2") ||
                normalized.startsWith("http://localhost") ||
                normalized.startsWith("https://localhost") ||
                normalized.startsWith("http://127.0.0.1") ||
                normalized.startsWith("https://127.0.0.1")
        }
    }
}

/**
 * Preferensi tema aplikasi Dual-Mode (System / Dark / Light).
 */
enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

/**
 * Preferensi bahasa antarmuka aplikasi (default: Bahasa Indonesia).
 */
enum class AppLanguage {
    INDONESIAN,
    ENGLISH,
}

/**
 * Seluruh preferensi aplikasi yang dikelola oleh SettingsRepository.
 */
data class AppSettings(
    val llmConfig: LlmProviderConfig = LlmProviderConfig(),
    val maxSteps: Int = DEFAULT_MAX_STEPS,
    val stepDelayMs: Long = DEFAULT_STEP_DELAY_MS,
    val blockedPackages: Set<String> = DefaultSafetyConfig.DEFAULT_BLOCKED_PACKAGES,
    val remainingDailyQuota: Int? = null,
    val useMockAiInDebug: Boolean = false,
    val missionControlEnabled: Boolean = false,
    val missionControlPort: Int = DEFAULT_MISSION_CONTROL_PORT,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.INDONESIAN,
) {
    companion object {
        const val DEFAULT_MAX_STEPS = 15
        const val MIN_MAX_STEPS = 5
        const val MAX_MAX_STEPS = 30
        const val DEFAULT_STEP_DELAY_MS = 650L
        const val MIN_STEP_DELAY_MS = 300L
        const val MAX_STEP_DELAY_MS = 3000L
        const val DEFAULT_MISSION_CONTROL_PORT = 8765
        const val MIN_MISSION_CONTROL_PORT = 1024
        const val MAX_MISSION_CONTROL_PORT = 65535
    }
}

/**
 * Hasil pengujian koneksi ke Managed Proxy atau endpoint BYOK.
 */
sealed interface ConnectionTestResult {
    data class Success(
        val message: String,
        val latencyMs: Long,
        val remainingDailyQuota: Int? = null,
    ) : ConnectionTestResult

    data class Failure(
        val message: String,
    ) : ConnectionTestResult
}
