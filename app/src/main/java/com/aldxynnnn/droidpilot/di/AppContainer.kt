package com.aldxynnnn.droidpilot.di

import android.content.Context
import com.aldxynnnn.droidpilot.BuildConfig
import com.aldxynnnn.droidpilot.core.accessibility.AccessibilityBridge
import com.aldxynnnn.droidpilot.core.accessibility.ScreenObserver
import com.aldxynnnn.droidpilot.core.accessibility.UiActionExecutor
import com.aldxynnnn.droidpilot.core.agent.LlmConnectionTester
import com.aldxynnnn.droidpilot.core.data.local.DroidPilotDatabase
import com.aldxynnnn.droidpilot.core.data.settings.SettingsRepository

/**
 * Container dependensi manual untuk seluruh aplikasi.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: DroidPilotDatabase by lazy {
        DroidPilotDatabase.getInstance(appContext)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(
            context = appContext,
            defaultProxyUrl = BuildConfig.DEFAULT_PROXY_URL,
        )
    }

    val connectionTester: LlmConnectionTester by lazy {
        LlmConnectionTester()
    }

    val screenObserver: ScreenObserver
        get() = AccessibilityBridge

    val actionExecutor: UiActionExecutor
        get() = AccessibilityBridge
}
