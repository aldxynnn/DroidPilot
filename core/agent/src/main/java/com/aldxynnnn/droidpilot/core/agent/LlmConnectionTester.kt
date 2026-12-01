package com.aldxynnnn.droidpilot.core.agent

import com.aldxynnnn.droidpilot.core.model.ConnectionTestResult
import com.aldxynnnn.droidpilot.core.model.LlmProviderConfig

/**
 * Menguji konektivitas ke Managed Proxy atau endpoint BYOK secara langsung dari Settings
 * dengan mendelegasikan ke [LlmClient].
 */
class LlmConnectionTester(
    private val llmClient: LlmClient = LlmClient(),
) {
    suspend fun testConnection(config: LlmProviderConfig): ConnectionTestResult {
        return llmClient.testConnection(config)
    }
}
